package shed;

import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.swing.BorderFactory;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.WindowConstants;

final class ExternalFilePreviewDialog extends JDialog {
    private final Texteditor editor;
    private final Path path;
    private final FileVersionPreview preview;
    private final JLabel status = new JLabel(" ");
    private int diskJob = -1;

    static void showFor(Texteditor editor, Path path, String draft, String description, boolean diskAvailable) {
        var dialog = new ExternalFilePreviewDialog(editor, path, draft, description, diskAvailable);
        dialog.setVisible(true);
        if (diskAvailable) dialog.loadDisk();
    }

    private ExternalFilePreviewDialog(Texteditor editor, Path path, String draft, String description, boolean diskAvailable) {
        super(editor, "External File Comparison", false);
        this.editor = editor;
        this.path = path;
        setName("externalFileComparison.dialog");
        setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        KeyboardFocusSupport.installEscape(getRootPane(), this::dispose);

        int inset = WorkbenchStyle.px(10);
        var surface = PopupMotion.panel(editor.getRootPane(), new BorderLayout(inset, inset));
        surface.setBorder(BorderFactory.createEmptyBorder(inset, inset, inset, inset));
        setContentPane(surface);

        var heading = new JLabel(path.toString());
        heading.putClientProperty("html.disable", true);
        heading.setToolTipText(heading.getText());
        add(heading, BorderLayout.NORTH);
        preview = new FileVersionPreview("Your Draft", editor.resolveEditorFont());
        preview.setDraft(draft);
        add(preview, BorderLayout.CENTER);
        preview.showDisk(diskAvailable);
        WorkbenchStyle.message(status, description, null);

        var close = FlatWorkbenchControls.button("Close");
        close.addActionListener(event -> dispose());
        var actions = new JPanel(new FlowLayout(FlowLayout.TRAILING, 0, 0));
        actions.add(close);
        var footer = new JPanel(new BorderLayout(inset, 0));
        footer.add(status, BorderLayout.CENTER);
        footer.add(actions, BorderLayout.EAST);
        add(footer, BorderLayout.SOUTH);
        editor.editorUiController.prepareDialog(this, 1000, 620);
        pack();
        setLocationRelativeTo(editor);
    }

    private void loadDisk() {
        preview.setDisk("Disk Version", "Loading disk version…");
        diskJob = editor.asyncJobService.submit("Read external file comparison", token -> {
            if (!Files.isRegularFile(path)) throw new java.io.IOException("The disk version is unavailable.");
            return FileVersionPreview.readDisk(path);
        }, (job, text, error) -> {
            if (!isDisplayable() || job.getId() != diskJob) return;
            diskJob = -1;
            if (text != null) preview.setDisk("Disk Version", text);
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
