package shed;

import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.WindowConstants;

final class ExternalFilePreviewDialog extends JDialog {
    enum Decision { CANCEL, KEEP, RELOAD, SAVE_COPY }

    private final Texteditor editor;
    private final Path path;
    private final FileVersionPreview preview;
    private final FileVersionPreview.PreviewText draft;
    private final JLabel status = new JLabel(" ");
    private final JPanel actions = new JPanel(new FlowLayout(FlowLayout.TRAILING, WorkbenchStyle.px(5), 0));
    private Decision decision = Decision.CANCEL;
    private int diskJob = -1;

    static void showFor(Texteditor editor, Path path, String draft, String description, boolean diskAvailable) {
        var dialog = new ExternalFilePreviewDialog(editor, path, draft, description, diskAvailable, false);
        dialog.getRootPane().setDefaultButton(dialog.addAction("Close", Decision.CANCEL));
        dialog.prepare();
        if (diskAvailable) dialog.loadDisk();
        dialog.setVisible(true);
    }

    static Decision resolve(Texteditor editor, Path path, String draft, String description, boolean diskAvailable, boolean canKeep) {
        var dialog = new ExternalFilePreviewDialog(editor, path, draft, description, diskAvailable, true);
        dialog.getRootPane().setDefaultButton(dialog.addAction("Cancel", Decision.CANCEL));
        dialog.addAction("Save a Copy…", Decision.SAVE_COPY);
        if (diskAvailable) dialog.addAction("Reload from Disk", Decision.RELOAD);
        if (canKeep) dialog.addAction("Keep My Edits", Decision.KEEP);
        dialog.prepare();
        if (diskAvailable) dialog.loadDisk();
        dialog.setVisible(true);
        return dialog.decision;
    }

    private ExternalFilePreviewDialog(Texteditor editor, Path path, String draft, String description, boolean diskAvailable, boolean resolving) {
        super(editor, resolving ? "External File Change" : "External File Comparison", resolving);
        this.editor = editor;
        this.path = path;
        this.draft = FileVersionPreview.bound(draft);
        setName("externalFileComparison.dialog");
        setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        KeyboardFocusSupport.installEscape(getRootPane(), this::dispose);

        int inset = WorkbenchStyle.px(10);
        var surface = PopupMotion.panel(editor.getRootPane(), new BorderLayout(inset, inset));
        surface.setBorder(BorderFactory.createEmptyBorder(inset, inset, inset, inset));
        setContentPane(surface);

        var heading = new JLabel(path.getFileName().toString());
        heading.putClientProperty("html.disable", true);
        heading.setFont(heading.getFont().deriveFont(java.awt.Font.BOLD, heading.getFont().getSize2D() + 4f));
        heading.setToolTipText(path.toString());
        var header = new JPanel(new BorderLayout(0, WorkbenchStyle.px(5)));
        header.add(heading, BorderLayout.NORTH);
        var reason = new JLabel(description);
        WorkbenchStyle.intent(reason, "muted");
        header.add(reason, BorderLayout.CENTER);
        if (resolving && diskAvailable) {
            var consequence = new JLabel("Reload discards your edits. Keeping them allows the next save to replace this disk version.");
            WorkbenchStyle.intent(consequence, "muted");
            header.add(consequence, BorderLayout.SOUTH);
        }
        add(header, BorderLayout.NORTH);
        preview = new FileVersionPreview("Your Edits", editor.resolveEditorFont());
        preview.setDraft(draft);
        add(preview, BorderLayout.CENTER);
        preview.showDisk(diskAvailable);
        var footer = new JPanel(new BorderLayout(0, WorkbenchStyle.px(6)));
        footer.add(status, BorderLayout.NORTH);
        footer.add(actions, BorderLayout.SOUTH);
        add(footer, BorderLayout.SOUTH);
    }

    private JButton addAction(String label, Decision choice) {
        var button = FlatWorkbenchControls.button(label);
        if (choice == Decision.RELOAD) WorkbenchStyle.intent(button, "error");
        button.addActionListener(event -> {
            decision = choice;
            dispose();
        });
        actions.add(button);
        return button;
    }

    private void prepare() {
        editor.editorUiController.prepareDialog(this, 1000, 620);
        pack();
        setLocationRelativeTo(editor);
        javax.swing.SwingUtilities.invokeLater(() -> getRootPane().getDefaultButton().requestFocusInWindow());
    }

    private void loadDisk() {
        preview.setDisk("Disk Version", "Loading disk version…");
        diskJob = editor.asyncJobService.submit("Read external file comparison", token -> {
            if (!Files.isRegularFile(path, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
                throw new java.io.IOException("The disk version is unavailable.");
            }
            return FileVersionPreview.SideBySide.compare(FileVersionPreview.readDiskText(path), draft);
        }, (job, comparison, error) -> {
            if (!isDisplayable() || job.getId() != diskJob) return;
            diskJob = -1;
            if (comparison != null) preview.showComparison("Disk Version", comparison);
            else {
                preview.setDisk("Disk Version", "Disk preview unavailable.");
                WorkbenchStyle.message(status, "The disk version could not be read.", "warning");
            }
        });
    }

    @Override public void dispose() {
        if (diskJob >= 0) editor.asyncJobService.cancel(diskJob);
        super.dispose();
    }
}
