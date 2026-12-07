package shed;

import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import javax.swing.BorderFactory;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

final class RenameSymbolDialog extends JDialog {
    private String acceptedName;

    static String requestName(Texteditor editor, String filename, String currentName) {
        var dialog = new RenameSymbolDialog(editor, filename, currentName);
        dialog.setVisible(true);
        return dialog.acceptedName;
    }

    private RenameSymbolDialog(Texteditor editor, String filename, String currentName) {
        super(editor, "Rename Symbol", true);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        KeyboardFocusSupport.installEscape(getRootPane(), this::dispose);
        int gap = WorkbenchStyle.px(12);
        var surface = PopupMotion.panel(editor.getRootPane(), new BorderLayout(0, gap));
        surface.setBorder(BorderFactory.createEmptyBorder(gap, gap, gap, gap));
        setContentPane(surface);

        var header = new JPanel(new BorderLayout(0, WorkbenchStyle.px(5)));
        var heading = new JLabel("Rename Symbol");
        heading.setFont(heading.getFont().deriveFont(Font.BOLD, heading.getFont().getSize2D() + 4f));
        header.add(heading, BorderLayout.NORTH);
        var file = new JLabel(filename);
        file.putClientProperty("html.disable", true);
        WorkbenchStyle.intent(file, "muted");
        header.add(file, BorderLayout.SOUTH);
        surface.add(header, BorderLayout.NORTH);

        var newName = FlatWorkbenchControls.textField("New symbol name");
        newName.setText(currentName);
        var label = new JLabel("New name");
        label.setLabelFor(newName);
        var input = new JPanel(new BorderLayout(gap, 0));
        input.add(label, BorderLayout.WEST);
        input.add(newName, BorderLayout.CENTER);
        surface.add(input, BorderLayout.CENTER);

        var preview = FlatWorkbenchControls.button("Review Changes");
        var cancel = FlatWorkbenchControls.button("Cancel");
        Runnable update = () -> {
            String candidate = newName.getText().strip();
            preview.setEnabled(!candidate.equals(currentName) && isValidNameInput(candidate));
        };
        newName.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent event) { update.run(); }
            @Override public void removeUpdate(DocumentEvent event) { update.run(); }
            @Override public void changedUpdate(DocumentEvent event) { update.run(); }
        });
        preview.addActionListener(event -> {
            acceptedName = newName.getText().strip();
            dispose();
        });
        cancel.addActionListener(event -> dispose());
        var actions = new JPanel(new FlowLayout(FlowLayout.TRAILING, WorkbenchStyle.px(5), 0));
        actions.add(cancel);
        actions.add(preview);
        surface.add(actions, BorderLayout.SOUTH);
        getRootPane().setDefaultButton(preview);
        addWindowListener(new WindowAdapter() {
            @Override public void windowOpened(WindowEvent event) {
                newName.requestFocusInWindow();
                newName.selectAll();
            }
        });
        update.run();
        editor.editorUiController.prepareDialog(this, 480, 176);
        pack();
        setLocationRelativeTo(editor);
    }

    static boolean isValidNameInput(String value) {
        return !value.isBlank() && value.chars().noneMatch(Character::isISOControl);
    }
}
