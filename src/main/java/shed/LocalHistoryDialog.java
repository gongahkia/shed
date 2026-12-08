package shed;

import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Insets;
import java.awt.Toolkit;
import java.awt.datatransfer.StringSelection;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import javax.swing.BorderFactory;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTextArea;
import javax.swing.ListCellRenderer;
import javax.swing.ListSelectionModel;
import javax.swing.SwingUtilities;
import javax.swing.text.BadLocationException;

/** Saved versions are observations; restoration is a checked, undoable buffer edit. */
final class LocalHistoryDialog extends JDialog {
    private final Texteditor editor;
    private final FileBuffer source;
    private final Path path;
    private final DefaultListModel<LocalHistoryStore.Version> versions = new DefaultListModel<>();
    private final JList<LocalHistoryStore.Version> list = new JList<>(versions) {
        @Override public void setFixedCellHeight(int height) {
            // Keep both timestamp lines visible at the configured font size.
            super.setFixedCellHeight(-1);
        }
    };
    private final JTextArea preview = new JTextArea();
    private final ChangeDiffView diff = new ChangeDiffView();
    private final CardLayout previewLayout = new CardLayout();
    private final JPanel previewCards = new JPanel(previewLayout);
    private final JScrollPane diffScroll = new JScrollPane(diff);
    private final JLabel previewTitle = new JLabel("Preview");
    private final JLabel state = new JLabel("Loading saved versions…");
    private final JButton more = FlatWorkbenchControls.button("More…");
    private final JButton compare = FlatWorkbenchControls.button("Compare with Buffer");
    private final JButton restore = FlatWorkbenchControls.button("Restore to Buffer");
    private final DateTimeFormatter date = DateTimeFormatter.ofPattern("MMM d, uuuu").withZone(ZoneId.systemDefault());
    private final DateTimeFormatter time = DateTimeFormatter.ofPattern("HH:mm:ss").withZone(ZoneId.systemDefault());
    private final DateTimeFormatter preciseTime = DateTimeFormatter.ofPattern("HH:mm:ss.SSS").withZone(ZoneId.systemDefault());
    private final DateTimeFormatter fullTimestamp = DateTimeFormatter.ofPattern("MMM d, uuuu HH:mm:ss.SSS").withZone(ZoneId.systemDefault());
    private long generation;
    private String selected;
    private int job = -1;

    static void showFor(Texteditor editor) {
        var buffer = editor.getCurrentBuffer();
        if (buffer == null || !buffer.hasFilePath() || buffer.isLargeFile()) {
            editor.showMessage("Local history requires a regular file up to 512 Ki UTF-16 units.");
            return;
        }
        new LocalHistoryDialog(editor, buffer).setVisible(true);
    }

    private LocalHistoryDialog(Texteditor editor, FileBuffer source) {
        super(editor, "Local History · " + source.getDisplayName(), false);
        this.editor = editor;
        this.source = source;
        path = source.getFile().toPath();
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        KeyboardFocusSupport.installEscape(getRootPane(), this::dispose);
        setContentPane(PopupMotion.panel(editor.getRootPane(), new BorderLayout()));
        var split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, versionsPane(), previewPane());
        split.setResizeWeight(0.23);
        add(split, BorderLayout.CENTER);
        add(footer(), BorderLayout.SOUTH);
        editor.editorUiController.prepareDialog(this, 960, 620);
        pack();
        split.setDividerLocation(Math.min(px(216), Math.max(px(138), getContentPane().getWidth() / 4)));
        setLocationRelativeTo(editor);
        load();
    }

    private JPanel versionsPane() {
        list.setName("history.versions");
        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        list.setToolTipText("");
        list.setCellRenderer(new VersionRenderer());
        AccessibilitySupport.describe(list, "Saved versions", "Choose a version to preview its text.");
        list.addListSelectionListener(event -> {
            if (!event.getValueIsAdjusting()) read();
        });
        WorkbenchStyle.emptyText(list, "Loading saved versions…");
        var scroll = new JScrollPane(list, JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED, JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        var pane = new JPanel(new BorderLayout(0, px(8)));
        pane.setBorder(BorderFactory.createEmptyBorder(px(12), px(12), px(8), px(8)));
        pane.setMinimumSize(new Dimension(px(138), 0));
        pane.add(new JLabel("Saved versions"), BorderLayout.NORTH);
        pane.add(scroll, BorderLayout.CENTER);
        return pane;
    }

    private final class VersionRenderer extends JPanel implements ListCellRenderer<LocalHistoryStore.Version> {
        private final JLabel clock = new JLabel();
        private final JLabel day = new JLabel();

        VersionRenderer() {
            super(new BorderLayout());
            add(clock, BorderLayout.NORTH);
            add(day, BorderLayout.SOUTH);
        }

        @Override public Component getListCellRendererComponent(JList<? extends LocalHistoryStore.Version> owner,
                LocalHistoryStore.Version version, int index, boolean selected, boolean focused) {
            var instant = Instant.ofEpochMilli(version.millis());
            long second = instant.getEpochSecond();
            boolean sameSecond = sharesSecond(index - 1, second) || sharesSecond(index + 1, second);
            clock.setText((sameSecond ? preciseTime : time).format(instant));
            day.setText(date.format(instant));
            clock.setFont(owner.getFont());
            day.setFont(owner.getFont().deriveFont(owner.getFont().getSize2D() * 0.85f));
            setBackground(selected ? owner.getSelectionBackground() : owner.getBackground());
            clock.setForeground(selected ? owner.getSelectionForeground() : owner.getForeground());
            day.setForeground(selected ? owner.getSelectionForeground() : editor.configManager.getMutedForegroundColor());
            setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 2, 0, 0,
                    focused ? editor.configManager.getFocusColor() : getBackground()),
                BorderFactory.createEmptyBorder(px(5), px(8), px(5), px(8))));
            String stamp = fullTimestamp.format(instant);
            setToolTipText(stamp);
            getAccessibleContext().setAccessibleName(stamp);
            return this;
        }

        private boolean sharesSecond(int neighbor, long second) {
            return neighbor >= 0 && neighbor < versions.size()
                && Instant.ofEpochMilli(versions.get(neighbor).millis()).getEpochSecond() == second;
        }
    }

    private JPanel previewPane() {
        preview.setName("history.preview");
        preview.setEditable(false);
        preview.setFont(editor.resolveEditorFont());
        preview.setMargin(new Insets(px(10), px(12), px(10), px(12)));
        AccessibilitySupport.describe(preview, "Saved text preview", "Read-only text of the selected version.");
        var scroll = new JScrollPane(preview);
        diff.setName("history.diff");
        diff.setMargin(preview.getMargin());
        AccessibilitySupport.describe(diff, "History comparison", "Added and removed text between the saved version and the current buffer.");
        scroll.setBorder(BorderFactory.createEmptyBorder());
        diffScroll.setBorder(BorderFactory.createEmptyBorder());
        previewCards.setBorder(BorderFactory.createMatteBorder(1, 0, 0, 0, editor.configManager.getSubtleBorderColor()));
        previewCards.add(scroll, "saved");
        previewCards.add(diffScroll, "diff");
        previewTitle.setBorder(BorderFactory.createEmptyBorder(px(12), px(12), px(8), px(12)));
        var pane = new JPanel(new BorderLayout());
        pane.setMinimumSize(new Dimension(0, 0));
        pane.add(previewTitle, BorderLayout.NORTH);
        pane.add(previewCards, BorderLayout.CENTER);
        return pane;
    }

    private JPanel footer() {
        state.putClientProperty("shed.muted", true);
        state.putClientProperty("html.disable", true);
        state.addPropertyChangeListener("text", event -> state.setToolTipText(state.getText()));
        var footer = new JPanel(new BorderLayout(0, px(3)));
        footer.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createMatteBorder(1, 0, 0, 0, editor.configManager.getSubtleBorderColor()),
            BorderFactory.createEmptyBorder(px(6), px(12), px(6), px(12))));
        footer.add(state, BorderLayout.NORTH);
        more.setEnabled(false);
        more.addActionListener(event -> {
            var menu = new PopupMotion.Menu(getRootPane());
            if (diffScroll.isVisible()) {
                var copy = new JMenuItem("Copy Diff");
                copy.addActionListener(action -> copyDiff());
                menu.add(copy);
                menu.addSeparator();
            }
            var delete = new JMenuItem("Delete saved versions…");
            delete.addActionListener(action -> clear());
            menu.add(delete);
            editor.editorUiController.applyUiTheme(menu);
            menu.show(more, 0, -menu.getPreferredSize().height);
        });
        compare.addActionListener(event -> {
            if (diffScroll.isVisible()) showSavedVersion();
            else compare();
        });
        restore.addActionListener(event -> restore());
        var close = FlatWorkbenchControls.button("Close");
        close.addActionListener(event -> dispose());
        var actions = new JPanel(new WrappingFlowLayout(new FlowLayout(FlowLayout.TRAILING, px(6), px(2))));
        for (var button : List.of(compare, restore, close)) actions.add(button);
        actions.addComponentListener(new ComponentAdapter() {
            @Override public void componentResized(ComponentEvent event) { actions.revalidate(); }
        });
        var buttons = new JPanel(new BorderLayout(px(8), 0));
        var secondary = new JPanel(new FlowLayout(FlowLayout.LEADING, 0, px(2)));
        secondary.add(more);
        buttons.add(secondary, BorderLayout.WEST);
        buttons.add(actions, BorderLayout.CENTER);
        footer.add(buttons, BorderLayout.CENTER);
        setVersionActions(false);
        return footer;
    }

    private int px(int pixels) {
        return UiZoom.scale(pixels, editor.configManager.getUiZoom());
    }

    private boolean current() {
        var pane = editor.getActivePane();
        // Vim Normal disables direct typing in an otherwise writable source buffer.
        return !editor.closingDown && editor.buffers.contains(source) && editor.getCurrentBuffer() == source
            && source.getFile() != null && source.getFile().toPath().equals(path) && !source.isLargeFile()
            && !editor.agentOwnsEditor() && pane != null && pane.getBuffer() == source
            && pane.getComponent() == pane.getScrollPane() && pane.getTextArea().getDocument() == source.getDocument();
    }

    private void load() {
        long request = ++generation;
        job = editor.asyncJobService.submit("Local history", token -> editor.localHistoryStore().versions(path), (completed, result, error) -> {
            if (!finishRequest(request)) return;
            versions.clear();
            list.setEnabled(error == null);
            if (error != null) {
                WorkbenchStyle.emptyText(list, "History unavailable");
                state.setText(error.getMessage());
                return;
            }
            WorkbenchStyle.emptyText(list, "No saved versions");
            versions.addAll(result);
            more.setEnabled(!result.isEmpty());
            if (result.isEmpty()) {
                showStatus("No saved versions yet. Save this file in Shed to begin.");
            } else {
                list.setSelectedIndex(0);
                list.ensureIndexIsVisible(0);
            }
        });
    }

    private void read() {
        selected = null;
        setVersionActions(false);
        preview.setText("");
        showSavedVersion();
        long request = ++generation;
        if (job >= 0) editor.asyncJobService.cancel(job);
        job = -1;
        var value = list.getSelectedValue();
        if (value == null) {
            if (!versions.isEmpty()) showStatus("Choose a saved version to preview.");
            return;
        }
        state.setText("Loading saved version…");
        job = editor.asyncJobService.submit("Read saved version", token -> editor.localHistoryStore().read(path, value.id()), (completed, text, error) -> {
            if (!finishRequest(request)) return;
            if (error != null) {
                state.setText(error.getMessage());
                return;
            }
            selected = text;
            preview.setText(text);
            preview.setCaretPosition(0);
            showSavedVersion();
            setVersionActions(true);
        });
    }

    private String savedVersionTitle() {
        return "Saved " + fullTimestamp.format(Instant.ofEpochMilli(list.getSelectedValue().millis()));
    }

    private void showSavedVersion() {
        previewLayout.show(previewCards, "saved");
        diff.setText("");
        compare.setText("Compare with Buffer");
        previewTitle.setText(selected == null ? "Preview" : savedVersionTitle());
        if (selected != null) showStatus("Restore edits the buffer. Save to update the file.");
    }

    private void copyDiff() {
        try {
            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(diff.getText()), null);
            state.setText("Diff copied to the clipboard.");
        } catch (IllegalStateException error) {
            state.setText("Clipboard unavailable. Try copying again.");
        }
    }

    private void showStatus(String message) {
        if (source.localHistoryError().isBlank()) state.setText(message);
        else state.setText("Last history capture: " + source.localHistoryError());
    }

    private boolean finishRequest(long request) {
        if (request != generation || !isDisplayable()) return false;
        job = -1;
        return true;
    }

    private void setVersionActions(boolean enabled) {
        compare.setEnabled(enabled);
        restore.setEnabled(enabled);
    }

    private boolean validateContext() {
        if (selected != null && current()) return true;
        state.setText("Return to the source file and reopen Local History.");
        setVersionActions(false);
        return false;
    }

    private void restore() {
        if (!validateContext()) return;
        long expected = source.documentRevision();
        long request = generation;
        String version = selected;
        if (!FileConfirmationDialog.confirm(this, editor, "Restore saved version?", source.getDisplayName(),
            "Restoring replaces the current buffer with this saved version. You can Undo, and the file on disk changes only when you save.",
            "Restore Version")) return;
        if (!validateContext()) return;
        if (source.documentRevision() != expected || generation != request) {
            state.setText("The buffer or selected version changed during confirmation. Review and restore again.");
            return;
        }
        restore(source, expected, version);
        editor.markModified();
        dispose();
        editor.requestActivePaneFocus();
    }

    static void restore(FileBuffer source, long revision, String text) {
        if (!SwingUtilities.isEventDispatchThread() || source.documentRevision() != revision || source.isLargeFile()
            || text.length() > LocalHistoryStore.MAX_UNITS) throw new IllegalStateException("History restore context changed");
        var undo = (BoundedUndoManager) source.getUndoManager();
        undo.beginCompoundEdit();
        try {
            source.getDocument().remove(0, source.getDocument().getLength());
            source.getDocument().insertString(0, text, null);
            undo.endCompoundEdit();
        } catch (BadLocationException | RuntimeException error) {
            undo.cancelCompoundEdit();
            throw new IllegalStateException(error);
        }
    }

    private void compare() {
        if (!validateContext()) return;
        String before = selected;
        String after = source.getContent();
        DiffStyle style = editor.configManager.getDiffStyle();
        long expected = source.documentRevision();
        long request = ++generation;
        setVersionActions(false);
        state.setText("Comparing saved version…");
        job = editor.asyncJobService.submit("Compare saved version", token -> {
            return before.equals(after) ? "Saved version matches the current buffer." : style.format(before, after);
        }, (completed, patch, error) -> {
            if (!finishRequest(request) || !validateContext()) return;
            if (error != null) {
                state.setText(error.getMessage());
                setVersionActions(true);
                return;
            }
            if (source.documentRevision() == expected) {
                diff.showPatch(patch, editor.resolveEditorFont());
                previewLayout.show(previewCards, "diff");
                previewTitle.setText(savedVersionTitle() + " → current buffer");
                compare.setText("Show Saved Version");
                showStatus("Restore edits the buffer. Save to update the file.");
            } else {
                state.setText("The buffer changed during comparison. Click Compare with Buffer again.");
            }
            setVersionActions(true);
        });
    }

    private void clear() {
        if (!FileConfirmationDialog.confirm(this, editor, "Delete local history?", source.getDisplayName(),
            "Deleting removes every retained version of this file. This cannot be undone.", "Delete History")) return;
        if (job >= 0) editor.asyncJobService.cancel(job);
        long request = ++generation;
        setVersionActions(false);
        list.setEnabled(false);
        more.setEnabled(false);
        state.setText("Deleting saved versions…");
        job = editor.asyncJobService.submit("Delete local history", token -> {
            editor.localHistoryStore().clear(path);
            return null;
        }, (completed, ignored, error) -> {
            if (!finishRequest(request)) return;
            if (error != null) {
                state.setText(error.getMessage());
                list.setEnabled(true);
                more.setEnabled(true);
                setVersionActions(selected != null);
            } else {
                load();
            }
        });
    }

    @Override public void dispose() {
        generation++;
        if (job >= 0) editor.asyncJobService.cancel(job);
        super.dispose();
    }
}
