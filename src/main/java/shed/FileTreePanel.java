package shed;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.Transferable;
import java.awt.datatransfer.UnsupportedFlavorException;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.util.function.Consumer;
import java.util.function.Function;
import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTree;
import javax.swing.KeyStroke;
import javax.swing.SwingConstants;
import javax.swing.TransferHandler;
import javax.swing.tree.TreeCellRenderer;
import javax.swing.tree.TreePath;

/** The native Explorer surface shown beside editor content. */
final class FileTreePanel extends JPanel {
    static final DataFlavor EXPLORER_FILE_FLAVOR = new DataFlavor(java.io.File.class, "Shed Explorer file");
    private final Texteditor editor;
    private final FileTreeModel model;
    private final JTree tree;
    private final JScrollPane scrollPane;
    private final Consumer<java.io.File> openFile;
    private final Runnable onActivate;
    private final Function<java.io.File,java.io.File[]> childLoader;
    private final java.util.Set<java.io.File> pendingDirectories = new java.util.LinkedHashSet<>();
    private final java.util.Map<java.io.File, java.util.List<FileTreeModel.Entry>> ignoredCandidates = new java.util.HashMap<>();
    private boolean refreshAgain;
    private int listingJob = -1;
    private int ignoredJob = -1;
    private volatile java.util.Map<java.nio.file.Path,FileChangeMarks.Mark> changeMarks=java.util.Map.of();
    private ChangePulse changePulse;
    private java.util.Set<java.nio.file.Path> ignoredFiles=java.util.Set.of();
    private float contentOpacity = 1f;
    private final TreeBranchMotion folderMotion;
    private final java.util.Map<java.io.File, TreePath> openingFolders = new java.util.HashMap<>();
    private TreeBranchMotion.Change pendingFolderChange;
    private boolean installingListings;

    FileTreePanel(Texteditor editor, java.io.File root, Function<java.io.File, java.io.File[]> children, Consumer<java.io.File> openFile,
                  Runnable onActivate) {
        super(new BorderLayout());
        this.editor = editor;this.childLoader=children;
        this.model = new FileTreeModel(root);
        this.openFile = openFile == null ? file -> { } : openFile;
        this.onActivate = onActivate == null ? () -> { } : onActivate;
        this.tree = new JTree(model) {
            @Override protected void paintComponent(java.awt.Graphics graphics) {
                if (!folderMotion.paint(graphics, super::paintComponent)) super.paintComponent(graphics);
            }

            @Override public void fireTreeExpanded(TreePath path) {
                super.fireTreeExpanded(path);
                finishFolderChange(path);
            }

            @Override public void fireTreeCollapsed(TreePath path) {
                super.fireTreeCollapsed(path);
                finishFolderChange(path);
            }

            @Override protected void processMouseEvent(MouseEvent event) {
                MouseEvent adjusted = folderMotion.mouseEvent(event);
                if (adjusted != null) super.processMouseEvent(adjusted);
                if (adjusted == null || adjusted.isConsumed()) event.consume();
            }

            @Override public String getToolTipText(MouseEvent event) {
                TreePath path = getPathForLocation(event.getX(), event.getY());
                if (path == null || !(path.getLastPathComponent() instanceof FileTreeModel.Node node)) return null;
                var mark=changeMarks.get(node.file().toPath());return node.file().getAbsolutePath()+(mark==null?"":" · "+mark.detail());
            }
        };
        this.scrollPane = new JScrollPane(tree);
        folderMotion = new TreeBranchMotion(tree, editor.getRootPane());
        this.changePulse=new ChangePulse(tree);

        tree.setName("agent.explorer");
        tree.setRootVisible(true);
        tree.setShowsRootHandles(true);
        tree.putClientProperty("JTree.lineStyle", "None");
        tree.setToggleClickCount(2);
        tree.setCellRenderer(new ExplorerRenderer());
        tree.setDragEnabled(true);
        tree.setTransferHandler(new ExplorerFileTransferHandler());
        tree.setToolTipText("");
        tree.addTreeWillExpandListener(new javax.swing.event.TreeWillExpandListener() {
            @Override public void treeWillExpand(javax.swing.event.TreeExpansionEvent event) {
                TreePath path = event.getPath();
                Object node = path.getLastPathComponent();
                if (!installingListings) pendingFolderChange = folderMotion.beforeChange(path, false);
                if (node instanceof FileTreeModel.Node entry && !entry.childrenLoaded()) {
                    if (!installingListings && tree.isShowing() && UiMotion.enabled(tree)) openingFolders.put(entry.file(), path);
                    pendingDirectories.add(entry.file());
                    loadListings();
                }
            }

            @Override public void treeWillCollapse(javax.swing.event.TreeExpansionEvent event) {
                if (event.getPath().getLastPathComponent() instanceof FileTreeModel.Node node) openingFolders.remove(node.file());
                if (!installingListings) pendingFolderChange = folderMotion.beforeChange(event.getPath(), true);
            }
        });
        tree.setComponentPopupMenu(new ExplorerFileActions(editor, this).menu());
        tree.addMouseListener(new MouseAdapter() {
            @Override public void mousePressed(MouseEvent event) {
                // Right-click acts on the row under the pointer, as in other file explorers.
                if (javax.swing.SwingUtilities.isRightMouseButton(event) || event.isPopupTrigger()) {
                    int row = tree.getClosestRowForLocation(event.getX(), event.getY());
                    if (row >= 0 && tree.getRowBounds(row) != null && tree.getRowBounds(row).contains(tree.getRowBounds(row).x, event.getY())) tree.setSelectionRow(row);
                }
                FileTreePanel.this.onActivate.run();if(editor.toolWindowHost!=null)editor.toolWindowHost.pauseAgentFollowing();
            }

            @Override public void mouseClicked(MouseEvent event) {
                if (event.getClickCount() == 2 && javax.swing.SwingUtilities.isLeftMouseButton(event)) openSelectedFile();
            }
        });
        tree.addFocusListener(new FocusAdapter() {
            @Override public void focusGained(FocusEvent event) {
                FileTreePanel.this.onActivate.run();if(editor.toolWindowHost!=null)editor.toolWindowHost.pauseAgentFollowing();
            }
        });
        tree.addKeyListener(new java.awt.event.KeyAdapter(){public void keyPressed(KeyEvent event){FileTreePanel.this.onActivate.run();if(editor.toolWindowHost!=null)editor.toolWindowHost.pauseAgentFollowing();}});
        scrollPane.addMouseWheelListener(event->{if(editor.toolWindowHost!=null)editor.toolWindowHost.pauseAgentFollowing();});
        installOpenActions();
        configureAppearance();
        add(scrollPane, BorderLayout.CENTER);
        tree.expandPath(new TreePath(model.rootNode().getPath()));
        AccessibilitySupport.describe(tree, "File explorer", "Expandable project file tree. A added, M modified, D deleted, R moved, R? possible move. Press Enter to open a surviving file.");
        if(editor.toolWindowHost!=null)editor.toolWindowHost.decorateExplorer(this);
    }

    @Override public void updateUI() {
        super.updateUI();
        if (tree != null) configureAppearance();
    }

    void refreshExternalChanges() {
        if (!isDisplayable() || !model.rootNode().directory()) return;
        if (listingJob >= 0) {
            refreshAgain = true;
            return;
        }
        pendingDirectories.add(model.rootNode().file());
        pendingDirectories.addAll(model.loadedDirectories());
        loadListings();
    }

    private void loadListings() {
        if (!isDisplayable() || listingJob >= 0 || pendingDirectories.isEmpty()) return;
        var directories = java.util.List.copyOf(pendingDirectories);
        pendingDirectories.clear();
        var marks = changeMarks;
        listingJob = editor.asyncJobService.submit("Load Explorer directories", token -> {
            var listings = new java.util.LinkedHashMap<java.io.File, java.util.List<FileTreeModel.Entry>>();
            for (var directory : directories) {
                if (token.isCancelled()) break;
                listings.put(directory, visibleChildren(directory, marks));
            }
            return listings;
        }, (job, listings, error) -> {
            if (job.getId() != listingJob) return;
            listingJob = -1;
            if (!isDisplayable() || editor.closingDown) return;
            if (error == null && listings != null) {
                var expanded = new java.util.ArrayList<TreePath>();
                var paths = tree.getExpandedDescendants(new TreePath(model.rootNode().getPath()));
                if (paths != null) while (paths.hasMoreElements()) expanded.add(paths.nextElement());
                TreePath selected = tree.getSelectionPath();
                TreePath opening = null;
                for (var directory : listings.keySet()) {
                    TreePath path = openingFolders.remove(directory);
                    if (opening == null && path != null && tree.isExpanded(path)) opening = path;
                }
                var change = opening == null ? null : folderMotion.beforeChange(opening, false);
                installingListings = true;
                try {
                    model.installListings(listings);
                    for (var path : expanded) if (currentPath(path)) tree.expandPath(path);
                    if (selected != null && currentPath(selected)) tree.setSelectionPath(selected);
                } finally {
                    installingListings = false;
                }
                folderMotion.afterChange(change);
                pendingDirectories.removeAll(listings.keySet());
                refreshIgnoredFiles(listings);
            }
            if (refreshAgain) {
                refreshAgain = false;
                refreshExternalChanges();
            } else loadListings();
        });
    }

    private void refreshIgnoredFiles(java.util.Map<java.io.File, java.util.List<FileTreeModel.Entry>> listings) {
        var loaded = java.util.Set.copyOf(model.loadedDirectories());
        ignoredCandidates.keySet().retainAll(loaded);
        listings.forEach((directory, entries) -> {
            if (loaded.contains(directory)) ignoredCandidates.put(directory, entries);
        });
        var candidates = java.util.List.copyOf(ignoredCandidates.values());
        if (ignoredJob >= 0) editor.asyncJobService.cancel(ignoredJob);
        ignoredJob = editor.asyncJobService.submit("Check Explorer Git ignores",
            token -> GitIgnoredFiles.collect(candidates.stream()
                .map(entries -> entries.stream().map(FileTreeModel.Entry::file).toArray(java.io.File[]::new)).toList(),
                token::isCancelled), (job, ignored, error) -> {
                if (job.getId() != ignoredJob) return;
                ignoredJob = -1;
                if (!isDisplayable() || editor.closingDown || error != null || ignored == null) return;
                ignoredFiles = ignored;
                tree.repaint();
            });
    }

    void observeChanges(java.util.Map<java.nio.file.Path, FileChangeMarks.Mark> marks, java.util.Set<String> recent) {
        changeMarks = marks;
        changePulse.flash(recent);
        refreshExternalChanges();
    }

    private java.util.List<FileTreeModel.Entry> visibleChildren(java.io.File directory,
            java.util.Map<java.nio.file.Path, FileChangeMarks.Mark> marks) {
        var entries = new java.util.LinkedHashMap<java.io.File, FileTreeModel.Entry>();
        for (var entry : FileTreeModel.entries(childLoader.apply(directory))) entries.put(entry.file(), entry);
        var path = directory.toPath().toAbsolutePath().normalize();
        for (var file : marks.keySet()) {
            if (java.util.Objects.equals(file.getParent(), path) && !entries.containsKey(file.toFile())) {
                var entry = FileTreeModel.Entry.read(file.toFile());
                entries.put(entry.file(), entry);
            }
        }
        return entries.values().stream().sorted(java.util.Comparator.comparing(FileTreeModel.Entry::directory).reversed()
            .thenComparing(entry -> entry.file().getName(), String.CASE_INSENSITIVE_ORDER)).toList();
    }

    @Override public void addNotify() {
        super.addNotify();
        if (editor != null && editor.asyncJobService != null) refreshExternalChanges();
    }

    @Override public void removeNotify() {
        folderMotion.stop();
        pendingFolderChange = null;
        openingFolders.clear();
        if (changePulse != null) changePulse.clear();
        if (listingJob >= 0) editor.asyncJobService.cancel(listingJob);
        if (ignoredJob >= 0) editor.asyncJobService.cancel(ignoredJob);
        listingJob = ignoredJob = -1;
        refreshAgain = false;
        super.removeNotify();
    }

    private boolean currentPath(TreePath path){
        Object[] parts=path.getPath();if(parts.length==0||parts[0]!=model.rootNode())return false;
        for(int i=1;i<parts.length;i++)if(!(parts[i-1] instanceof javax.swing.tree.TreeNode parent)||parent.getIndex((javax.swing.tree.TreeNode)parts[i])<0)return false;
        return true;
    }

    void refreshAppearance() {
        folderMotion.stop();
        configureAppearance();
        revalidate();
        repaint();
    }

    private void finishFolderChange(TreePath path) {
        if (pendingFolderChange == null || !pendingFolderChange.path().equals(path)) return;
        var change = pendingFolderChange;
        pendingFolderChange = null;
        folderMotion.afterChange(change);
    }

    void setContentOpacity(float opacity) {
        if (contentOpacity == opacity) return;
        contentOpacity = opacity;
        repaint();
    }

    @Override protected void paintChildren(java.awt.Graphics graphics) {
        if (contentOpacity == 1f) {
            super.paintChildren(graphics);
            return;
        }
        var layer = (java.awt.Graphics2D) graphics.create();
        try {
            layer.setComposite(java.awt.AlphaComposite.SrcOver.derive(contentOpacity));
            super.paintChildren(layer);
        } finally {
            layer.dispose();
        }
    }

    JTree tree(){return tree;}
    java.io.File rootFile(){return model.rootNode().file();}
    void open(java.io.File file){openFile.accept(file);}

    /**
     * Selects and scrolls to a file once the tree lists it (listings load in the background), expanding its
     * folders on the way, then reports the row's bounds in tree coordinates; null if it never appears.
     */
    void reveal(java.io.File file,java.util.function.Consumer<java.awt.Rectangle> shown){
        java.nio.file.Path wanted=file.toPath().toAbsolutePath().normalize();int[] attempts={0};
        var timer=new javax.swing.Timer(100,null);
        timer.addActionListener(e->{
            if(!isDisplayable()||++attempts[0]>40){timer.stop();shown.accept(null);return;}
            for(int row=0;row<tree.getRowCount();row++){
                var path=tree.getPathForRow(row);
                if(!(path.getLastPathComponent() instanceof FileTreeModel.Node node))continue;
                java.nio.file.Path here=node.file().toPath().toAbsolutePath().normalize();
                if(here.equals(wanted)){timer.stop();tree.setSelectionRow(row);tree.scrollRowToVisible(row);shown.accept(tree.getRowBounds(row));return;}
                if(wanted.startsWith(here)&&!tree.isExpanded(path)){tree.expandPath(path);return;}
            }
        });
        timer.setInitialDelay(0);timer.start();
    }

    void focusTree() {
        tree.requestFocusInWindow();
    }

    java.io.File agentFileAtRow(int row){var path=tree.getPathForRow(row);return path!=null&&path.getLastPathComponent() instanceof FileTreeModel.Node node?node.file():null;}
    java.io.File selectedFile() {
        TreePath selected = tree.getSelectionPath();
        if (selected == null || !(selected.getLastPathComponent() instanceof FileTreeModel.Node node)) return null;
        return node.file();
    }

    private void installOpenActions() {
        tree.getInputMap(WHEN_FOCUSED).put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "shed.tree.open");
        tree.getInputMap(WHEN_FOCUSED).put(KeyStroke.getKeyStroke(KeyEvent.VK_O, 0), "shed.tree.open");
        tree.getInputMap(WHEN_FOCUSED).put(KeyStroke.getKeyStroke(KeyEvent.VK_J, 0), "shed.tree.next");
        tree.getInputMap(WHEN_FOCUSED).put(KeyStroke.getKeyStroke(KeyEvent.VK_K, 0), "shed.tree.previous");
        tree.getActionMap().put("shed.tree.open", new AbstractAction() {
            @Override public void actionPerformed(java.awt.event.ActionEvent event) {
                openSelectedFile();
            }
        });
        tree.getActionMap().put("shed.tree.next", new AbstractAction() {
            @Override public void actionPerformed(java.awt.event.ActionEvent event) {
                selectRelativeRow(1);
            }
        });
        tree.getActionMap().put("shed.tree.previous", new AbstractAction() {
            @Override public void actionPerformed(java.awt.event.ActionEvent event) {
                selectRelativeRow(-1);
            }
        });
    }

    private void openSelectedFile() {
        java.io.File file = selectedFile();
        if (file != null && file.isFile()) openFile.accept(file);
        else if(file!=null&&changeMarks.containsKey(file.toPath()))editor.toolWindowHost.showObservedChange(file.toPath());
    }

    private final class ExplorerFileTransferHandler extends TransferHandler {
        @Override protected Transferable createTransferable(javax.swing.JComponent component) {
            java.io.File file = selectedFile();
            return file != null && file.isFile() ? new ExplorerFileTransferable(file) : null;
        }

        @Override public int getSourceActions(javax.swing.JComponent component) {
            return COPY;
        }
    }

    private static final class ExplorerFileTransferable implements Transferable {
        private final java.io.File file;

        private ExplorerFileTransferable(java.io.File file) {
            this.file = file;
        }

        @Override public DataFlavor[] getTransferDataFlavors() {
            return new DataFlavor[] {EXPLORER_FILE_FLAVOR};
        }

        @Override public boolean isDataFlavorSupported(DataFlavor flavor) {
            return EXPLORER_FILE_FLAVOR.equals(flavor);
        }

        @Override public Object getTransferData(DataFlavor flavor) throws UnsupportedFlavorException {
            if (!isDataFlavorSupported(flavor)) throw new UnsupportedFlavorException(flavor);
            return file;
        }
    }

    private void selectRelativeRow(int direction) {
        int rows = tree.getRowCount();
        if (rows <= 0) return;
        int selected = tree.getLeadSelectionRow();
        int target = selected < 0 ? 0 : Math.max(0, Math.min(rows - 1, selected + direction));
        tree.setSelectionRow(target);
        tree.scrollRowToVisible(target);
    }

    private void configureAppearance() {
        if (editor == null) return;
        Color surface = editor.configManager.getExplorerSurfaceColor();
        Color foreground = editor.configManager.getEditorForeground();
        Font textFont = editor.resolveUiFont();
        setBorder(BorderFactory.createEmptyBorder(UiZoom.scale(5, editor.configManager.getUiZoom()), 0, 0, 0));
        setBackground(surface);
        tree.setBackground(surface);
        tree.setForeground(foreground);
        tree.setFont(textFont);
        scrollPane.setBackground(surface);
        scrollPane.getViewport().setBackground(surface);
        scrollPane.setBorder(BorderFactory.createEmptyBorder());
        refreshDensity();
    }

    void refreshDensity() {
        int height = editor.configManager.getUiDensity().treeHeight(tree.getFontMetrics(tree.getFont()), editor.configManager.getUiZoom());
        tree.setRowHeight(height);
        tree.setLargeModel(true);
        scrollPane.getVerticalScrollBar().setUnitIncrement(height);
        revalidate(); repaint();
    }

    private final class ExplorerRenderer extends JPanel implements TreeCellRenderer {
        private final JLabel icon = new JLabel();
        private final JLabel label = new JLabel();
        private final JLabel badge=new JLabel();

        private ExplorerRenderer() {
            super(new BorderLayout());
            icon.setHorizontalAlignment(SwingConstants.CENTER);
            add(icon, BorderLayout.WEST);
            add(label, BorderLayout.CENTER);add(badge,BorderLayout.EAST);
            label.putClientProperty("html.disable",true);badge.putClientProperty("html.disable",true);
        }

        @Override public Component getTreeCellRendererComponent(JTree value, Object nodeValue, boolean selected, boolean expanded,
                                                                 boolean leaf, int row, boolean hasFocus) {
            FileTreeModel.Node node = nodeValue instanceof FileTreeModel.Node entry ? entry : null;
            java.io.File file = node == null ? null : node.file();
            Color surface = selected ? editor.configManager.getSelectionColor() : editor.configManager.getExplorerSurfaceColor();
            Color foreground = selected ? editor.configManager.getSelectionTextColor() : editor.configManager.getEditorForeground();
            var mark=file==null?null:changeMarks.get(file.toPath());Color accent=mark==null?null:ChangePulse.color(mark.code());
            if(mark!=null){surface=ChangePulse.tint(surface,accent,changePulse.strength(file.toPath().toString()));foreground=AccessibilitySupport.readableText(selected||accent==null?foreground:accent,surface);}
            if(!selected&&mark==null&&file!=null&&ignoredFiles.contains(file.toPath().toAbsolutePath().normalize()))foreground=ChangePulse.tint(foreground,surface,0.42);
            Font textFont = editor.resolveUiFont();
            int iconWidth = UiZoom.scale(22, editor.configManager.getUiZoom());

            setOpaque(true);
            setBackground(surface);
            setBorder(BorderFactory.createEmptyBorder(0, UiZoom.scale(2, editor.configManager.getUiZoom()), 0, UiZoom.scale(4, editor.configManager.getUiZoom())));
            icon.setPreferredSize(new Dimension(iconWidth, 1));
            icon.setForeground(foreground);
            icon.setText("");
            icon.setIcon(file == null ? null : node.directory()
                ? expanded ? WorkbenchIcons.FOLDER_OPEN : WorkbenchIcons.FOLDER
                : WorkbenchIcons.file(file.getName()));
            label.setForeground(foreground);
            label.setFont(mark!=null&&mark.removed()?textFont.deriveFont(java.util.Map.of(java.awt.font.TextAttribute.STRIKETHROUGH,java.awt.font.TextAttribute.STRIKETHROUGH_ON)):textFont);
            label.setText(node == null ? "" : node.toString());
            badge.setFont(textFont);badge.setForeground(foreground);badge.setText(mark==null?"":"  "+mark.code()+(mark.files()>1?" "+mark.files():""));
            label.getAccessibleContext().setAccessibleName((node==null?"":node.toString())+(mark==null?"":" · "+mark.detail()));
            return this;
        }
    }
}
