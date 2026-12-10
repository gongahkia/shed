package shed;

import javax.swing.*;
import javax.swing.plaf.ColorUIResource;
import javax.swing.Timer;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.event.PopupMenuEvent;
import javax.swing.event.PopupMenuListener;
import javax.swing.plaf.FontUIResource;
import javax.swing.plaf.basic.BasicMenuBarUI;
import javax.swing.plaf.basic.BasicMenuUI;
import javax.swing.table.JTableHeader;
import javax.swing.text.JTextComponent;
import javax.swing.text.BadLocationException;
import javax.swing.text.Highlighter;
import javax.swing.text.Segment;
import javax.swing.text.TabExpander;
import javax.swing.text.Utilities;
import java.awt.*;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.WindowEvent;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.Transferable;
import java.awt.dnd.DnDConstants;
import java.awt.dnd.DropTarget;
import java.awt.dnd.DropTargetAdapter;
import java.awt.dnd.DropTargetDragEvent;
import java.awt.dnd.DropTargetDropEvent;
import java.awt.dnd.DropTargetEvent;
import java.io.File;
import java.util.*;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class EditorUiController {
    private static final int STATUS_REFRESH_DEBOUNCE_MS = 33;
    private static final String BASE_UI_FONT_PROPERTY = "shed.base-ui-font";
    private static final String BASE_DIALOG_SIZE_PROPERTY = "shed.base-dialog-size";
    private static final String PACKED_DIALOG_SIZE_PROPERTY = "shed.packed-dialog-size";
    private static final String DIALOG_UI_READY_PROPERTY = "shed.dialog-ui-ready";
    private static final String DIALOG_UI_MANAGED_PROPERTY = "shed.dialog-ui-managed";
    private static final int SCREEN_EDGE_MARGIN = 24;
    private final Texteditor editor;
    private final Map<Object, Font> systemUiFonts;
    private final Map<Object, Font> stagedFontDefaults = new HashMap<>();
    private final DefaultListModel<String> commandPathModel = new DefaultListModel<>();
    private final Map<JTextArea, FileTreeDropPlacement> explorerDropPreviews = new IdentityHashMap<>();
    private JPopupMenu commandPathPopup;
    private JList<String> commandPathList;
    private boolean updatingCommandBar;
    private boolean dialogUiScalingListenerInstalled;
    private Timer statusRefreshTimer;
    private long pendingInputNanos;
    private long pendingPaintNanos;
    private long pendingDocumentNanos;
    private JTextArea pendingPaintArea;
    private ReadOnlyComparisonPanel comparison;
    private PaneCaretMotion paneCaretMotion;

    EditorUiController(Texteditor editor) {
        this.editor = editor;
        this.systemUiFonts = captureSystemUiFonts();
    }

    void noteEditorKey(KeyEvent event) {
        if (event != null && event.getComponent() == editor.writingArea) {
            pendingInputNanos = System.nanoTime();
        }
    }

    void noteEditorDocumentChange() {
        long now = System.nanoTime();
        if (pendingInputNanos != 0L && now - pendingInputNanos <= 2_000_000_000L) {
            // Swing may coalesce several edits into one repaint. Measure the
            // latest edit so an old, unpainted edit cannot inflate the sample.
            pendingPaintNanos = pendingInputNanos;
            pendingDocumentNanos = now;
            pendingPaintArea = editor.writingArea;
            if (editor.perfService != null) {
                editor.perfService.recordDuration("edit.input-to-document", pendingInputNanos, "Swing EDT");
                long inputToDocument = now - pendingInputNanos;
                if (inputToDocument >= 16_000_000L) {
                    editor.perfService.recordSlowEdit("document", inputToDocument, inputToDocument, 0L, 0L,
                        editor.writingArea.getDocument().getLength(), activeJobDescriptions());
                }
            }
        }
        pendingInputNanos = 0L;
    }

    private void editorPainted(JTextArea area, long paintStartedAt) {
        if (pendingPaintNanos == 0L || pendingPaintArea != area) return;
        if (editor.perfService != null) {
            long paintedAt = System.nanoTime();
            long total = Math.max(0L, paintedAt - pendingPaintNanos);
            long inputToDocument = Math.max(0L, pendingDocumentNanos - pendingPaintNanos);
            long documentToPaintStart = Math.max(0L, paintStartedAt - pendingDocumentNanos);
            long paint = Math.max(0L, paintedAt - paintStartedAt);
            editor.perfService.recordNanos("edit.input-to-paint", total, "Swing paint complete");
            editor.perfService.recordNanos("edit.document-to-paint-start", documentToPaintStart, "EDT work and repaint wait");
            editor.perfService.recordNanos("edit.paint-duration", paint, "Swing editor paint");
            if (total >= 16_000_000L) {
                editor.perfService.recordSlowEdit("paint", total, inputToDocument, documentToPaintStart, paint,
                    area.getDocument().getLength(), activeJobDescriptions());
            }
        }
        pendingPaintNanos = 0L;
        pendingDocumentNanos = 0L;
        pendingPaintArea = null;
    }

    private String activeJobDescriptions() {
        return editor.asyncJobService.list().stream()
            .filter(job -> job.getStatus() == AsyncJobService.Status.RUNNING)
            .limit(4).map(AsyncJobService.JobSnapshot::getDescription)
            .reduce((left, right) -> left + ", " + right).orElse("none");
    }

    void initializeUI() {
        initializeUI(new StartupProfile());
    }

    void initializeUI(StartupProfile profile) {
        installUiThemeDefaults();
        editor.setTitle("Shed " + editor.VERSION);
        editor.setDefaultCloseOperation(JFrame.DO_NOTHING_ON_CLOSE);
        setApplicationIcon();
        profile.mark("UI application icon");
        if (editor.stagedStartupPending) {
            profile.mark("UI font staging");
        } else {
            applyUiFontWithProfile(profile);
            editor.setJMenuBar(ShedMenuBar.create(editor));
            profile.mark("UI menu");
            applyUiFont(editor.getJMenuBar());
            profile.mark("UI menu font");
        }
        installDialogUiScaling();
        installUiZoomShortcuts();

        Dimension screenSize = Toolkit.getDefaultToolkit().getScreenSize();
        editor.windowPlacementStore = new WindowPlacementStore(
            java.nio.file.Path.of(editor.configManager.getShedDirectoryPath(), "window-placement.properties"));
        editor.windowPlacementStore.restore(editor);
        profile.mark("UI window placement");
        editor.setLayout(new BorderLayout());
        editor.editorHostPanel = new JPanel(new BorderLayout());
        editor.editorHostPanel.addComponentListener(new java.awt.event.ComponentAdapter() {
            @Override public void componentResized(java.awt.event.ComponentEvent event) { renderWindowLayout(); }
        });
        editor.undoManager = new BoundedUndoManager(UndoHistoryPolicy.defaults());
        editor.bufferDocumentListener = new DocumentListener() {
            public void insertUpdate(DocumentEvent e) { editor.handleDocumentChange(e); }
            public void removeUpdate(DocumentEvent e) { editor.handleDocumentChange(e); }
            public void changedUpdate(DocumentEvent e) { editor.handleDocumentChange(e); }
        };

        EditorPane initialPane = createEditorPane(screenSize);
        profile.mark("UI editor pane");
        editor.editorPanes.add(initialPane);
        editor.activePaneIndex = 0;
        bindActivePane(initialPane);
        editor.windowLayoutRoot = WindowLayoutNode.leaf(initialPane);
        renderWindowLayout();
        profile.mark("UI layout");

        // Create footer
        editor.statusBar = new JLabel();
        editor.statusBar.putClientProperty("html.disable", true);
        editor.statusBar.setBackground(editor.configManager.getStatusBarBackground());
        editor.statusBar.setOpaque(true);
        editor.statusBar.setForeground(editor.configManager.getStatusBarForeground());
        editor.positionCue = new JLabel("100%");
        editor.positionCue.setOpaque(true);
        AccessibilitySupport.describe(editor.positionCue, "File position", "Visible position in the active file.");

        editor.commandBar = new JTextField();
        editor.commandBar.setBackground(editor.configManager.getCommandBarBackground());
        editor.commandBar.setOpaque(true);
        editor.commandBar.setForeground(editor.configManager.getCommandBarForeground());
        editor.commandBar.setCaret(new BlockCaret());
        editor.commandBar.getCaret().setBlinkRate(500);
        editor.commandBar.setCaretColor(editor.configManager.getCaretColor());
        editor.commandBar.setEditable(false);
        editor.commandBar.setFocusable(false);
        editor.commandBar.setVisible(false);
        initializeCommandPrompt();
        profile.mark("UI footer input");

        editor.footerPanel = new JPanel(new BorderLayout());
        JPanel statusRow = new JPanel(new BorderLayout());
        statusRow.add(editor.statusBar, BorderLayout.CENTER);
        statusRow.add(editor.positionCue, BorderLayout.EAST);
        editor.footerPanel.add(statusRow, BorderLayout.NORTH);
        editor.footerPanel.add(editor.commandBar, BorderLayout.SOUTH);
        if (!editor.stagedStartupPending) applyFooterUiMetrics();

        if (!editor.stagedStartupPending) editor.toolWindowHost = new ToolWindowHost(editor);
        profile.mark("UI tool window host");
        if (editor.toolWindowHost != null) editor.toolWindowHost.setVisible(false);
        editor.workbenchDocks = new WorkbenchDocks(editor.editorHostPanel,
            editor.toolWindowHost == null ? new JPanel() : editor.toolWindowHost,
            editor.toolWindowHost == null ? new JPanel() : editor.toolWindowHost.rightDock());
        editor.editorToolSplit = editor.workbenchDocks.bottomSplit();
        // Add components

        JPanel documentHeader = new JPanel(new BorderLayout());
        editor.openEditorsBar = new OpenEditorsBar(editor);
        editor.workbenchHeader = new WorkbenchHeader(editor);
        JPanel navigation = new JPanel(new BorderLayout());

        navigation.add(editor.openEditorsBar, BorderLayout.CENTER);
        documentHeader.add(navigation, BorderLayout.NORTH);
        editor.inlineFindBar.attachInlineHost(documentHeader);
        JPanel documentArea = new JPanel(new BorderLayout());
        documentArea.add(documentHeader, BorderLayout.NORTH);
        documentArea.add(editor.workbenchDocks, BorderLayout.CENTER);
        editor.explorerSidebar = new FileExplorerSidebar(documentArea, UiZoom.scale(260, editor.configManager.getUiZoom()), UiZoom.scale(6, editor.configManager.getUiZoom()));
        editor.add(editor.explorerSidebar, BorderLayout.CENTER);
        editor.add(editor.workbenchHeader, BorderLayout.NORTH);
        if (!editor.stagedStartupPending) editor.add(editor.footerPanel, BorderLayout.SOUTH);

        // Window close handler
        editor.addWindowListener(new java.awt.event.WindowAdapter() {
            @Override
            public void windowClosing(java.awt.event.WindowEvent windowEvent) {
                editor.handleQuit(false);
            }
            @Override
            public void windowClosed(java.awt.event.WindowEvent windowEvent) {
                editor.closingDown = true;
                editor.inlineFindBar.dispose();
                editor.detachActiveDocumentListener();
                for (EditorPane pane : editor.editorPanes) editor.paneBufferController.disposePaneView(pane);
            }
        });
        profile.mark("UI remainder");
    }

    private void initializeCommandPrompt() {
        commandPathList = new JList<>(commandPathModel);
        commandPathList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        commandPathList.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override public void mouseClicked(java.awt.event.MouseEvent event) {
                if (event.getClickCount() == 1) {
                    acceptCommandPathSuggestion();
                }
            }
        });
        commandPathPopup = new JPopupMenu();
        commandPathPopup.setBorder(BorderFactory.createLineBorder(editor.configManager.getSelectionColor()));
        commandPathPopup.add(new JScrollPane(commandPathList));
        editor.commandBar.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent event) { commandPromptChanged(); }
            @Override public void removeUpdate(DocumentEvent event) { commandPromptChanged(); }
            @Override public void changedUpdate(DocumentEvent event) { commandPromptChanged(); }
        });
        editor.commandBar.addKeyListener(new java.awt.event.KeyAdapter() {
            @Override public void keyPressed(java.awt.event.KeyEvent event) {
                if (editor.editorState.mode == EditorMode.COMMAND && editor.inputController.handleCommandPromptKeyPressed(event)) {
                    event.consume();
                }
            }

            @Override public void keyTyped(java.awt.event.KeyEvent event) {
                if (editor.editorState.mode == EditorMode.COMMAND && (Character.isISOControl(event.getKeyChar())
                    || event.isControlDown() || event.isMetaDown() || event.isAltDown())) {
                    event.consume();
                }
            }
        });
    }

    private void commandPromptChanged() {
        if (updatingCommandBar || editor.editorState.mode != EditorMode.COMMAND) {
            return;
        }
        editor.editorState.commandBuffer = editor.commandBar.getText();
        editor.updateSubstitutePreview();
        dismissCommandPathSuggestions();
    }

    void setCommandPromptText(String text) {
        if (editor.commandBar == null) {
            return;
        }
        String value = text == null ? "" : text;
        editor.editorState.commandBuffer = value;
        updatingCommandBar = true;
        try {
            if (!value.equals(editor.commandBar.getText())) {
                editor.commandBar.setText(value);
            }
            editor.commandBar.setCaretPosition(value.length());
        } finally {
            updatingCommandBar = false;
        }
        editor.updateSubstitutePreview();
        dismissCommandPathSuggestions();
    }

    void configureCommandPrompt(EditorMode mode) {
        if (editor.commandBar == null) {
            return;
        }
        boolean active = mode == EditorMode.COMMAND;
        if (active) editor.commandBar.setVisible(true);
        editor.commandBar.setEditable(active);
        editor.commandBar.setFocusable(active);
        if (!active) {
            dismissCommandPathSuggestions();
            if (editor.commandBar.isFocusOwner()) {
                SwingUtilities.invokeLater(this::requestActivePaneFocus);
            }
            return;
        }
        SwingUtilities.invokeLater(() -> {
            editor.commandBar.requestFocusInWindow();
            editor.commandBar.setCaretPosition(editor.commandBar.getDocument().getLength());
        });
    }

    boolean acceptCommandPathSuggestion() {
        if (commandPathPopup == null || !commandPathPopup.isVisible()) {
            return false;
        }
        String selection = commandPathList.getSelectedValue();
        if (selection == null && !commandPathModel.isEmpty()) {
            selection = commandPathModel.getElementAt(0);
        }
        if (selection == null) {
            return false;
        }
        setCommandPromptText(selection);
        dismissCommandPathSuggestions();
        editor.commandBar.requestFocusInWindow();
        return true;
    }

    boolean showCommandPathSuggestions() {
        if (editor.commandBar == null || !editor.commandBar.isFocusOwner()) {
            dismissCommandPathSuggestions();
            return false;
        }
        List<String> suggestions = CommandPathCompletion.suggestions(editor.editorState.commandBuffer, commandPathBaseDirectory());
        if (suggestions.isEmpty()) {
            dismissCommandPathSuggestions();
            return false;
        }
        commandPathModel.clear();
        suggestions.forEach(commandPathModel::addElement);
        commandPathList.setSelectedIndex(0);
        int rows = Math.min(8, commandPathModel.size());
        commandPathList.setVisibleRowCount(rows);
        commandPathPopup.setPopupSize(Math.max(260, editor.commandBar.getWidth()), rows * editor.commandBar.getFontMetrics(editor.commandBar.getFont()).getHeight() + 8);
        if (!commandPathPopup.isVisible()) {
            commandPathPopup.show(editor.commandBar, 0, editor.commandBar.getHeight());
        }
        return true;
    }

    private File commandPathBaseDirectory() {
        FileBuffer buffer = editor.getCurrentBuffer();
        if (buffer != null && buffer.hasFilePath()) {
            File parent = new File(buffer.getFilePath()).getParentFile();
            if (parent != null) {
                return parent;
            }
        }
        return editor.treeRoot != null ? editor.treeRoot : new File(".");
    }

    private void dismissCommandPathSuggestions() {
        if (commandPathPopup != null) {
            commandPathPopup.setVisible(false);
        }
    }


    EditorPane createEditorPane(Dimension screenSize) {
        JTextArea textArea = new JTextArea() {
            @Override
            protected void paintComponent(Graphics g) {
                long paintStartedAt = System.nanoTime();
                if (g instanceof Graphics2D graphics) {
                    applyEditorTextRenderingHints(graphics);
                }
                boolean inlinePreview = editor.hasAiCompletion(this);
                super.paintComponent(g);
                if (inlinePreview) {
                    editor.perfService.recordDuration("ai.complete.paint", paintStartedAt, "virtual insertion");
                    editorPainted(this, paintStartedAt); return;
                }
                FontMetrics fm = g.getFontMetrics(getFont());
                int charW = fm.charWidth(' ');
                int lineH = fm.getHeight();
                int insetLeft = getInsets().left;

                // Column ruler
                int rulerCol = editor.configManager.getRulerColumn();
                if (rulerCol > 0) {
                    int x = charW * rulerCol + insetLeft;
                    g.setColor(new Color(255, 255, 255, 30));
                    g.drawLine(x, 0, x, getHeight());
                }

                // Indent guides
                int tabSize = getTabSize();
                if (tabSize > 0) {
                    g.setColor(new Color(255, 255, 255, 15));
                    Rectangle clip = g.getClipBounds();
                    int startY = clip != null ? clip.y : 0;
                    int endY = clip != null ? clip.y + clip.height : getHeight();
                    try {
                        int startLine = getLineOfOffset(viewToModel2D(new Point(0, startY)));
                        int endLine = Math.min(getLineCount() - 1, getLineOfOffset(viewToModel2D(new Point(0, endY))));
                        for (int line = startLine; line <= endLine; line++) {
                            int ls = getLineStartOffset(line);
                            int le = getLineEndOffset(line);
                            String lineText = getDocument().getText(ls, Math.max(0, le - ls));
                            int indent = 0;
                            for (int j = 0; j < lineText.length() && (lineText.charAt(j) == ' ' || lineText.charAt(j) == '\t'); j++) {
                                indent += lineText.charAt(j) == '\t' ? tabSize : 1;
                            }
                            Rectangle2D r = modelToView2D(ls);
                            if (r == null) continue;
                            int y1 = (int) r.getY();
                            int y2 = y1 + lineH;
                            for (int col = tabSize; col < indent; col += tabSize) {
                                int x = charW * col + insetLeft;
                                g.drawLine(x, y1, x, y2);
                            }
                        }
                    } catch (Exception ignored) {}
                }
                // complex bidirectional documents can use Swing's i18n view instead
                if (!SourcePlainView.paintsForeground(this)) {
                    paintSyntaxForegroundOverlay(g, this);
                    editor.paintLspSemanticOverlay(g, this);
                }
                editor.paintLimelightOverlay(g, this);
                paintDiagnosticOverlay(g, this);
                paintVisualBlockOverlay(g, this);
                editor.paintLspInlayHintOverlay(g, this);
                if (getLineWrap()) paintWrapIndicators(g, this);
                paintColorPreviews(g, this);
                paintExplorerFileDropPreview(g, this);
                AgentSourceHandoff.paint(this,g);
                AgentChangePlayback.paint(this,g);
                AgentEditPresentation.paintPlaybackBadge(this,g);
                editorPainted(this, paintStartedAt);
            }
        };
        textArea.putClientProperty(SourcePlainView.SOURCE_PROPERTY, Boolean.TRUE);
        applySourceInsets(textArea);
        SourceTextForeground.install(textArea,
            () -> editor.syntaxUiController == null ? List.of() : editor.syntaxUiController.currentSyntaxSpans(textArea),
            () -> textArea == editor.writingArea ? editor.lspSemanticSpans : List.of());
        textArea.addKeyListener(editor);
        editor.installAiCompletion(textArea);
        editor.inputController.watchComposition(textArea);
        AccessibilitySupport.describe(textArea, "Editor", "Active source editor. Use keyboard navigation and configured keymap commands to edit the current buffer.");
        textArea.setFont(resolveEditorFont());
        textArea.setTabSize(editor.configManager.getTabSize());
        textArea.setCaret(new BlockCaret());
        textArea.getCaret().setBlinkRate(0);
        textArea.setCaretColor(editor.configManager.getCaretColor());
        textArea.setForeground(editor.configManager.getEditorForeground());
        textArea.setEditable(false);
        textArea.setSelectionColor(editor.configManager.getSelectionColor());
        textArea.setSelectedTextColor(editor.configManager.getSelectionTextColor());
        installEditorContextMenu(textArea);

        LineNumberPanel paneLineNumberPanel = new LineNumberPanel(textArea);
        paneLineNumberPanel.setMode(editor.lineNumberMode);
        paneLineNumberPanel.setHighlightCurrentLine(editor.configManager.getShowCurrentLine());

        JScrollPane paneScrollPane = new JScrollPane(textArea);
        paneScrollPane.setBorder(null);
        paneScrollPane.addComponentListener(new java.awt.event.ComponentAdapter() {
            @Override public void componentResized(java.awt.event.ComponentEvent event) {
                if (editor.focusModeController != null) editor.focusModeController.requestLayoutUpdate();
            }
        });
        paneScrollPane.getViewport().addComponentListener(new java.awt.event.ComponentAdapter() {
            @Override public void componentResized(java.awt.event.ComponentEvent event) {
                if (editor.focusModeController != null) editor.focusModeController.requestLayoutUpdate();
            }
        });
        textArea.addPropertyChangeListener("font", event -> {
            if (editor.focusModeController != null) editor.focusModeController.requestLayoutUpdate();
        });
        textArea.addPropertyChangeListener("lineWrap", event -> {
            if (editor.focusModeController != null) editor.focusModeController.requestLayoutUpdate();
        });
        paneScrollPane.setWheelScrollingEnabled(true);
        applyEditorScrollBarVisibility(paneScrollPane);
        paneScrollPane.getVerticalScrollBar().setUnitIncrement(Math.max(16, textArea.getFontMetrics(textArea.getFont()).getHeight()));
        if (editor.lineNumberMode != LineNumberMode.NONE) {
            paneScrollPane.setRowHeaderView(paneLineNumberPanel);
        }
        SearchManager paneSearchManager = new SearchManager(textArea);
        paneSearchManager.setHighlightColors(editor.configManager.getSearchHighlightColor(),
            editor.configManager.getCurrentSearchHighlightColor());
        final EditorPane[] paneRef = new EditorPane[1];
        final int[] previousCaretLine = {-1};
        textArea.addCaretListener(e -> {
            if (editor.suppressDocumentEvents) return;
            if (paneRef[0] != null && paneRef[0] != getActivePane()) {
                activateEditorPane(paneRef[0]);
            }
            editor.ensureCaretVisible(textArea);
            if (paneRef[0] != null) {
                editor.handleLargeFileCaret(paneRef[0]);
            }
            editor.updateCurrentLineHighlight();
            editor.updateMatchingBracketHighlight();
            if (paneRef[0] != null) {
                try {
                    int currentCaretLine = textArea.getLineOfOffset(textArea.getCaretPosition());
                    paneRef[0].getLineNumberPanel().repaintForCaretChange(previousCaretLine[0], currentCaretLine);
                    previousCaretLine[0] = currentCaretLine;
                } catch (BadLocationException ignored) {
                }
            }
            editor.dismissCompletionPopupForCaretMove();
            editor.refreshLimelight();
            requestStatusBarRefresh();
        });
        textArea.addFocusListener(new java.awt.event.FocusAdapter() {
            @Override
            public void focusGained(java.awt.event.FocusEvent e) {
                if (paneRef[0] != null) {
                    activateEditorPane(paneRef[0]);
                }
            }
        });
        textArea.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override
            public void mousePressed(java.awt.event.MouseEvent e) {
                if(editor.toolWindowHost!=null)editor.toolWindowHost.pauseAgentFollowing();
                if (paneRef[0] != null) {
                    activateEditorPane(paneRef[0]);
                }
                if (SwingUtilities.isLeftMouseButton(e) && editor.configManager.getKeymapProfile() == KeymapProfile.PLAIN
                    && !e.isAltDown() && !e.isControlDown() && !e.isMetaDown()) {
                    editor.clearExtraCursors();
                }
            }

            @Override
            public void mouseClicked(java.awt.event.MouseEvent event) {
                if (!SwingUtilities.isLeftMouseButton(event)) return;
                String result = editor.openGitLogSelectionAtCaret();
                if (!result.isEmpty()) {
                    editor.showMessage(result);
                }
            }
        });

        paneScrollPane.addMouseWheelListener(event->{if(editor.toolWindowHost!=null)editor.toolWindowHost.pauseAgentFollowing();});
        paneScrollPane.getVerticalScrollBar().addMouseListener(new java.awt.event.MouseAdapter(){public void mousePressed(java.awt.event.MouseEvent event){if(editor.toolWindowHost!=null)editor.toolWindowHost.pauseAgentFollowing();}});
        EditorPane pane = new EditorPane(textArea, paneLineNumberPanel, paneScrollPane, paneSearchManager);
        paneRef[0] = pane;
        installExplorerFileDropTarget(textArea, pane);
        paneLineNumberPanel.setBreakpointToggleListener(line -> {
            if (paneRef[0] == null) return;
            activateEditorPane(paneRef[0]);
            if (editor.debugSessionController != null) editor.debugSessionController.toggleBreakpoint(paneRef[0].getBuffer(), line);
        });
        paneScrollPane.getVerticalScrollBar().addAdjustmentListener(event -> {
            if (!event.getValueIsAdjusting()) {
                editor.handleLargeFileScroll(pane);
                editor.scheduleSyntaxHighlighting();
                if (pane == editor.getActivePane()) updatePositionCue();
            }
        });
        paneScrollPane.getViewport().addComponentListener(new java.awt.event.ComponentAdapter() {
            @Override
            public void componentResized(java.awt.event.ComponentEvent event) {
                editor.handleLargeFileResize(pane);
            }
        });
        return pane;
    }


    private void installEditorContextMenu(JTextArea textArea) {
        textArea.setComponentPopupMenu(new JPopupMenu() {
            private boolean populated;
            @Override public void show(Component invoker, int x, int y) {
                if (!populated) { populateEditorContextMenu(textArea, this); populated = true; }
                super.show(invoker, x, y);
            }
        });
    }

    private void populateEditorContextMenu(JTextArea textArea, JPopupMenu menu) {
        JMenuItem undo = editorContextItem(menu, "Undo", () -> {
            editor.clearExtraCursors();
            if (textArea.isEditable() && editor.undoManager.canUndo()) editor.undoManager.undo();
        });
        JMenuItem redo = editorContextItem(menu, "Redo", () -> {
            editor.clearExtraCursors();
            if (textArea.isEditable() && editor.undoManager.canRedo()) editor.undoManager.redo();
        });
        menu.addSeparator();
        JMenuItem cut = editorContextItem(menu, "Cut", () -> runEditorContextClipboard(textArea, KeyEvent.VK_X));
        JMenuItem copy = editorContextItem(menu, "Copy", () -> runEditorContextClipboard(textArea, KeyEvent.VK_C));
        JMenuItem paste = editorContextItem(menu, "Paste", () -> runEditorContextClipboard(textArea, KeyEvent.VK_V));
        for (JMenuItem changing : List.of(undo, redo, cut, paste)) changing.putClientProperty(AgentUiTargets.PERMISSION, AgentUiPermission.EDIT);
        menu.addSeparator();
        JMenuItem selectAll = editorContextItem(menu, "Select All", () -> {
            editor.clearExtraCursors();
            textArea.selectAll();
        });
        menu.addSeparator();
        // Same commands as :lsp rename, :format and :lsp codeaction; each opens Shed's own review before changing files.
        JMenuItem rename = editorContextItem(menu, "Rename Symbol…", () -> editor.showMessage(editor.lspRename("")));
        JMenuItem format = editorContextItem(menu, "Format Document", () -> editor.showMessage(editor.formatCurrentBuffer()));
        JMenuItem codeActions = editorContextItem(menu, "Code Actions…", () -> editor.showMessage(editor.lspCodeActions("")));
        for (JMenuItem changing : List.of(rename, format, codeActions)) changing.putClientProperty(AgentUiTargets.PERMISSION, AgentUiPermission.EDIT);
        var symbolActions = new SymbolMenuItems(textArea, menu);
        menu.addPopupMenuListener(new PopupMenuListener() {
            @Override public void popupMenuWillBecomeVisible(PopupMenuEvent event) {
                EditorPane pane = editor.editorPanes.stream().filter(candidate -> candidate.getTextArea() == textArea)
                    .findFirst().orElse(null);
                if (pane != null) activateEditorPane(pane);
                boolean agent=editor.agentOwnsEditor();
                boolean editable = agent?editor.agentDelegation().uiAllowed(AgentUiPermission.EDIT):textArea.isEditable();
                boolean selected = textArea.getSelectionStart() != textArea.getSelectionEnd()
                    || editor.extraSelections.stream().anyMatch(selection -> !selection.collapsed());
                undo.setEnabled(editable && editor.undoManager.canUndo());
                redo.setEnabled(editable && editor.undoManager.canRedo());
                cut.setEnabled(editable && selected);
                copy.setEnabled(selected);
                paste.setEnabled(editable && (agent||clipboardContainsText()));
                selectAll.setEnabled(textArea.getDocument().getLength() > 0);
                boolean source = pane != null && pane.getBuffer() != null && pane.getBuffer().hasFilePath() && !pane.getBuffer().isLargeFile();
                rename.setEnabled(editable && source);
                format.setEnabled(editable && source);
                codeActions.setEnabled(editable && source);
                symbolActions.update(pane);
                applyUiTheme(menu);
            }
            @Override public void popupMenuWillBecomeInvisible(PopupMenuEvent event) { textArea.putClientProperty("shed.agent.context",null); }
            @Override public void popupMenuCanceled(PopupMenuEvent event) { textArea.putClientProperty("shed.agent.context",null); }
        });
    }

    private final class SymbolMenuItems {
        private final JTextArea textArea;
        private final JSeparator separator;
        private final JMenuItem hover;
        private final List<JMenuItem> calls;
        private final List<JMenuItem> types;
        private EditorPane pane;
        private FileBuffer buffer;
        private long revision;
        private int offset;

        SymbolMenuItems(JTextArea textArea, JPopupMenu menu) {
            this.textArea = textArea;
            separator = new JPopupMenu.Separator();
            menu.add(separator);
            hover = editorContextItem(menu, "Show Hover Information", () -> open(LspCapability.HOVER, "lsp hover"));
            calls = List.of(
                editorContextItem(menu, "Incoming Call Hierarchy", () -> open(LspCapability.CALL_HIERARCHY, "lsp calls incoming")),
                editorContextItem(menu, "Outgoing Call Hierarchy", () -> open(LspCapability.CALL_HIERARCHY, "lsp calls outgoing")));
            types = List.of(
                editorContextItem(menu, "Type Supertypes", () -> open(LspCapability.TYPE_HIERARCHY, "lsp typehierarchy supertypes")),
                editorContextItem(menu, "Type Subtypes", () -> open(LspCapability.TYPE_HIERARCHY, "lsp typehierarchy subtypes")));
        }

        void update(EditorPane activePane) {
            pane = activePane;
            buffer = pane == null ? null : pane.getBuffer();
            revision = buffer == null ? -1 : buffer.documentRevision();
            offset = contextOffset();
            boolean applicable = !editor.agentOwnsEditor() && offset >= 0 && buffer != null
                && buffer.hasFilePath() && !buffer.isLargeFile();
            var kind = applicable ? editor.lspController.hierarchyAt(buffer, offset) : null;
            var text = applicable ? buffer.textSnapshot() : null;
            boolean showHover = text != null && offset < text.length() && Character.isJavaIdentifierPart(text.charAt(offset));
            String hoverUnavailable = showHover ? editor.lspController.symbolActionUnavailable(buffer, LspCapability.HOVER) : null;
            hover.setVisible(showHover);
            hover.setEnabled(showHover && hoverUnavailable == null);
            hover.setToolTipText(hoverUnavailable);
            String unavailable = kind == null ? null : editor.lspController.symbolActionUnavailable(buffer, kind.capability);
            separator.setVisible(showHover || kind != null);
            var capability = kind == null ? null : kind.capability;
            update(calls, capability == LspCapability.CALL_HIERARCHY, unavailable);
            update(types, capability == LspCapability.TYPE_HIERARCHY, unavailable);
        }

        private int contextOffset() {
            if (!(EventQueue.getCurrentEvent() instanceof java.awt.event.MouseEvent mouse) || mouse.getComponent() != textArea) {
                return textArea.getCaretPosition();
            }
            int position = textArea.viewToModel2D(mouse.getPoint());
            try {
                // Swing returns the nearest caret boundary. Use the glyph under the pointer.
                if (position > 0 && position > textArea.getLineStartOffset(textArea.getLineOfOffset(position))) {
                    var boundary = textArea.modelToView2D(position);
                    if (boundary != null && mouse.getX() < boundary.getX()
                        && mouse.getY() >= boundary.getY() && mouse.getY() < boundary.getMaxY()) return position - 1;
                }
            } catch (BadLocationException ignored) { }
            return position;
        }

        private void update(List<JMenuItem> items, boolean visible, String unavailable) {
            for (var item : items) {
                item.setVisible(visible);
                item.setEnabled(visible && unavailable == null);
                item.setToolTipText(visible ? unavailable : null);
            }
        }

        private void open(LspCapability capability, String command) {
            if (editor.agentOwnsEditor() || pane != editor.getActivePane() || buffer == null
                || pane.getBuffer() != buffer || buffer.documentRevision() != revision
                || editor.lspController.symbolActionUnavailable(buffer, capability) != null) return;
            textArea.setCaretPosition(offset);
            editor.showMessage(editor.commandHandler.execute(command));
        }
    }

    private static JMenuItem editorContextItem(JPopupMenu menu, String label, Runnable action) {
        JMenuItem item = new JMenuItem(label);
        item.addActionListener(event -> action.run());
        menu.add(item);
        return item;
    }

    private void runEditorContextClipboard(JTextArea textArea, int key) {
        if (editor.configManager.getKeymapProfile() == KeymapProfile.PLAIN && !editor.extraSelections.isEmpty()
            && editor.inputController.performPlainMultiSelectionClipboard(key)) return;
        switch (key) {
            case KeyEvent.VK_X -> { if (textArea.isEditable()) textArea.cut(); }
            case KeyEvent.VK_C -> textArea.copy();
            case KeyEvent.VK_V -> { if (textArea.isEditable()) textArea.paste(); }
            default -> { }
        }
    }

    private static boolean clipboardContainsText() {
        try {
            return Toolkit.getDefaultToolkit().getSystemClipboard().isDataFlavorAvailable(DataFlavor.stringFlavor);
        } catch (HeadlessException | IllegalStateException ignored) {
            return false;
        }
    }


    private void installExplorerFileDropTarget(JTextArea textArea, EditorPane pane) {
        new DropTarget(textArea, DnDConstants.ACTION_COPY, new DropTargetAdapter() {
            @Override public void dragEnter(DropTargetDragEvent event) {
                acceptExplorerFileDrag(event, textArea);
            }

            @Override public void dragOver(DropTargetDragEvent event) {
                acceptExplorerFileDrag(event, textArea);
            }

            @Override public void dragExit(DropTargetEvent event) {
                clearExplorerFileDropPreview(textArea);
            }

            @Override public void drop(DropTargetDropEvent event) {
                clearExplorerFileDropPreview(textArea);
                if (!event.isDataFlavorSupported(FileTreePanel.EXPLORER_FILE_FLAVOR)) {
                    event.rejectDrop();
                    return;
                }
                try {
                    event.acceptDrop(DnDConstants.ACTION_COPY);
                    Transferable transferable = event.getTransferable();
                    Object value = transferable.getTransferData(FileTreePanel.EXPLORER_FILE_FLAVOR);
                    if (!(value instanceof File file) || !file.isFile()) {
                        event.dropComplete(false);
                        return;
                    }
                    FileTreeDropPlacement placement = FileTreeDropPlacement.forPoint(event.getLocation(), visibleDropBounds(textArea));
                    String result = editor.openFileInSplit(file, pane, placement.orientation, placement.newPaneFirst);
                    editor.showMessage(result);
                    event.dropComplete(result.startsWith("Opened in split:") || result.startsWith("Opening in split:"));
                } catch (Exception error) {
                    editor.showMessage("File drop failed: " + error.getMessage());
                    event.dropComplete(false);
                }
            }

            private void acceptExplorerFileDrag(DropTargetDragEvent event, JTextArea target) {
                if (event.isDataFlavorSupported(FileTreePanel.EXPLORER_FILE_FLAVOR)) {
                    event.acceptDrag(DnDConstants.ACTION_COPY);
                    showExplorerFileDropPreview(target, event.getLocation());
                } else {
                    event.rejectDrag();
                    clearExplorerFileDropPreview(target);
                }
            }
        }, true);
    }


    private void showExplorerFileDropPreview(JTextArea area, Point point) {
        FileTreeDropPlacement placement = FileTreeDropPlacement.forPoint(point, visibleDropBounds(area));
        if (placement == explorerDropPreviews.put(area, placement)) return;
        area.repaint();
    }

    private void clearExplorerFileDropPreview(JTextArea area) {
        if (explorerDropPreviews.remove(area) != null) area.repaint();
    }

    private void paintExplorerFileDropPreview(Graphics graphics, JTextArea area) {
        FileTreeDropPlacement placement = explorerDropPreviews.get(area);
        if (placement == null || area.getWidth() <= 0 || area.getHeight() <= 0) return;
        int inset = UiZoom.scale(8, editor.configManager.getUiZoom());
        Rectangle region = placement.previewBounds(visibleDropBounds(area));
        Rectangle preview = new Rectangle(region.x + inset, region.y + inset,
            Math.max(0, region.width - inset * 2), Math.max(0, region.height - inset * 2));
        if (preview.isEmpty()) return;
        Graphics2D overlay = (Graphics2D) graphics.create();
        try {
            Color accent = editor.configManager.getSelectionColor();
            overlay.setComposite(AlphaComposite.SrcOver.derive(0.30f));
            overlay.setColor(accent);
            overlay.fill(preview);
            overlay.setComposite(AlphaComposite.SrcOver);
            overlay.setColor(editor.configManager.getCaretColor());
            overlay.setStroke(new BasicStroke(Math.max(1f, UiZoom.scale(2, editor.configManager.getUiZoom()))));
            overlay.drawRect(preview.x, preview.y, Math.max(0, preview.width - 1), Math.max(0, preview.height - 1));
        } finally {
            overlay.dispose();
        }
    }

    private Rectangle visibleDropBounds(JTextArea area) {
        Rectangle visible = area.getVisibleRect();
        if (visible.width > 0 && visible.height > 0) return visible;
        return new Rectangle(0, 0, Math.max(0, area.getWidth()), Math.max(0, area.getHeight()));
    }


    static enum FileTreeDropPlacement {
        LEFT(WindowLayoutNode.Orientation.HORIZONTAL, true),
        RIGHT(WindowLayoutNode.Orientation.HORIZONTAL, false),
        TOP(WindowLayoutNode.Orientation.VERTICAL, true),
        BOTTOM(WindowLayoutNode.Orientation.VERTICAL, false);

        final WindowLayoutNode.Orientation orientation;
        final boolean newPaneFirst;

        FileTreeDropPlacement(WindowLayoutNode.Orientation orientation, boolean newPaneFirst) {
            this.orientation = orientation;
            this.newPaneFirst = newPaneFirst;
        }

        static FileTreeDropPlacement forPoint(Point point, Dimension size) {
            if (point == null || size == null || size.width <= 0 || size.height <= 0) {
                return RIGHT;
            }
            int horizontalEdge = Math.max(1, size.width / 4);
            if (point.x < horizontalEdge) return LEFT;
            if (point.x >= size.width - horizontalEdge) return RIGHT;
            return point.y < size.height / 2 ? TOP : BOTTOM;
        }

        static FileTreeDropPlacement forPoint(Point point, Rectangle bounds) {
            if (bounds == null) return RIGHT;
            Point relative = point == null ? null : new Point(point.x - bounds.x, point.y - bounds.y);
            return forPoint(relative, bounds.getSize());
        }

        Rectangle previewBounds(Dimension size) {
            int width = Math.max(0, size == null ? 0 : size.width);
            int height = Math.max(0, size == null ? 0 : size.height);
            return switch (this) {
                case LEFT -> new Rectangle(0, 0, width / 2, height);
                case RIGHT -> new Rectangle(width / 2, 0, width - width / 2, height);
                case TOP -> new Rectangle(0, 0, width, height / 2);
                case BOTTOM -> new Rectangle(0, height / 2, width, height - height / 2);
            };
        }

        Rectangle previewBounds(Rectangle bounds) {
            if (bounds == null) return new Rectangle();
            Rectangle preview = previewBounds(bounds.getSize());
            preview.translate(bounds.x, bounds.y);
            return preview;
        }
    }


    void bindActivePane(EditorPane pane) {
        if (pane == null) {
            return;
        }
        editor.cancelMarkdownHeadingEdit();
        editor.cancelMarkdownLinkNavigation();
        editor.cancelLspDefinition();
        editor.dismissCompletionPopupForCaretMove();
        clearDiagnosticPresentation();
        clearRevealedProblem();
        editor.writingArea = pane.getTextArea();
        editor.lineNumberPanel = pane.getLineNumberPanel();
        editor.editorScrollPane = pane.getScrollPane();
        editor.searchManager = pane.getSearchManager();
        if (pane.getBuffer() != null) editor.undoManager = pane.getBuffer().getUndoManager();
        if (editor.inlineFindBar != null) editor.inlineFindBar.onBufferChanged();
        editor.navigationContextChanged(pane);
        editor.scheduleDiagnosticRefresh();
    }


    EditorPane getActivePane() {
        if (editor.activePaneIndex < 0 || editor.activePaneIndex >= editor.editorPanes.size()) {
            return null;
        }
        return editor.editorPanes.get(editor.activePaneIndex);
    }


    void activateEditorPane(EditorPane pane) {
        int index = editor.editorPanes.indexOf(pane);
        if (index < 0 || pane.isHiddenByFocusMode() || index == editor.activePaneIndex) {
            return;
        }
        EditorPane previous = getActivePane();
        editor.detachActiveDocumentListener();
        editor.clearLspDecorations();
        editor.activePaneIndex = index;
        bindActivePane(pane);
        editor.writingArea.setTabSize(editor.effectiveTabSize(pane.getBuffer()));
        editor.attachActiveDocumentListener();
        editor.currentBufferIndex = pane.getBuffer() == null ? -1 : editor.buffers.indexOf(pane.getBuffer());
        editor.updateCurrentLineHighlight();
        editor.refreshLineNumberPanel();
        editor.refreshLspDecorations();
        editor.applySyntaxHighlighting();
        updateStatusBar();
        editor.refreshLimelight();
        refreshPaneFocus();
        if (paneCaretMotion == null && previous != null && pane.getTextArea().isShowing() && UiMotion.enabled(pane.getTextArea()))
            paneCaretMotion = new PaneCaretMotion(editor);
        if (paneCaretMotion != null) paneCaretMotion.transfer(previous, pane);
    }

    void releasePanePresentation(EditorPane pane) {
        JTextArea area = pane.getTextArea();
        if (revealedProblem != null && revealedProblem.area() == area) clearRevealedProblem();
        if (editor.activeMinimapPanel != null && editor.activeMinimapPanel.shows(area)) editor.activeMinimapPanel = null;
        if (pendingPaintArea == area) {
            pendingInputNanos = pendingPaintNanos = pendingDocumentNanos = 0L;
            pendingPaintArea = null;
        }
    }

    void refreshPaneFocus() {
        boolean multiple = editor.editorPanes.stream().filter(pane -> !pane.isHiddenByFocusMode()).count() > 1;
        int line = UiZoom.scale(2, editor.configManager.getUiZoom());
        for (int index = 0; index < editor.editorPanes.size(); index++) {
            EditorPane pane = editor.editorPanes.get(index);
            boolean active = index == editor.activePaneIndex;
            pane.getScrollPane().setViewportBorder(multiple ? BorderFactory.createMatteBorder(line, 0, 0, 0,
                active ? editor.configManager.getFocusColor() : editor.configManager.getSubtleBorderColor()) : null);
            pane.getScrollPane().putClientProperty("shed.activePane", active);
            pane.getScrollPane().getAccessibleContext().setAccessibleName((active ? "Active editor pane " : "Editor pane ") + (index + 1));
        }
    }

    void requestActivePaneFocus() {
        EditorPane pane = getActivePane();
        if (pane != null && pane.getTerminalPane() != null) {
            pane.getTerminalPane().requestFocusInWindow();
            return;
        }
        if (pane != null && pane.getAlternateComponent() != null) {
            pane.getAlternateComponent().requestFocusInWindow();
            return;
        }
        if (pane != null && pane.getMarkdownPreviewComponent() instanceof MarkdownPreviewPane preview) {
            preview.requestPreviewFocus();
            return;
        }
        if (editor.writingArea != null) {
            editor.writingArea.requestFocusInWindow();
        }
    }


    void showComparison(String title,String text){
        comparison=new ReadOnlyComparisonPanel(title,text,editor.resolveEditorFont(),()->{dismissComparison();editor.requestActivePaneFocus();},editor::showScratchBuffer);
        renderWindowLayout();
    }
    void refreshComparisonAppearance(){if(comparison!=null)comparison.appearance(editor.resolveEditorFont());}
    void dismissComparison(){if(comparison!=null){comparison=null;renderWindowLayout();}}

    void renderWindowLayout() {
        if (editor.focusModeController != null) editor.focusModeController.syncChrome();
        int width = editor.editorHostPanel.getWidth() > 0 ? editor.editorHostPanel.getWidth() : editor.getWidth();
        int height = editor.editorHostPanel.getHeight() > 0 ? editor.editorHostPanel.getHeight() : editor.getHeight();
        Component next = editor.windowLayoutRoot == null ? new JPanel()
            : editor.windowLayoutRoot.render(getActivePane(), width, height);
        if (next == null) next = new JPanel();
        if (comparison != null) next = comparison;
        if (editor.renderedLayoutComponent != next) {
            if (editor.renderedLayoutComponent != null) editor.editorHostPanel.remove(editor.renderedLayoutComponent);
            editor.renderedLayoutComponent = next;
            editor.editorHostPanel.add(next, BorderLayout.CENTER);
        }
        editor.updateZenModeLayout();
        refreshPaneFocus();
        editor.editorHostPanel.revalidate();
        editor.editorHostPanel.repaint();
    }

    void showToolWindow() {
        if (editor.toolWindowHost == null) return;
        editor.workbenchDocks.showBottom(true);
        editor.toolWindowHost.refreshActive();
    }

    void hideToolWindow() {
        if (editor.toolWindowHost == null) return;
        editor.workbenchDocks.showBottom(false);
        editor.workbenchDocks.showRight(false);
        editor.requestActivePaneFocus();
    }


    Font resolveEditorFont() {
        int fontSize = UiZoom.scale(editor.configManager.getFontSize(), editor.configManager.getUiZoom());
        if (editor.stagedStartupPending && editor.stagedStartupFont != null
            && "Monospaced".equalsIgnoreCase(editor.configManager.getFontFamily())) {
            return editor.stagedStartupFont.deriveFont((float) fontSize);
        }
        String configuredFamily = editor.configManager.getFontFamily();
        Font configuredFont = resolveInstalledFont(configuredFamily, fontSize);
        return configuredFont != null ? configuredFont : new Font(Font.MONOSPACED, Font.PLAIN, fontSize);
    }

    Font resolveGitDiffFont() {
        Font editorFont = resolveEditorFont();
        if (usingStagedUiFont()) return editorFont.deriveFont(editorFont.getStyle(), (float) resolveUiFont().getSize());
        return new Font(BundledEditorFont.familyForLookup(editorFont), editorFont.getStyle(), resolveUiFont().getSize());
    }

    void applyEditorScrollBarVisibility() {
        boolean visible = editor.configManager.getEditorScrollbarsVisible();
        for (EditorPane pane : editor.editorPanes) {
            applyEditorScrollBarVisibility(pane.getScrollPane(), visible);
        }
    }

    private void applyEditorScrollBarVisibility(JScrollPane scrollPane) {
        applyEditorScrollBarVisibility(scrollPane, editor.configManager.getEditorScrollbarsVisible());
    }

    static void applyEditorScrollBarVisibility(JScrollPane scrollPane, boolean visible) {
        if (scrollPane == null) {
            return;
        }
        int verticalPolicy = visible ? JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED : JScrollPane.VERTICAL_SCROLLBAR_NEVER;
        int horizontalPolicy = visible ? JScrollPane.HORIZONTAL_SCROLLBAR_AS_NEEDED : JScrollPane.HORIZONTAL_SCROLLBAR_NEVER;
        scrollPane.setVerticalScrollBarPolicy(verticalPolicy);
        scrollPane.setHorizontalScrollBarPolicy(horizontalPolicy);
    }

    static void applyEditorTextRenderingHints(Graphics2D graphics) {
        if (graphics == null) {
            return;
        }
        graphics.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        graphics.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        graphics.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_OFF);
    }

    Font resolveUiFont() {
        Font systemFont = systemUiFonts.getOrDefault("Label.font", new Font(Font.DIALOG, Font.PLAIN, 13));
        return configuredUiFont(systemFont);
    }

    Font resolveUiFont(float unscaledSize) {
        if (usingStagedUiFont()) return stagedUiFont(Font.PLAIN, UiZoom.scale(Math.round(unscaledSize), editor.configManager.getUiZoom()));
        Font systemFont = systemUiFonts.getOrDefault("Label.font", new Font(Font.DIALOG, Font.PLAIN, 13));
        Font configuredFamily = resolveInstalledFont(editor.configManager.getUiFontFamily(), Math.max(1, Math.round(unscaledSize)));
        String family = configuredFamily == null ? Font.DIALOG : BundledEditorFont.familyForLookup(configuredFamily);
        return new Font(family, Font.PLAIN, UiZoom.scale(Math.round(unscaledSize), editor.configManager.getUiZoom()));
    }

    Font resolveUiFontAtSize(int size) {
        if (usingStagedUiFont()) return stagedUiFont(Font.PLAIN, size);
        Font systemFont = systemUiFonts.getOrDefault("Label.font", new Font(Font.DIALOG, Font.PLAIN, 13));
        int resolvedSize = Math.max(1, size);
        Font configuredFamily = resolveInstalledFont(editor.configManager.getUiFontFamily(), resolvedSize);
        String family = configuredFamily == null ? Font.DIALOG : BundledEditorFont.familyForLookup(configuredFamily);
        return new Font(family, Font.PLAIN, resolvedSize);
    }

    Font resolveTerminalFont() {
        int fontSize = UiZoom.scale(editor.configManager.getTerminalFontSize(), editor.configManager.getUiZoom());
        // Theme refresh re-resolves the configured terminal family once system fonts are loaded.
        if (usingStagedUiFont()) return editor.stagedStartupFont.deriveFont((float) fontSize);
        Font configuredFont = resolveInstalledFont(editor.configManager.getTerminalFontFamily(), fontSize);
        return configuredFont != null ? configuredFont : new Font(Font.MONOSPACED, Font.PLAIN, fontSize);
    }

    void applyUiFont() {
        applyUiFontWithProfile(null);
    }

    private void applyStagedFontRecursively(Component component) {
        Font existing = component.getFont();
        if (existing != null) {
            Font temporary = editor.stagedStartupFont.deriveFont(existing.getStyle(), (float) existing.getSize());
            component.setFont(new FontUIResource(temporary));
        }
        if (component instanceof Container container) {
            for (Component child : container.getComponents()) applyStagedFontRecursively(child);
        }
    }

    void prepareStagedWindow() {
        if (editor.stagedStartupPending) applyStagedFontRecursively(editor.getRootPane());
    }

    /**
     * Attaches the menu bar and footer while system fonts are still loading. Every font they
     * receive is derived from a staged physical font, so nothing waits for the font scan.
     */
    void attachStagedChrome() {
        if (!editor.stagedChromePending) return;
        boolean editorHadFocus = editor.writingArea != null && editor.writingArea.isFocusOwner();
        editor.stagedChromePending = false;
        if (editor.stagedStartupPending) installStagedFontDefaults();
        // Fonts go into UIManager before the menu bar is created or the footer is attached.
        editor.add(editor.footerPanel, BorderLayout.SOUTH);
        applyUiFont();
        editor.setJMenuBar(ShedMenuBar.create(editor));
        applyUiFont(editor.getJMenuBar());
        editor.revalidate();
        editor.repaint();
        if (editorHadFocus) editor.writingArea.requestFocusInWindow();
    }

    /**
     * Replaces the staged fonts with the configured system fonts once the font scan has finished,
     * then attaches the tool windows, whose styled text resolves fonts by family name.
     */
    void finishStagedStartup() {
        if (!editor.stagedStartupPending) return;
        attachStagedChrome();
        boolean editorHadFocus = editor.writingArea != null && editor.writingArea.isFocusOwner();
        editor.stagedStartupPending = false;
        restoreStagedFontDefaults();
        applyUiFont();
        editor.toolWindowHost = new ToolWindowHost(editor);
        editor.toolWindowHost.setVisible(false);
        editor.workbenchDocks.install(editor.toolWindowHost, editor.toolWindowHost.rightDock());
        editor.editorToolSplit.setDividerSize(0);
        editor.editorToolSplit.setDividerLocation(1.0);
        Font editorFont = resolveEditorFont();
        for (EditorPane pane : editor.editorPanes) {
            JTextArea area = pane.getTextArea();
            area.setFont(editorFont);
            pane.getScrollPane().getVerticalScrollBar().setUnitIncrement(
                Math.max(16, area.getFontMetrics(editorFont).getHeight()));
        }
        editor.applyThemeColors();
        editor.revalidate();
        editor.repaint();
        editor.sessionConfigController.restoreWorkbenchTools();
        if (editor.pendingStartupToolTab != null) {
            ToolWindowHost.Tab tab = editor.pendingStartupToolTab;
            editor.pendingStartupToolTab = null;
            editor.toolWindowHost.showTab(tab);
            if (tab == ToolWindowHost.Tab.PROBLEMS && editor.pendingStartupProblemsFilter != null) {
                ProblemsToolPanel panel = editor.toolWindowHost.problemsPanel();
                if (panel != null) panel.selectFilter(editor.pendingStartupProblemsFilter);
            }
        }
        editor.pendingStartupProblemsFilter = null;
        var report=editor.pendingStartupReport;editor.pendingStartupReport=null;
        if(report!=null)editor.toolWindowHost.showReport(report.tab(),report.title(),report.text());
        if (editorHadFocus) editor.writingArea.requestFocusInWindow();
    }

    /**
     * Look-and-feel fonts that {@link #applyUiFont()} does not replace (for example {@code defaultFont}
     * and menu accelerator fonts) would otherwise trigger the system font scan when a menu is measured.
     */
    private void installStagedFontDefaults() {
        stagedFontDefaults.clear();
        List<String> keys = new ArrayList<>();
        for (Object key : UIManager.getDefaults().keySet())
            if (key instanceof String name && !systemUiFonts.containsKey(name)) keys.add(name);
        for (String key : keys) {
            // get() resolves lazy look-and-feel values, such as accelerator fonts, without measuring them.
            if (UIManager.get(key) instanceof Font font) {
                stagedFontDefaults.put(key, font);
                UIManager.put(key, new FontUIResource(stagedUiFont(font.getStyle(), font.getSize())));
            }
        }
    }

    private void restoreStagedFontDefaults() {
        for (Map.Entry<Object, Font> entry : stagedFontDefaults.entrySet()) UIManager.put(entry.getKey(), entry.getValue());
        stagedFontDefaults.clear();
    }

    private boolean usingStagedUiFont() {
        return editor.stagedStartupPending && editor.stagedUiFont != null;
    }

    private Font stagedUiFont(int style, int size) {
        return editor.stagedUiFont.deriveFont(style, (float) Math.max(1, size));
    }

    private void applyUiFontWithProfile(StartupProfile profile) {
        editor.getRootPane().putClientProperty("prefers.reduced.motion", editor.configManager.getUiReduceMotion());
        FontUIResource interfaceFont = new FontUIResource(resolveUiFont());
        for (String type : new String[] {"Label", "Button", "ToggleButton", "CheckBox", "RadioButton", "TextField", "TextArea",
            "PasswordField", "FormattedTextField", "ComboBox", "List", "Tree", "Table", "TableHeader", "TabbedPane",
            "MenuBar", "Menu", "MenuItem", "CheckBoxMenuItem", "RadioButtonMenuItem", "ToolTip", "OptionPane", "TitledBorder"})
            UIManager.put(type + ".font", interfaceFont);
        boolean first = true;
        for (Map.Entry<Object, Font> entry : systemUiFonts.entrySet()) {
            UIManager.put(entry.getKey(), new FontUIResource(configuredUiFont(entry.getValue())));
            if (first) {
                if (profile != null) profile.mark("UI first font value");
                first = false;
            }
        }
        if (profile != null) profile.mark("UI font values");
        SwingUtilities.updateComponentTreeUI(editor);
        if (profile != null) profile.mark("UI font tree refresh");
        applyFooterUiMetrics();
        if (profile != null) profile.mark("UI font footer");
        for (Window window : Window.getWindows()) {
            if (window != editor && window.isDisplayable() && (!(window instanceof JDialog dialog)
                || !Boolean.TRUE.equals(dialog.getRootPane().getClientProperty(DIALOG_UI_MANAGED_PROPERTY)))) {
                applyUiFont(window);
                if (window instanceof JDialog dialog) applyDialogSize(dialog);
            }
        }
        if (profile != null) profile.mark("UI font other windows");
    }

    void applyInitialUiTheme() {
        // The delegates were just created from the installed defaults.
        UiThemeColors colors = uiThemeColors();
        applyUiThemeRecursively(editor, colors);
        if (commandPathPopup != null) applyUiThemeRecursively(commandPathPopup, colors);
    }

    /** Applies the selected Shed palette to every standard Swing surface. */
    void applyUiTheme() {
        installUiThemeDefaults();
        applyUiTheme(editor);
        if (commandPathPopup != null) applyUiTheme(commandPathPopup);
        for (Window window : Window.getWindows()) {
            if (window != editor && window.isDisplayable()) applyUiTheme(window);
        }
    }

    void applyUiTheme(Component root) {
        if (root == null) return;
        SwingUtilities.updateComponentTreeUI(root);
        applyUiThemeRecursively(root, uiThemeColors());
        if (root instanceof Container container) {
            container.revalidate();
            container.repaint();
        }
    }

    void applyDensity() {
        // Keep source TextUI/View instances, colors, fonts and layout ownership intact.
        if (comparison != null) comparison.appearance(editor.resolveEditorFont());
        if (editor.workbenchHeader != null) editor.workbenchHeader.refreshDensity();
        if (editor.openEditorsBar != null) editor.openEditorsBar.refreshDensity();
        if (editor.terminalController != null) editor.terminalController.workbench().refreshDensity();
        if (editor.explorerSidebar != null) editor.explorerSidebar.dividerSize(UiZoom.scale(6, editor.configManager.getUiZoom()));
        if (editor.fileExplorer != null) editor.fileExplorer.refreshDensity();
        if (editor.outlineDialog != null) editor.outlineDialog.refreshDensity();
        if (editor.toolWindowHost != null) editor.toolWindowHost.refreshDensity();
        if (editor.workbenchDocks != null) editor.workbenchDocks.dividerSize(UiZoom.scale(6, editor.configManager.getUiZoom()));
        for (EditorPane pane : editor.editorPanes) {
            if (pane.getAlternateComponent() instanceof FileTreePanel tree) tree.refreshDensity();
        }
        applyFooterUiMetrics();
        for (Window window : Window.getWindows()) {
            if (window.isDisplayable() && UiDensity.owner(window) == editor) applyDensityRecursively(window);
        }
        editor.revalidate(); editor.repaint();
    }

    private void applyDensityRecursively(Component component) {
        UiDensity density = editor.configManager.getUiDensity();
        double zoom = editor.configManager.getUiZoom();
        if (component instanceof JList<?> list && Boolean.TRUE.equals(list.getClientProperty(UiDensity.PICKER_LIST))) {
            list.setFixedCellHeight(density.pickerHeight(list, zoom));
            if (list.getSelectedIndex() >= 0) list.ensureIndexIsVisible(list.getSelectedIndex());
        } else if (component instanceof JTextField field && Boolean.TRUE.equals(field.getClientProperty(UiDensity.PICKER_FILTER))) {
            field.setPreferredSize(new Dimension(1, density.pickerHeight(field, zoom)));
        } else if (component instanceof JTabbedPane tabs && tabs.getUI() instanceof WorkbenchStyle.TabsUI ui) {
            ui.refreshDensity();
        }
        if (component instanceof Container container && !(component instanceof javax.swing.text.JTextComponent)) {
            for (Component child : container.getComponents()) applyDensityRecursively(child);
        }
    }

    private void installUiThemeDefaults() {
        UiThemeColors colors = uiThemeColors();
        putUiColor(colors.surface(),
            "control", "Panel.background", "Viewport.background", "ScrollPane.background", "SplitPane.background",
            "TabbedPane.background", "OptionPane.background", "FileChooser.background", "Dialog.background");
        putUiColor(colors.raised(),
            "Button.background", "ToggleButton.background", "ToolBar.background", "MenuBar.background", "Menu.background",
            "MenuItem.background", "CheckBoxMenuItem.background", "RadioButtonMenuItem.background", "PopupMenu.background",
            "ScrollBar.background", "ProgressBar.background", "TableHeader.background");
        putUiColor(colors.field(),
            "TextField.background", "PasswordField.background", "FormattedTextField.background", "TextArea.background",
            "TextPane.background", "EditorPane.background", "ComboBox.background", "List.background", "Tree.background", "Table.background");
        putUiColor(colors.foreground(),
            "Label.foreground", "Button.foreground", "ToggleButton.foreground", "CheckBox.foreground", "RadioButton.foreground",
            "TextField.foreground", "PasswordField.foreground", "FormattedTextField.foreground", "TextArea.foreground",
            "TextPane.foreground", "EditorPane.foreground", "ComboBox.foreground", "List.foreground", "Tree.foreground",
            "Table.foreground", "TableHeader.foreground", "MenuBar.foreground", "Menu.foreground", "MenuItem.foreground",
            "CheckBoxMenuItem.foreground", "RadioButtonMenuItem.foreground", "OptionPane.messageForeground", "ToolTip.foreground",
            "TitledBorder.titleColor");
        putUiColor(colors.selection(),
            "TextField.selectionBackground", "PasswordField.selectionBackground", "FormattedTextField.selectionBackground",
            "TextArea.selectionBackground", "TextPane.selectionBackground", "EditorPane.selectionBackground",
            "List.selectionBackground", "Tree.selectionBackground", "Table.selectionBackground", "ComboBox.selectionBackground",
            "Menu.selectionBackground", "MenuItem.selectionBackground", "CheckBoxMenuItem.selectionBackground",
            "RadioButtonMenuItem.selectionBackground");
        putUiColor(colors.selectionText(),
            "TextField.selectionForeground", "PasswordField.selectionForeground", "FormattedTextField.selectionForeground",
            "TextArea.selectionForeground", "TextPane.selectionForeground", "EditorPane.selectionForeground",
            "List.selectionForeground", "Tree.selectionForeground", "Table.selectionForeground", "ComboBox.selectionForeground",
            "Menu.selectionForeground", "MenuItem.selectionForeground", "CheckBoxMenuItem.selectionForeground",
            "RadioButtonMenuItem.selectionForeground");
        putUiColor(colors.accent(), "TextField.caretForeground", "TextArea.caretForeground", "TextPane.caretForeground", "EditorPane.caretForeground",
            "ProgressBar.foreground", "Focus.color");
        putUiColor(colors.border(), "Table.gridColor", "Separator.foreground", "controlShadow", "controlDkShadow");
        putUiColor(colors.muted(), "Label.disabledForeground", "Button.disabledText", "MenuItem.disabledForeground");
        WorkbenchStyle.install(editor.configManager);
    }

    private UiThemeColors uiThemeColors() {
        Color surface = editor.configManager.getNormalColor();
        Color foreground = editor.configManager.getEditorForeground();
        return new UiThemeColors(surface, editor.configManager.getRaisedSurfaceColor(), editor.configManager.getFloatingSurfaceColor(),
            editor.configManager.getSubtleBorderColor(), foreground,
            editor.configManager.getMutedForegroundColor(), editor.configManager.getFocusColor(),
            editor.configManager.getSelectionColor(), editor.configManager.getSelectionTextColor());
    }

    private void applyUiThemeRecursively(Component component, UiThemeColors colors) {
        if (component instanceof JMenuBar menuBar) {
            if (useEmbeddedMacMenuStyle()) menuBar.setUI(new BasicMenuBarUI());
            menuBar.setOpaque(true);
            menuBar.setBackground(colors.surface());
            menuBar.setForeground(colors.foreground());
        }
        if (component instanceof JMenu menu && useEmbeddedMacMenuStyle()) menu.setUI(new BasicMenuUI());
        if (component instanceof JPanel panel) {
            panel.setBackground(colors.surface());
            panel.setForeground(colors.foreground());
            if (panel.getLayout() instanceof FlowLayout flow && !(flow instanceof WrappingFlowLayout)) {
                panel.setLayout(new WrappingFlowLayout(flow));
                panel.addComponentListener(new java.awt.event.ComponentAdapter() {
                    @Override public void componentResized(java.awt.event.ComponentEvent event) { panel.revalidate(); }
                });
            }
        }
        if (component instanceof JLabel label) label.setForeground(
            Boolean.TRUE.equals(label.getClientProperty("shed.setting.description"))
                || Boolean.TRUE.equals(label.getClientProperty("shed.muted")) ? colors.muted() : colors.foreground());
        if (!editor.stagedStartupPending && (component instanceof AbstractButton || component instanceof JTextField
            || component instanceof JComboBox<?> || component instanceof JList<?> || component instanceof JTable || component instanceof JTree))
            component.setFont(resolveUiFont());
        if (component instanceof AbstractButton button) {
            button.setBackground(colors.raised());
            button.setForeground(colors.foreground());
            if (button instanceof JCheckBox || button instanceof JRadioButton) button.setOpaque(false);
        }
        if (component instanceof JTextComponent text) {
            text.setBackground(component instanceof JTextField ? colors.field() : colors.surface());
            text.setForeground(colors.foreground());
            text.setCaretColor(colors.accent());
            text.setSelectionColor(colors.selection());
            text.setSelectedTextColor(colors.selectionText());
        }
        if (component instanceof JTextField field && Boolean.TRUE.equals(field.getClientProperty(UiDensity.PICKER_FILTER))
            && editor.configManager.getUiDensity() != UiDensity.DEFAULT) {
            field.setPreferredSize(new Dimension(1, editor.configManager.getUiDensity().pickerHeight(field, editor.configManager.getUiZoom())));
        }
        if (component instanceof JComboBox<?> combo) {
            combo.setBackground(colors.field());
            combo.setForeground(colors.foreground());
        }
        if (component instanceof JList<?> list) {
            list.setBackground(colors.field());
            list.setForeground(colors.foreground());
            list.setSelectionBackground(colors.selection());
            list.setSelectionForeground(colors.selectionText());
            if (!editor.stagedStartupPending) list.setFixedCellHeight(Boolean.TRUE.equals(list.getClientProperty(UiDensity.PICKER_LIST))
                ? editor.configManager.getUiDensity().pickerHeight(list, editor.configManager.getUiZoom())
                : Math.max(UiZoom.scale(40, editor.configManager.getUiZoom()),
                    list.getFontMetrics(list.getFont()).getHeight() + UiZoom.scale(12, editor.configManager.getUiZoom())));
        }
        if (component instanceof JTree tree) {
            tree.setBackground(colors.field());
            tree.setForeground(colors.foreground());
        }
        if (component instanceof JTable table) {
            table.setBackground(colors.field());
            table.setForeground(colors.foreground());
            table.setSelectionBackground(colors.selection());
            table.setSelectionForeground(colors.selectionText());
            table.setGridColor(colors.border());
            table.setShowGrid(false);
            table.setFillsViewportHeight(true);
            table.setIntercellSpacing(new Dimension(0, 0));
            table.setRowHeight(Math.max(UiZoom.scale(40, editor.configManager.getUiZoom()),
                table.getFontMetrics(table.getFont()).getHeight() + UiZoom.scale(12, editor.configManager.getUiZoom())));
            JTableHeader header = table.getTableHeader();
            if (header != null) {
                header.setBackground(colors.raised());
                header.setForeground(colors.foreground());
            }
        }
        if (component instanceof JScrollPane scroll) {
            scroll.setBackground(colors.surface());
            scroll.getViewport().setBackground(colors.surface());
            scroll.getHorizontalScrollBar().setBackground(colors.raised());
            scroll.getVerticalScrollBar().setBackground(colors.raised());
        }
        if (component instanceof JSplitPane split) {
            split.setBackground(colors.surface());
            split.setForeground(colors.border());
        }
        if (component instanceof JTabbedPane tabs) {
            tabs.setBackground(colors.surface());
            tabs.setForeground(colors.foreground());
        }
        if (component instanceof JProgressBar progress) {
            progress.setBackground(colors.raised());
            progress.setForeground(colors.accent());
        }
        if (component instanceof JComponent swing && swing.getBorder() instanceof javax.swing.border.TitledBorder border) {
            border.setTitleColor(colors.foreground());
        }
        if (component instanceof JComponent swing) WorkbenchStyle.refreshIntent(swing);
        if (component instanceof Container container) {
            for (Component child : container.getComponents()) applyUiThemeRecursively(child, colors);
        }
        if (component instanceof OutlineDialog outline) outline.refreshDensity();
    }

    private static boolean useEmbeddedMacMenuStyle() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("mac")
            && !Boolean.getBoolean("apple.laf.useScreenMenuBar");
    }

    private static void putUiColor(Color color, String... keys) {
        ColorUIResource resource = new ColorUIResource(color);
        for (String key : keys) UIManager.put(key, resource);
    }

    private static Color blend(Color first, Color second, double amount) {
        double ratio = Math.max(0.0, Math.min(1.0, amount));
        return new Color((int) Math.round(first.getRed() * (1.0 - ratio) + second.getRed() * ratio),
            (int) Math.round(first.getGreen() * (1.0 - ratio) + second.getGreen() * ratio),
            (int) Math.round(first.getBlue() * (1.0 - ratio) + second.getBlue() * ratio));
    }

    private record UiThemeColors(Color surface, Color raised, Color field, Color border, Color foreground, Color muted,
                                 Color accent, Color selection, Color selectionText) { }

    void prepareDialog(JDialog dialog, int unscaledWidth, int unscaledHeight) {
        if (dialog == null) return;
        dialog.getRootPane().putClientProperty(BASE_DIALOG_SIZE_PROPERTY, new Dimension(unscaledWidth, unscaledHeight));
        dialog.getContentPane().setPreferredSize(constrainDialogContentSize(dialog, unscaledWidth, unscaledHeight));
        applyUiTheme(dialog);
        applyUiFont(dialog);
        markDialogUiReady(dialog);
    }

    Dimension scaleUiDimension(int width, int height) {
        return new Dimension(UiZoom.scale(width, editor.configManager.getUiZoom()), UiZoom.scale(height, editor.configManager.getUiZoom()));
    }

    void markDialogUiReady(JDialog dialog) {
        if (dialog != null) dialog.getRootPane().putClientProperty(DIALOG_UI_READY_PROPERTY, Boolean.TRUE);
    }

    void markDialogUiFontsManaged(JDialog dialog) {
        if (dialog == null) return;
        markDialogUiReady(dialog);
        dialog.getRootPane().putClientProperty(DIALOG_UI_MANAGED_PROPERTY, Boolean.TRUE);
    }

    private void applyDialogSize(JDialog dialog) {
        if (dialog.isShowing() && isOwnedByEditor(dialog)) fitOwnedDialog(dialog);
    }

    Dimension fitPopupSize(Component anchor, Dimension requested) {
        if (requested == null) return new Dimension(1, 1);
        Rectangle usable = usableScreenBounds(anchor);
        return constrainSize(requested, new Dimension(usable.width, usable.height));
    }

    Point fitPopupLocation(Component anchor, Point requested, Dimension size) {
        Rectangle usable = usableScreenBounds(anchor);
        Dimension constrained = constrainSize(size, new Dimension(usable.width, usable.height));
        int maxX = usable.x + usable.width - constrained.width;
        int maxY = usable.y + usable.height - constrained.height;
        int x = Math.max(usable.x, Math.min(requested.x, maxX));
        int y = Math.max(usable.y, Math.min(requested.y, maxY));
        return new Point(x, y);
    }

    static Dimension constrainSize(Dimension requested, Dimension available) {
        int width = requested == null ? 1 : Math.max(1, requested.width);
        int height = requested == null ? 1 : Math.max(1, requested.height);
        int maximumWidth = available == null ? width : Math.max(1, available.width);
        int maximumHeight = available == null ? height : Math.max(1, available.height);
        return new Dimension(Math.min(width, maximumWidth), Math.min(height, maximumHeight));
    }

    private Dimension constrainDialogContentSize(JDialog dialog, int unscaledWidth, int unscaledHeight) {
        Dimension scaled = scaleUiDimension(unscaledWidth, unscaledHeight);
        Rectangle usable = dialogBounds(dialog);
        Dimension chrome = dialogChrome(dialog);
        Dimension contentBounds = new Dimension(
            Math.max(1, usable.width - chrome.width), Math.max(1, usable.height - chrome.height)
        );
        return constrainSize(scaled, contentBounds);
    }

    private static Dimension dialogChrome(JDialog dialog) {
        Insets window = dialog.getInsets();
        Insets root = dialog.getRootPane().getInsets();
        return new Dimension(window.left + window.right + root.left + root.right,
            window.top + window.bottom + root.top + root.bottom);
    }

    private Rectangle dialogBounds(JDialog dialog) {
        Window owner = dialog.getOwner();
        Rectangle screen = usableScreenBounds(owner == null ? dialog : owner);
        if (owner == null || !owner.isShowing() || detachedTool(dialog)) return screen;
        Rectangle available = screen.intersection(owner.getBounds());
        return available.isEmpty() ? screen : available;
    }

    private static boolean detachedTool(JDialog dialog) {
        return Boolean.TRUE.equals(dialog.getRootPane().getClientProperty(WorkbenchToolWindowPlacement.MANAGED_BOUNDS_PROPERTY));
    }

    private void fitOwnedDialog(JDialog dialog) {
        if (detachedTool(dialog) || !Boolean.TRUE.equals(dialog.getRootPane().getClientProperty(DIALOG_UI_READY_PROPERTY))) return;
        Rectangle available = dialogBounds(dialog);
        Dimension size = dialog.getSize();
        JRootPane root = dialog.getRootPane();
        if (root.getClientProperty(BASE_DIALOG_SIZE_PROPERTY) instanceof Dimension base) {
            Dimension content = constrainDialogContentSize(dialog, base.width, base.height);
            if (!content.equals(dialog.getContentPane().getPreferredSize())) dialog.getContentPane().setPreferredSize(content);
            Dimension chrome = dialogChrome(dialog);
            size = new Dimension(content.width + chrome.width, content.height + chrome.height);
        } else if (root.getClientProperty(PACKED_DIALOG_SIZE_PROPERTY) instanceof Dimension packed) {
            size = packed;
        } else {
            root.putClientProperty(PACKED_DIALOG_SIZE_PROPERTY, size);
        }
        size = constrainSize(size, available.getSize());
        Rectangle current = dialog.getBounds();
        int x = Math.clamp(current.x, available.x, available.x + available.width - size.width);
        int y = Math.clamp(current.y, available.y, available.y + available.height - size.height);
        // Separate requests keep undecorated X11 dialogs from jumping to the screen origin.
        if (size.width != current.width || size.height != current.height) dialog.setSize(size);
        if (x != current.x || y != current.y) dialog.setLocation(x, y);
    }

    private Rectangle usableScreenBounds(Component component) {
        GraphicsConfiguration configuration = component == null ? null : component.getGraphicsConfiguration();
        if (configuration == null) configuration = editor.getGraphicsConfiguration();
        if (configuration == null || GraphicsEnvironment.isHeadless()) {
            return new Rectangle(0, 0, Integer.MAX_VALUE, Integer.MAX_VALUE);
        }
        Rectangle screen = configuration.getBounds();
        Insets insets = Toolkit.getDefaultToolkit().getScreenInsets(configuration);
        int x = screen.x + insets.left + SCREEN_EDGE_MARGIN;
        int y = screen.y + insets.top + SCREEN_EDGE_MARGIN;
        int width = Math.max(1, screen.width - insets.left - insets.right - SCREEN_EDGE_MARGIN * 2);
        int height = Math.max(1, screen.height - insets.top - insets.bottom - SCREEN_EDGE_MARGIN * 2);
        return new Rectangle(x, y, width, height);
    }

    void applyUiFont(Component root) {
        if (root == null) return;
        applyUiFontRecursively(root);
        if (root instanceof Container container) {
            container.revalidate();
            container.repaint();
        }
    }

    private void applyUiFontRecursively(Component component) {
        Font font = component.getFont();
        if (component instanceof ChangeDiffView diff && Boolean.TRUE.equals(diff.getClientProperty("shed.git.diffTypography"))) {
            diff.setFont(resolveGitDiffFont());
        } else if (component instanceof JTextArea && font != null && usesCodeTypography(font)) {
            // Preserve explicit code fonts without turning prose descriptions into code.
            component.setFont(resolveEditorFont().deriveFont((float) resolveUiFont().getSize()));
        } else if (font != null) {
            component.setFont(resolveUiFont(baseUiFont(component, font)));
        }
        if (component instanceof JTable table) {
            int minimumRowHeight = Math.max(UiZoom.scale(40, editor.configManager.getUiZoom()),
                table.getFontMetrics(table.getFont()).getHeight() + UiZoom.scale(12, editor.configManager.getUiZoom()));
            table.setRowHeight(minimumRowHeight);
        }
        if (component instanceof Container container) {
            for (Component child : container.getComponents()) {
                applyUiFontRecursively(child);
            }
        }
    }

    private boolean usesCodeTypography(Font font) {
        String family = font.getFamily();
        return Font.MONOSPACED.equals(family)
            || family.equals(resolveEditorFont().getFamily()) && !family.equals(resolveUiFont().getFamily());
    }

    private Font baseUiFont(Component component, Font currentFont) {
        if (component instanceof JComponent swingComponent) {
            Object stored = swingComponent.getClientProperty(BASE_UI_FONT_PROPERTY);
            if (stored instanceof Font font) return font;
            Font base = relativeBaseUiFont(currentFont);
            swingComponent.putClientProperty(BASE_UI_FONT_PROPERTY, base);
            return base;
        }
        return relativeBaseUiFont(currentFont);
    }

    private Font relativeBaseUiFont(Font currentFont) {
        // Newly created controls already inherit the current zoom from UIDefaults.
        // Do not infer their base size from the platform's original font family:
        // our interface font (or a configured family) need not match that family.
        return currentFont.deriveFont(currentFont.getSize2D() * 13f / scaledUiBodySize());
    }

    private Font resolveUiFont(Font unscaledFont) {
        if (usingStagedUiFont())
            return stagedUiFont(unscaledFont.getStyle(), Math.max(1, Math.round(unscaledFont.getSize2D() * scaledUiBodySize() / 13f)));
        Font configuredFamily = resolveInstalledFont(editor.configManager.getUiFontFamily(), Math.max(1, unscaledFont.getSize()));
        String family = configuredFamily == null ? Font.DIALOG : BundledEditorFont.familyForLookup(configuredFamily);
        int size = Math.max(1, Math.round(unscaledFont.getSize2D() * scaledUiBodySize() / 13f));
        return new Font(family, unscaledFont.getStyle(), size);
    }

    private int scaledUiBodySize() {
        int requested = editor.configManager.getUiFontSize();
        return UiZoom.scale(requested == 0 ? 13 : requested, editor.configManager.getUiZoom());
    }

    private void applyFooterUiMetrics() {
        if (editor.statusBar == null || editor.commandBar == null) return;
        double zoom = editor.configManager.getUiZoom();
        int statusVerticalPadding = UiZoom.scale(editor.configManager.getUiDensity().statusPadding, zoom);
        int commandVerticalPadding = UiZoom.scale(editor.configManager.getUiDensity().commandPadding, zoom);
        Font font = resolveUiFont();
        editor.statusBar.setFont(font);
        if (editor.positionCue != null) {
            editor.positionCue.setFont(font);
            editor.positionCue.setBorder(BorderFactory.createEmptyBorder(statusVerticalPadding,
                UiZoom.scale(10, zoom), statusVerticalPadding, UiZoom.scale(10, zoom)));
        }
        editor.commandBar.setFont(font);
        editor.statusBar.setBorder(BorderFactory.createEmptyBorder(statusVerticalPadding, UiZoom.scale(10, zoom), statusVerticalPadding, UiZoom.scale(10, zoom)));
        editor.commandBar.setBorder(BorderFactory.createEmptyBorder(commandVerticalPadding, UiZoom.scale(10, zoom), commandVerticalPadding, UiZoom.scale(10, zoom)));
        int statusHeight = editor.statusBar.getFontMetrics(font).getHeight() + statusVerticalPadding * 2;
        int commandHeight = editor.commandBar.getFontMetrics(font).getHeight() + commandVerticalPadding * 2;
        editor.statusBar.setPreferredSize(new Dimension(0, statusHeight));
        editor.commandBar.setPreferredSize(new Dimension(0, commandHeight));
        if (editor.footerPanel != null) {
            refreshFooterBorder();
            editor.footerPanel.revalidate();
            editor.footerPanel.repaint();
        }
    }

    void refreshFooterBorder() {
        editor.footerPanel.setBorder(BorderFactory.createMatteBorder(1, 0, 0, 0,
            editor.configManager.getSubtleBorderColor()));
    }

    void applySourceInsets(JTextArea area) {
        double zoom = editor.configManager.getUiZoom();
        area.setBorder(BorderFactory.createEmptyBorder(UiZoom.scale(9, zoom), UiZoom.scale(10, zoom),
            UiZoom.scale(9, zoom), UiZoom.scale(10, zoom)));
    }

    private void installDialogUiScaling() {
        if (dialogUiScalingListenerInstalled) return;
        dialogUiScalingListenerInstalled = true;
        ComponentAdapter ownerBoundsListener = new ComponentAdapter() {
            @Override public void componentResized(ComponentEvent event) { fitChildren((Window) event.getComponent()); }
            @Override public void componentMoved(ComponentEvent event) { fitChildren((Window) event.getComponent()); }
            private void fitChildren(Window owner) {
                for (Window child : owner.getOwnedWindows()) {
                    if (child instanceof JDialog dialog && dialog.isShowing()) fitOwnedDialog(dialog);
                }
            }
        };
        editor.addComponentListener(ownerBoundsListener);
        java.awt.event.AWTEventListener listener = event -> {
            if (!(event instanceof WindowEvent windowEvent) || windowEvent.getID() != WindowEvent.WINDOW_OPENED
                || !(windowEvent.getWindow() instanceof JDialog dialog) || !isOwnedByEditor(dialog)) {
                return;
            }
            dialog.addComponentListener(ownerBoundsListener);
            SwingUtilities.invokeLater(() -> {
                if (!dialog.isShowing()) return;
                if (!Boolean.TRUE.equals(dialog.getRootPane().getClientProperty(DIALOG_UI_READY_PROPERTY))) {
                    applyUiTheme(dialog);
                    applyUiFont(dialog);
                    dialog.pack();
                    markDialogUiReady(dialog);
                }
                fitOwnedDialog(dialog);
            });
        };
        Toolkit.getDefaultToolkit().addAWTEventListener(listener, AWTEvent.WINDOW_EVENT_MASK);
        editor.addWindowListener(new java.awt.event.WindowAdapter() {
            @Override public void windowClosed(WindowEvent event) {
                editor.removeComponentListener(ownerBoundsListener);
                Toolkit.getDefaultToolkit().removeAWTEventListener(listener);
                dialogUiScalingListenerInstalled = false;
            }
        });
    }

    private boolean isOwnedByEditor(Window window) {
        for (Window owner = window.getOwner(); owner != null; owner = owner.getOwner()) if (owner == editor) return true;
        return false;
    }

    private Map<Object, Font> captureSystemUiFonts() {
        Map<Object, Font> fonts = new HashMap<>();
        for (Map.Entry<Object, Object> entry : UIManager.getDefaults().entrySet()) {
            if (entry.getKey() instanceof String key && key.endsWith(".font") && entry.getValue() instanceof Font font) {
                fonts.put(entry.getKey(), font);
            }
        }
        return fonts;
    }

    private Font configuredUiFont(Font systemFont) {
        int requestedSize = editor.configManager.getUiFontSize();
        // Staged startup requires the default UI family and size, so this matches the result below.
        if (usingStagedUiFont()) return stagedUiFont(Font.PLAIN, UiZoom.scale(requestedSize == 0 ? 13 : requestedSize, editor.configManager.getUiZoom()));
        Font configuredFamily = resolveInstalledFont(editor.configManager.getUiFontFamily(), Math.max(1, requestedSize));
        String family = configuredFamily == null ? Font.DIALOG : BundledEditorFont.familyForLookup(configuredFamily);
        int size = requestedSize == 0 ? 13 : requestedSize;
        return new Font(family, Font.PLAIN, UiZoom.scale(size, editor.configManager.getUiZoom()));
    }

    private void installUiZoomShortcuts() {
        bindUiZoomShortcut("shed.ui-zoom.in.ctrl.equals", KeyEvent.VK_EQUALS, InputEvent.CTRL_DOWN_MASK, 1);
        bindUiZoomShortcut("shed.ui-zoom.in.ctrl.plus", KeyEvent.VK_EQUALS, InputEvent.CTRL_DOWN_MASK | InputEvent.SHIFT_DOWN_MASK, 1);
        bindUiZoomShortcut("shed.ui-zoom.in.ctrl.plus-key", KeyEvent.VK_PLUS, InputEvent.CTRL_DOWN_MASK, 1);
        bindUiZoomShortcut("shed.ui-zoom.in.ctrl.numpad", KeyEvent.VK_ADD, InputEvent.CTRL_DOWN_MASK, 1);
        bindUiZoomShortcut("shed.ui-zoom.in.meta.equals", KeyEvent.VK_EQUALS, InputEvent.META_DOWN_MASK, 1);
        bindUiZoomShortcut("shed.ui-zoom.in.meta.plus", KeyEvent.VK_EQUALS, InputEvent.META_DOWN_MASK | InputEvent.SHIFT_DOWN_MASK, 1);
        bindUiZoomShortcut("shed.ui-zoom.in.meta.plus-key", KeyEvent.VK_PLUS, InputEvent.META_DOWN_MASK, 1);
        bindUiZoomShortcut("shed.ui-zoom.in.meta.numpad", KeyEvent.VK_ADD, InputEvent.META_DOWN_MASK, 1);
        bindUiZoomShortcut("shed.ui-zoom.out.ctrl", KeyEvent.VK_MINUS, InputEvent.CTRL_DOWN_MASK, -1);
        bindUiZoomShortcut("shed.ui-zoom.out.ctrl.numpad", KeyEvent.VK_SUBTRACT, InputEvent.CTRL_DOWN_MASK, -1);
        bindUiZoomShortcut("shed.ui-zoom.out.meta", KeyEvent.VK_MINUS, InputEvent.META_DOWN_MASK, -1);
        bindUiZoomShortcut("shed.ui-zoom.out.meta.numpad", KeyEvent.VK_SUBTRACT, InputEvent.META_DOWN_MASK, -1);
        bindUiZoomResetShortcut("shed.ui-zoom.reset.ctrl", KeyEvent.VK_0, InputEvent.CTRL_DOWN_MASK);
        bindUiZoomResetShortcut("shed.ui-zoom.reset.ctrl.numpad", KeyEvent.VK_NUMPAD0, InputEvent.CTRL_DOWN_MASK);
        bindUiZoomResetShortcut("shed.ui-zoom.reset.meta", KeyEvent.VK_0, InputEvent.META_DOWN_MASK);
        bindUiZoomResetShortcut("shed.ui-zoom.reset.meta.numpad", KeyEvent.VK_NUMPAD0, InputEvent.META_DOWN_MASK);
    }

    private void bindUiZoomShortcut(String id, int keyCode, int modifiers, int direction) {
        editor.getRootPane().getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(keyCode, modifiers), id);
        editor.getRootPane().getActionMap().put(id, new AbstractAction() {
            @Override public void actionPerformed(java.awt.event.ActionEvent event) {
                editor.showMessage(editor.adjustUiZoom(direction));
            }
        });
    }

    private void bindUiZoomResetShortcut(String id, int keyCode, int modifiers) {
        editor.getRootPane().getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(keyCode, modifiers), id);
        editor.getRootPane().getActionMap().put(id, new AbstractAction() {
            @Override public void actionPerformed(java.awt.event.ActionEvent event) {
                editor.showMessage(editor.resetUiZoom());
            }
        });
    }


    Font resolveInstalledFont(String family, int fontSize) {
        if (BundledEditorFont.matches(family)) return BundledEditorFont.atSize(fontSize);
        String installedFamily = FontFamilyCatalog.resolve(family);
        return installedFamily == null ? null : new Font(installedFamily, Font.PLAIN, fontSize);
    }


    private void setApplicationIcon() {
        try {
            Image icon = ApplicationIcon.image();
            if (icon == null) return;
            editor.setIconImages(List.of(icon));
            if (GraphicsEnvironment.isHeadless() || !Taskbar.isTaskbarSupported()) return;
            Taskbar taskbar = Taskbar.getTaskbar();
            if (taskbar.isSupported(Taskbar.Feature.ICON_IMAGE)) taskbar.setIconImage(icon);
        } catch (SecurityException | UnsupportedOperationException ignored) {}
    }


    void setMode(EditorMode mode) {
        EditorMode oldMode = editor.editorState.mode;
        if ((oldMode == EditorMode.VISUAL || oldMode == EditorMode.VISUAL_LINE) && mode != EditorMode.VISUAL && mode != EditorMode.VISUAL_LINE) {
            editor.editorState.lastVisualStart = editor.writingArea.getSelectionStart();
            editor.editorState.lastVisualEnd = editor.writingArea.getSelectionEnd();
            editor.editorState.lastVisualMode = oldMode;
        }
        editor.editorState.mode = mode;
        FileBuffer buffer = editor.getCurrentBuffer();
        editor.writingArea.setEditable(mode.isEditable() && (buffer == null || !buffer.isLargeFile()));
        editor.writingArea.setBackground(getModeBackground(mode));
        configureCommandPrompt(mode);
        editor.updateZenModeLayout();
        if (mode != EditorMode.COMMAND) {
            editor.clearSubstitutePreview();
        }
        updateStatusBar();
        if (oldMode != mode) {
        }
    }


    Color getModeBackground(EditorMode mode) {
        switch (mode) {
            case INSERT:
                return editor.configManager.getInsertColor();
            case VISUAL:
            case VISUAL_LINE:
                return editor.configManager.getVisualColor();
            case REPLACE:
                return editor.configManager.getReplaceColor();
            case COMMAND:
            case SEARCH:
                return editor.configManager.getCommandColor();
            case NORMAL:
            default:
                return editor.configManager.getNormalColor();
        }
    }


    void updateStatusBar() {
        if (editor.openEditorsBar != null) editor.openEditorsBar.refresh();
        if (editor.workbenchHeader != null) editor.workbenchHeader.refresh();
        long started = System.nanoTime();
        FileBuffer buffer = editor.getCurrentBuffer();
        StringBuilder status = new StringBuilder();
        if (buffer != null && !editor.openEditorsBar.isVisible()) {
            status.append(buffer.getDisplayName());
            if (buffer.isModified()) {
                status.append(" [+]");
            }
            status.append("  ");
        }

        try {
            int pos = editor.writingArea.getCaretPosition();
            int line = editor.writingArea.getLineOfOffset(pos);
            int col = pos - editor.writingArea.getLineStartOffset(line);
            status.append("Ln ").append(line + 1).append(", Col ").append(col + 1);
        } catch (BadLocationException e) {
            status.append("Ln 1, Col 1");
        }

        EditorMode modeForStatus = editor.editorState.mode == null ? EditorMode.NORMAL : editor.editorState.mode;
        status.append("   ·   ").append(modeForStatus.getDisplayName());
        if (editor.gitBranch != null && !editor.gitBranch.isEmpty()) {
            status.append("   ·   ").append(editor.gitBranch);
        }
        if (buffer != null) {
            status.append("   ");
            appendLspStatus(status, buffer);
        }
        int lineCount = editor.writingArea.getLineCount();
        if (buffer != null && buffer.isLargeFile() && buffer.isShowingPreviewOnly()) {
            status.append("   ·   Read-only preview");
        }

        String message = editor.lastMessage;
        if (message == null || message.isBlank()) message = inlinePeekMessage(buffer);
        String statusText = message == null || message.isBlank() ? status.toString().stripTrailing()
            : message.lines().findFirst().orElse("");
        if (!statusText.equals(editor.statusBar.getText())) {
            editor.statusBar.setText(statusText);
        }
        String breadcrumb = editor.findCurrentBreadcrumb();
        String details = buffer == null ? null : "File: " + buffer.getDisplayName()
            + (buffer.isModified() ? " (unsaved)" : "") + " · " + languageDisplayName(buffer)
            + " · " + buffer.getEncoding() + "/" + buffer.getLineEndingLabel()
            + " · " + lineCount + (lineCount == 1 ? " line" : " lines")
            + (breadcrumb == null || breadcrumb.isBlank() ? "" : " · " + breadcrumb);
        if (message != null && !message.isBlank()) details = message;
        if (!java.util.Objects.equals(details, editor.statusBar.getToolTipText())) editor.statusBar.setToolTipText(details);
        updatePositionCue();

        boolean prompt = editor.editorState.mode == EditorMode.COMMAND || editor.editorState.mode == EditorMode.SEARCH;
        setCommandBarDisplay(prompt ? editor.editorState.commandBuffer : "", prompt);
        if (editor.perfService != null) {
            editor.perfService.recordDuration("status.render", started, "lines=" + editor.writingArea.getLineCount());
        }
    }

    void requestStatusBarRefresh() {
        if (editor.statusBar == null) {
            return;
        }
        if (statusRefreshTimer == null) {
            statusRefreshTimer = new Timer(STATUS_REFRESH_DEBOUNCE_MS, event -> updateStatusBar());
            statusRefreshTimer.setRepeats(false);
        }
        statusRefreshTimer.restart();
    }

    private void updatePositionCue() {
        if (editor.positionCue == null || editor.getActivePane() == null) return;
        FileBuffer buffer = editor.getCurrentBuffer();
        boolean show = buffer != null;
        editor.positionCue.setVisible(show);
        if (!show) return;
        JScrollBar bar = editor.getActivePane().getScrollPane().getVerticalScrollBar();
        int scrollable = Math.max(0, bar.getMaximum() - bar.getVisibleAmount() - bar.getMinimum());
        int percent = scrollable == 0 ? 100 : (int) Math.round(100.0 *
            (bar.getValue() - bar.getMinimum()) / scrollable);
        String label = Math.max(0, Math.min(100, percent)) + "%";
        if (!label.equals(editor.positionCue.getText())) editor.positionCue.setText(label);
    }

    private String languageDisplayName(FileBuffer buffer) {
        if (buffer == null) return "text";
        return buffer.getFileType().getDisplayName();
    }

    private void setCommandBarDisplay(String text, boolean visible) {
        if (editor.commandBar == null) {
            return;
        }
        String value = text == null ? "" : text;
        if (!value.equals(editor.commandBar.getText())) {
            updatingCommandBar = true;
            try {
                editor.commandBar.setText(value);
            } finally {
                updatingCommandBar = false;
            }
        }
        if (editor.commandBar.isVisible() != visible) {
            editor.commandBar.setVisible(visible);
            editor.footerPanel.revalidate();
        }
    }


    String inlinePeekMessage(FileBuffer buffer) {
        String quickfixPeek = quickfixInlinePeek();
        if (quickfixPeek != null) {
            return quickfixPeek;
        }
        String diagnosticPeek = diagnosticInlinePeek(buffer);
        if (diagnosticPeek != null) {
            return diagnosticPeek;
        }
        return null;
    }


    String quickfixInlinePeek() {
        if (!editor.isQuickfixBufferActive()) {
            return null;
        }
        int line = editor.getCurrentCaretLine() + 1;
        QuickfixService.Entry entry = editor.quickfixService.atLine(line);
        if (entry == null) {
            return "quickfix: no entry on current line";
        }
        String source = entry.getSource() == null || entry.getSource().isBlank() ? "qf" : entry.getSource();
        String fileName = entry.getFilePath() == null ? "" : new File(entry.getFilePath()).getName();
        String location = fileName.isEmpty() ? "" : fileName + ":" + entry.getLine() + ":" + entry.getColumn() + " ";
        return ("peek [" + source + "] " + location + safePreviewText(entry.getMessage(), 120)).trim();
    }


    String diagnosticInlinePeek(FileBuffer buffer) {
        if (buffer == null || !buffer.hasFilePath()) {
            return null;
        }
        LspClient client = editor.existingLspClient(buffer);
        if (client == null) {
            return null;
        }
        var report = editor.lspController.currentDiagnosticReport(buffer, client, editor.bufferUri(buffer));
        if (report == null || report.entries().isEmpty()) {
            return null;
        }
        int caretLine = editor.getCurrentCaretLine();
        LspClient.Diagnostic best = null;
        for (LspClient.Diagnostic diagnostic : report.entries()) {
            if (diagnostic == null || diagnostic.getLine() != caretLine) {
                continue;
            }
            if (best == null || diagnostic.getSeverity() < best.getSeverity()) {
                best = diagnostic;
            }
        }
        if (best == null) {
            return null;
        }
        String severity = editor.diagnosticSeverityLabel(best.getSeverity()).toLowerCase(Locale.ROOT);
        return "peek [diag " + severity + "] " + safePreviewText(best.getMessage(), 120);
    }


    String safePreviewText(String text, int maxLength) {
        if (text == null) {
            return "";
        }
        String normalized = text.replace('\n', ' ').trim();
        if (normalized.length() <= maxLength) {
            return normalized;
        }
        return normalized.substring(0, Math.max(0, maxLength - 3)) + "...";
    }


    void appendLspStatus(StringBuilder status, FileBuffer buffer) {
        LspClient client = editor.existingLspClient(buffer);
        if (client == null || !buffer.hasFilePath()) {
            return;
        }
        var report = editor.lspController.currentDiagnosticReport(buffer, client, editor.bufferUri(buffer));
        if (report == null || report.entries().isEmpty()) {
            return;
        }
        int errors = 0;
        int warnings = 0;
        int infos = 0;
        for (LspClient.Diagnostic diagnostic : report.entries()) {
            if (diagnostic == null) {
                continue;
            }
            switch (diagnostic.getSeverity()) {
                case 1:
                    errors++;
                    break;
                case 2:
                    warnings++;
                    break;
                case 3:
                case 4:
                default:
                    infos++;
                    break;
            }
        }
        status.append("diag:");
        if (errors > 0) {
            status.append("E").append(errors);
        }
        if (warnings > 0) {
            if (errors > 0) {
                status.append("/");
            }
            status.append("W").append(warnings);
        }
        if (errors == 0 && warnings == 0) {
            status.append(report.entries().size());
        } else if (infos > 0) {
            status.append("+").append(infos);
        }
        status.append("  ");
    }


    public void showMessage(String message) {
        editor.lastMessage = message == null ? "" : message;
        if (editor.messageResetTimer != null) {
            editor.messageResetTimer.stop();
        }
        editor.messageResetTimer = new javax.swing.Timer(3000, e -> {
            editor.lastMessage = "";
            updateStatusBar();
        });
        editor.messageResetTimer.setRepeats(false);
        editor.messageResetTimer.start();
        updateStatusBar();
    }


    void paintColorPreviews(Graphics g, JTextArea area) {
        FontMetrics fm = g.getFontMetrics(area.getFont());
        Rectangle clip = g.getClipBounds();
        if (clip == null) return;
        int visibleStart = Math.max(0, area.viewToModel2D(new Point(clip.x, clip.y)));
        int visibleEnd = Math.min(area.getDocument().getLength(), area.viewToModel2D(new Point(clip.x + clip.width, clip.y + clip.height)) + 1);
        if (visibleEnd <= visibleStart) return;
        String text;
        try {
            text = area.getText(visibleStart, visibleEnd - visibleStart);
        } catch (BadLocationException ignored) {
            return;
        }
        java.util.regex.Matcher m = editor.HEX_COLOR_PATTERN.matcher(text);
        while (m.find()) {
            try {
                Rectangle2D r = area.modelToView2D(visibleStart + m.end());
                if (r == null) continue;
                if (clip != null && ((int) r.getY() < clip.y - 20 || (int) r.getY() > clip.y + clip.height + 20)) continue;
                String hex = m.group();
                if (hex.length() == 4) { // expand #RGB to #RRGGBB
                    hex = "#" + hex.charAt(1) + hex.charAt(1) + hex.charAt(2) + hex.charAt(2) + hex.charAt(3) + hex.charAt(3);
                }
                Color c = Color.decode(hex);
                int size = fm.getHeight() - 4;
                int x = (int) r.getX() + 2;
                int y = (int) r.getY() + 2;
                g.setColor(c);
                g.fillRect(x, y, size, size);
                g.setColor(new Color(255, 255, 255, 80));
                g.drawRect(x, y, size, size);
            } catch (Exception ignored) {}
        }
    }


    void paintWrapIndicators(Graphics g, JTextArea area) {
        FontMetrics fm = g.getFontMetrics(area.getFont());
        int lineH = fm.getHeight();
        g.setColor(new Color(255, 255, 255, 40));
        Rectangle clip = g.getClipBounds();
        int startY = clip != null ? clip.y : 0;
        int endY = clip != null ? clip.y + clip.height : area.getHeight();
        try {
            int startLine = area.getLineOfOffset(area.viewToModel2D(new Point(0, startY)));
            int endLine = Math.min(area.getLineCount() - 1, area.getLineOfOffset(area.viewToModel2D(new Point(0, endY))));
            for (int line = startLine; line <= endLine; line++) {
                int ls = area.getLineStartOffset(line);
                int le = area.getLineEndOffset(line);
                Rectangle2D rStart = area.modelToView2D(ls);
                Rectangle2D rEnd = area.modelToView2D(Math.max(ls, le - 1));
                if (rStart == null || rEnd == null) continue;
                if ((int) rEnd.getY() > (int) rStart.getY()) {
                    // wrapped line: draw arrow at right edge for each wrapped row
                    int rows = ((int) rEnd.getY() - (int) rStart.getY()) / lineH;
                    int rightX = area.getWidth() - 10;
                    for (int r = 0; r < rows; r++) {
                        int y = (int) rStart.getY() + (r + 1) * lineH - lineH / 2;
                        g.drawString("\u21B5", rightX, y); // ↵
                    }
                }
            }
        } catch (Exception ignored) {}
    }


    void paintVisualBlockOverlay(Graphics g, JTextArea area) {
        if (editor.editorState.mode != EditorMode.VISUAL_BLOCK || area != editor.writingArea) return;
        int[] bounds = editor.getVisualBlockBounds();
        if (bounds == null) return;
        int startLine = bounds[0], endLine = bounds[1], startCol = bounds[2], endCol = bounds[3];
        Graphics2D g2 = (Graphics2D) g;
        Color sel = editor.configManager.getSelectionColor();
        g2.setColor(new Color(sel.getRed(), sel.getGreen(), sel.getBlue(), 100));
        FontMetrics fm = g2.getFontMetrics(area.getFont());
        int charW = fm.charWidth(' ');
        try {
            for (int line = startLine; line <= endLine && line < area.getLineCount(); line++) {
                int ls = area.getLineStartOffset(line);
                Rectangle2D r = area.modelToView2D(ls);
                if (r == null) continue;
                int x1 = (int) r.getX() + startCol * charW;
                int x2 = (int) r.getX() + (endCol + 1) * charW;
                g2.fillRect(x1, (int) r.getY(), x2 - x1, fm.getHeight());
            }
        } catch (BadLocationException ignored) {}
    }


    private record DiagnosticRequest(EditorPane pane, FileBuffer buffer, VersionedTextSnapshot text,
                                     LspClient client, String uri, LspClient.DiagnosticReport report) { }
    record DiagnosticPresentation(List<int[]> ranges, Map<Integer, Integer> markers,
                                  java.util.NavigableMap<Integer, List<int[]>> byLine) { }
    private java.util.NavigableMap<Integer, List<int[]>> diagnosticPaintLines = Collections.emptyNavigableMap();
    private DiagnosticRequest installedDiagnostics;
    private int diagnosticMappingJob = -1;
    private record RevealedProblem(JTextArea area, FileBuffer buffer, VersionedTextSnapshot text, int[] range) { }
    private RevealedProblem revealedProblem;

    void clearRevealedProblem() {
        if (revealedProblem == null) return;
        var area = revealedProblem.area();
        revealedProblem = null;
        area.repaint();
    }

    void revealProblem(ProblemsService.Problem problem, int offset) {
        FileBuffer buffer = editor.getCurrentBuffer();
        JTextArea area = editor.writingArea;
        if (buffer == null || buffer.isLargeFile() || area.getDocument() != buffer.getDocument()) return;
        Rectangle visible = area.getVisibleRect();
        try {
            var position = area.modelToView2D(offset);
            if (position != null && visible.height > 0) {
                int center = (int) position.getCenterY() - visible.height / 2;
                visible.y = Math.max(0, Math.min(center, area.getHeight() - visible.height));
                area.scrollRectToVisible(visible);
            }
        } catch (BadLocationException ignored) { }
        // Language servers already supply decorations that follow the document revision.
        if ("lsp".equals(problem.source())) return;
        var text = buffer.textSnapshot();
        int line = problem.line() - 1;
        if (line >= text.lineCount()) return;
        int lineStart = text.lineStartOffset(line);
        String source = text.line(line);
        int start = offset - lineStart;
        int end;
        if (problem.column() > 1 && start >= 0 && start < source.length() && !Character.isWhitespace(source.codePointAt(start))) {
            start = GraphemeBoundary.floor(source, start);
            end = GraphemeBoundary.next(source, start);
            if (Character.isJavaIdentifierPart(source.codePointAt(start))) {
                while (end < source.length() && Character.isJavaIdentifierPart(source.codePointAt(end))) {
                    end += Character.charCount(source.codePointAt(end));
                }
            }
        } else {
            String unindented = source.stripLeading();
            start = source.length() - unindented.length();
            end = start + unindented.stripTrailing().length();
        }
        if (start >= end) return;
        int severity = switch (problem.severity()) {
            case ERROR -> 1;
            case WARNING -> 2;
            case INFO -> 3;
            case HINT, OTHER -> 4;
        };
        revealedProblem = new RevealedProblem(area, buffer, text, new int[]{lineStart + start, lineStart + end, severity});
        area.repaint();
    }

    void clearDiagnosticPresentation() {
        if (installedDiagnostics == null) return;
        EditorPane pane = installedDiagnostics.pane();
        installedDiagnostics = null;
        editor.diagnosticRanges = List.of();
        diagnosticPaintLines = Collections.emptyNavigableMap();
        pane.getLineNumberPanel().updateDiagnosticMarkers(null);
        pane.getTextArea().repaint();
    }

    void paintDiagnosticOverlay(Graphics g, JTextArea area) {
        long started = System.nanoTime();
        Graphics2D overlay = null;
        try {
            boolean paintReveal = revealedProblem != null && revealedProblem.area() == area;
            if (paintReveal && (area.getDocument() != revealedProblem.buffer().getDocument()
                || revealedProblem.text() != revealedProblem.buffer().textSnapshot())) {
                revealedProblem = null;
                paintReveal = false;
            }
            boolean paintLsp = installedDiagnostics != null && area == installedDiagnostics.pane().getTextArea()
                && area.getDocument() == installedDiagnostics.buffer().getDocument()
                && installedDiagnostics.text() == installedDiagnostics.buffer().textSnapshot() && !editor.diagnosticRanges.isEmpty();
            if (!paintReveal && !paintLsp) return;
            overlay = (Graphics2D) g.create();
            overlay.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            overlay.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
            float thickness = Math.clamp(area.getFont().getSize2D() / 14f, 0.9f, 1.6f);
            overlay.setStroke(new BasicStroke(thickness, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            FontMetrics fm = overlay.getFontMetrics(area.getFont());
            int docLen = area.getDocument().getLength();
            if (paintReveal) paintDiagnosticRange(overlay, area, fm, docLen, revealedProblem.range());
            if (!paintLsp) return;
            Rectangle clip = g.getClipBounds();
            if (clip == null) clip = area.getVisibleRect();
            var lines = area.getDocument().getDefaultRootElement();
            // Include the adjacent line because a lower underline can cross the clip edge.
            int first = Math.max(0, lines.getElementIndex(area.viewToModel2D(new Point(clip.x, clip.y))) - 1);
            int last = lines.getElementIndex(area.viewToModel2D(new Point(clip.x, clip.y + clip.height))) + 1;
            for (var ranges : diagnosticPaintLines.subMap(first, true, Math.max(first, last), true).values()) {
                for (int[] dr : ranges) {
                    paintDiagnosticRange(overlay, area, fm, docLen, dr);
                }
            }
        } finally {
            if (overlay != null) overlay.dispose();
            if (editor.perfService != null) {
                editor.perfService.recordDuration("diagnostic.paint", started, "ranges=" + editor.diagnosticRanges.size());
            }
        }
    }

    private static void paintDiagnosticRange(Graphics2D g2, JTextArea area, FontMetrics metrics, int docLen, int[] dr) {
        int start = dr[0], end = dr[1], severity = dr[2];
        if (start >= docLen || end > docLen || start >= end) return;
        try {
            Rectangle2D r1 = area.modelToView2D(start);
            Rectangle2D r2 = area.modelToView2D(end);
            if (r1 == null || r2 == null) return;
            double left = r1.getX();
            double right = r1.getY() == r2.getY() ? r2.getX() : area.getWidth();
            if (right <= left) return;

            float fontSize = area.getFont().getSize2D();
            double amplitude = Math.clamp(fontSize * 0.055, 0.65, 1.35);
            double y = r1.getY() + metrics.getAscent() + Math.max(1.5, metrics.getDescent() * 0.55);
            int count = Math.max(1, (int) Math.round((right - left) / Math.clamp(fontSize * 0.25, 2.5, 5.0)));
            double step = (right - left) / count;
            // Keep the wave anchored to the diagnostic while limiting work to the paint region.
            var clip = g2.getClipBounds();
            int first = clip == null ? 0 : Math.max(0, (int) Math.floor((clip.getMinX() - 1 - left) / step));
            int last = clip == null ? count : Math.min(count, (int) Math.ceil((clip.getMaxX() + 1 - left) / step));
            if (first >= last) return;
            var wave = new Path2D.Float();
            wave.moveTo(left + first * step, y);
            for (int half = first; half < last; half++) {
                double x = left + half * step;
                double controlY = y + (half % 2 == 0 ? -amplitude : amplitude) * 4.0 / 3.0;
                wave.curveTo(x + step / 3, controlY, x + 2 * step / 3, controlY, x + step, y);
            }
            Color color = UIManager.getColor(switch (severity) {
                case 1 -> "shed.error";
                case 2 -> "shed.warning";
                case 3 -> "shed.info";
                default -> "shed.muted";
            });
            g2.setColor(color == null ? area.getForeground() : color);
            g2.draw(wave);
        } catch (BadLocationException ignored) {}
    }


    void refreshDiagnosticRanges() {
        if (editor.closingDown) return;
        EditorPane pane = getActivePane();
        FileBuffer buffer = editor.getCurrentBuffer();
        if (pane == null || buffer == null || !buffer.hasFilePath()) {
            clearDiagnosticPresentation();
            return;
        }
        LspClient client = editor.existingLspClient(buffer);
        String uri = editor.bufferUri(buffer);
        var report = editor.lspController.currentDiagnosticReport(buffer, client, uri);
        if (report == null || report.entries().isEmpty()) {
            clearDiagnosticPresentation();
            if (report != null && editor.perfService != null) {
                editor.perfService.recordDuration("diagnostic.receive-to-install", report.receivedNanos(), "empty");
            }
            return;
        }
        var request = new DiagnosticRequest(pane, buffer, buffer.textSnapshot(), client, uri, report);
        if (request.equals(installedDiagnostics) || diagnosticMappingJob >= 0) return;
        diagnosticMappingJob = editor.asyncJobService.submit("Map language diagnostics", token -> {
            long started = System.nanoTime();
            var mapped = mapDiagnostics(request.text(), request.report().entries());
            editor.perfService.recordDuration("diagnostic.map", started, "ranges=" + mapped.ranges().size());
            return mapped;
        }, (job, mapped, error) -> {
            diagnosticMappingJob = -1;
            if (editor.closingDown) return;
            FileBuffer active = editor.getCurrentBuffer();
            if (getActivePane() != request.pane() || active != request.buffer() || active.textSnapshot() != request.text()
                || editor.writingArea.getDocument() != active.getDocument()
                || editor.existingLspClient(active) != request.client()
                || editor.lspController.currentDiagnosticReport(active, request.client(), request.uri()) != request.report()) {
                editor.scheduleDiagnosticRefresh();
                return;
            }
            if (job.getStatus() != AsyncJobService.Status.SUCCEEDED || mapped == null) return;
            installedDiagnostics = request;
            editor.diagnosticRanges = mapped.ranges();
            diagnosticPaintLines = mapped.byLine();
            pane.getLineNumberPanel().updateDiagnosticMarkers(mapped.markers());
            editor.writingArea.repaint();
            editor.perfService.recordDuration("diagnostic.receive-to-install", report.receivedNanos(), "ranges=" + mapped.ranges().size());
            editor.requestStatusBarRefresh();
        });
    }

    static DiagnosticPresentation mapDiagnostics(VersionedTextSnapshot text, List<LspClient.Diagnostic> diagnostics) {
        List<int[]> ranges = new ArrayList<>();
        Map<Integer, Integer> markers = new HashMap<>();
        var byLine = new java.util.TreeMap<Integer, List<int[]>>();
        for (LspClient.Diagnostic diagnostic : diagnostics) {
            if (Thread.currentThread().isInterrupted()) return new DiagnosticPresentation(List.of(), Map.of(), Collections.emptyNavigableMap());
            int line = diagnostic.getLine();
            if (line < 0 || line >= text.lineCount()) continue;
            int start = text.offsetAt(line, diagnostic.getCharacter());
            int lineEnd = text.lineEndOffset(line);
            int end = Math.min(start + 1, lineEnd);
            while (end < lineEnd && !Character.isWhitespace(text.charAt(end))) end++;
            if (end > start) {
                var range = new int[]{start, end, diagnostic.getSeverity()};
                ranges.add(range);
                byLine.computeIfAbsent(line, ignored -> new ArrayList<>()).add(range);
            }
            markers.merge(line, diagnostic.getSeverity(), Math::min);
        }
        byLine.replaceAll((line, values) -> List.copyOf(values));
        return new DiagnosticPresentation(List.copyOf(ranges), Map.copyOf(markers), Collections.unmodifiableNavigableMap(byLine));
    }

    void paintSyntaxForegroundOverlay(Graphics g, JTextArea area) {
        if (editor.syntaxUiController == null) return;
        paintForegroundSpans(g, area, editor.syntaxUiController.currentSyntaxSpans(area), "syntax.paint");
    }

    void paintLspSemanticOverlay(Graphics g, JTextArea area) {
        paintForegroundSpans(g, area, editor.lspSemanticSpans, "lsp.semantic.paint");
    }

    private void paintForegroundSpans(Graphics g, JTextArea area, List<SyntaxSpan> spans, String metric) {
        long started = System.nanoTime();
        try {
        if (area == null || area != editor.writingArea || spans.isEmpty()) {
            return;
        }
        int docLength = area.getDocument().getLength();
        if (docLength <= 0) {
            return;
        }
        int visibleStart = 0;
        int visibleEnd = docLength;
        Rectangle clip = g.getClipBounds();
        if (clip != null) {
            int start = area.viewToModel2D(new Point(clip.x, clip.y));
            int end = area.viewToModel2D(new Point(clip.x + clip.width, clip.y + clip.height));
            if (start < 0) {
                start = 0;
            }
            if (end < start) {
                end = start;
            }
            visibleStart = Math.min(start, docLength);
            visibleEnd = Math.min(docLength, end + 1);
        }

        Graphics2D g2 = (Graphics2D) g.create();
        g2.setFont(area.getFont());
        FontMetrics metrics = area.getFontMetrics(area.getFont());
        int ascent = metrics.getAscent();
        int tabPixels = Math.max(1, area.getTabSize() * metrics.charWidth(' '));
        TabExpander tabExpander = (x, tabOffset) -> ((int) x / tabPixels + 1) * tabPixels;

        int first = firstVisibleSpan(spans, visibleStart);
        for (int index = first; index < spans.size(); index++) {
            SyntaxSpan span = spans.get(index);
            if (span.start >= visibleEnd) break;
            if (span.end <= visibleStart || span.start >= visibleEnd) {
                continue;
            }
            int spanStart = Math.max(span.start, visibleStart);
            int spanEnd = Math.min(span.end, visibleEnd);
            if (spanEnd <= spanStart) {
                continue;
            }
            try {
                int startLine = area.getLineOfOffset(spanStart);
                int endLine = area.getLineOfOffset(Math.max(spanStart, spanEnd - 1));
                for (int line = startLine; line <= endLine; line++) {
                    int lineStart = area.getLineStartOffset(line);
                    int lineEnd = area.getLineEndOffset(line);
                    int segmentStart = Math.max(spanStart, lineStart);
                    int segmentEnd = Math.min(spanEnd, lineEnd);
                    while (segmentEnd > segmentStart) {
                        char tail = area.getText(segmentEnd - 1, 1).charAt(0);
                        if (tail == '\n' || tail == '\r') {
                            segmentEnd--;
                        } else {
                            break;
                        }
                    }
                    if (segmentEnd <= segmentStart) {
                        continue;
                    }
                    Rectangle2D rect = area.modelToView2D(segmentStart);
                    if (rect == null) {
                        continue;
                    }
                    String text = area.getText(segmentStart, segmentEnd - segmentStart);
                    Segment segment = new Segment(text.toCharArray(), 0, text.length());
                    int x = (int) Math.round(rect.getX());
                    int y = (int) Math.round(rect.getY()) + ascent;
                    g2.setColor(span.color);
                    Utilities.drawTabbedText(segment, x, y, (Graphics) g2, tabExpander, segmentStart);
                }
            } catch (BadLocationException ignored) {
            }
        }
        g2.dispose();
        } finally {
            if (editor.perfService != null) {
                editor.perfService.recordDuration(metric, started, "spans=" + spans.size());
            }
        }
    }

    private int firstVisibleSpan(List<SyntaxSpan> spans, int visibleStart) {
        int low = 0;
        int high = spans.size();
        while (low < high) {
            int middle = (low + high) >>> 1;
            if (spans.get(middle).end <= visibleStart) low = middle + 1;
            else high = middle;
        }
        return low;
    }

    void paintLspInlayHintOverlay(Graphics graphics, JTextArea area) {
        if (area == null || area != editor.writingArea || editor.lspInlayHintOverlays.isEmpty()) return;
        Graphics2D g2 = (Graphics2D) graphics.create();
        Font hintFont = area.getFont().deriveFont(Math.max(10f, area.getFont().getSize2D() - 2f));
        g2.setFont(hintFont);
        FontMetrics metrics = g2.getFontMetrics(hintFont);
        Color foreground = editor.configManager.getEditorForeground();
        Color background = editor.configManager.getNormalColor();
        Color text = new Color(foreground.getRed(), foreground.getGreen(), foreground.getBlue(), 150);
        Color fill = new Color(background.getRed(), background.getGreen(), background.getBlue(), 205);
        Rectangle clip = g2.getClipBounds();
        int length = area.getDocument().getLength();
        for (LspInlayHintOverlay hint : editor.lspInlayHintOverlays) {
            if (hint.offset() > length || hint.label().isBlank()) continue;
            try {
                Rectangle2D position = area.modelToView2D(hint.offset());
                if (position == null) continue;
                int x = (int) Math.round(position.getX()) + 2;
                int y = (int) Math.round(position.getY()) + metrics.getAscent();
                int width = Math.min(280, metrics.stringWidth(hint.label()) + 6);
                Rectangle bounds = new Rectangle(x, (int) Math.round(position.getY()), width, metrics.getHeight());
                if (clip != null && !clip.intersects(bounds)) continue;
                g2.setColor(fill);
                g2.fillRoundRect(x, bounds.y, width, bounds.height, 4, 4);
                g2.setColor(text);
                g2.drawString(hint.label(), x + 3, y);
            } catch (BadLocationException ignored) {
            }
        }
        g2.dispose();
    }

}
