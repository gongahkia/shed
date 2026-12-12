package shed;

import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.Font;
import java.io.File;
import javax.swing.BorderFactory;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextArea;

final class FileConfirmationDialog extends JDialog {
    private boolean confirmed;

    static boolean overwrite(Texteditor editor, File target) {
        return confirm(editor, "Replace existing file?", target.getAbsolutePath(),
            "Saving will replace the contents of this file.", "Replace File");
    }

    static boolean confirm(Texteditor editor, String title, String filename, String message, String action) {
        return confirm(editor, editor, title, filename, message, action);
    }

    /** Confirms over {@code parent}, such as a modal workbench dialog, while using the editor's theme and zoom. */
    static boolean confirm(java.awt.Window parent, Texteditor editor, String title, String filename, String message, String action) {
        var dialog = new FileConfirmationDialog(parent, editor, title, filename, message, action);
        dialog.setVisible(true);
        return dialog.confirmed;
    }

    /** As confirm, in a window agents can neither see nor operate (PersonConfirmation). */
    static boolean confirmByPerson(java.awt.Window parent, Texteditor editor, String title, String filename, String message, String action) {
        var dialog = PersonConfirmation.personOnly(new FileConfirmationDialog(parent, editor, title, filename, message, action));
        dialog.setVisible(true);
        return dialog.confirmed;
    }

    private FileConfirmationDialog(java.awt.Window parent, Texteditor editor, String title, String filename, String message, String action) {
        super(parent, title, java.awt.Dialog.ModalityType.APPLICATION_MODAL);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        KeyboardFocusSupport.installEscape(getRootPane(), this::dispose);
        int gap = WorkbenchStyle.px(12);
        var surface = PopupMotion.panel(editor.getRootPane(), new BorderLayout(0, gap));
        surface.setBorder(BorderFactory.createEmptyBorder(gap, gap, gap, gap));
        setContentPane(surface);
        var heading = new JLabel(title);
        heading.setFont(heading.getFont().deriveFont(Font.BOLD, heading.getFont().getSize2D() + 4f));
        surface.add(heading, BorderLayout.NORTH);

        var body = new JPanel(new BorderLayout(0, WorkbenchStyle.px(6)));
        if (!filename.isBlank()) {
            var file = new JLabel(filename);
            file.putClientProperty("html.disable", true);
            file.setToolTipText(filename);
            body.add(file, BorderLayout.NORTH);
        }
        var details = new JTextArea(message);
        details.setEditable(false);
        details.setWrapStyleWord(true);
        details.setLineWrap(true);
        details.setOpaque(false);
        var prose = javax.swing.UIManager.getFont("Label.font");
        if (prose != null) details.setFont(prose);
        if (message.lines().count() > 8) {
            // Long reviews (such as an install's source and checksum) scroll instead of growing the prompt.
            details.setColumns(56);
            details.setRows(12);
            details.setCaretPosition(0);
            var scroll = new javax.swing.JScrollPane(details);
            scroll.setBorder(BorderFactory.createEmptyBorder());
            scroll.setOpaque(false);
            scroll.getViewport().setOpaque(false);
            body.add(scroll, BorderLayout.CENTER);
        } else {
            body.add(details, BorderLayout.CENTER);
        }
        surface.add(body, BorderLayout.CENTER);

        var cancel = FlatWorkbenchControls.button("Cancel");
        cancel.addActionListener(event -> dispose());
        var proceed = FlatWorkbenchControls.button(action);
        WorkbenchStyle.intent(proceed, "error");
        proceed.addActionListener(event -> {
            confirmed = true;
            dispose();
        });
        var footer = new JPanel(new FlowLayout(FlowLayout.TRAILING, WorkbenchStyle.px(5), 0));
        footer.add(cancel);
        footer.add(proceed);
        surface.add(footer, BorderLayout.SOUTH);
        getRootPane().setDefaultButton(cancel);
        editor.editorUiController.prepareDialog(this, 505, 190);
        pack();
        setLocationRelativeTo(parent);
        javax.swing.SwingUtilities.invokeLater(cancel::requestFocusInWindow);
    }
}
