package shed;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.FlowLayout;
import java.awt.Font;
import java.util.function.Supplier;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;

/**
 * Workbench-styled prompt for agent approvals and agent-facing forms.
 *
 * <p>The user's answer is reported once: the primary action, or Cancel/Escape/closing the window.
 * Disposing the prompt programmatically (expiry, revocation) reports nothing. A primary action can
 * keep the prompt open by returning a problem message, which is shown inline instead of in a second dialog.
 */
final class AgentPrompt extends JDialog {
    private final Texteditor editor;
    private final JPanel content = new JPanel(new BorderLayout(0, WorkbenchStyle.px(10)));
    private final JTextArea detail = paragraph();
    private final JLabel problem = new JLabel();
    private final JButton cancel, primary;
    private Supplier<String> onPrimary = () -> null;
    private Runnable onCancel = () -> { };
    private Component initialFocus;
    private boolean decided;

    AgentPrompt(Texteditor editor, String name, String title, String heading, String primaryLabel, boolean modal) {
        super(editor, title, modal ? ModalityType.APPLICATION_MODAL : ModalityType.MODELESS);
        this.editor = editor;
        setName(name);
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        addWindowListener(new java.awt.event.WindowAdapter() {
            @Override public void windowClosing(java.awt.event.WindowEvent event) { cancelled(); }
        });
        KeyboardFocusSupport.installEscape(getRootPane(), this::cancelled);
        int gap = WorkbenchStyle.px(12);
        var surface = PopupMotion.panel(editor.getRootPane(), new BorderLayout(0, gap));
        surface.setBorder(BorderFactory.createEmptyBorder(gap + WorkbenchStyle.px(2), gap + WorkbenchStyle.px(4), gap, gap + WorkbenchStyle.px(4)));
        setContentPane(surface);

        var title2 = new JLabel(heading);
        title2.putClientProperty("html.disable", true);
        title2.setFont(title2.getFont().deriveFont(Font.BOLD, title2.getFont().getSize2D() + 3f));
        var header = new JPanel(new BorderLayout(0, WorkbenchStyle.px(4)));
        header.add(title2, BorderLayout.NORTH);
        detail.setVisible(false);
        header.add(detail, BorderLayout.CENTER);
        surface.add(header, BorderLayout.NORTH);
        surface.add(content, BorderLayout.CENTER);

        cancel = FlatWorkbenchControls.button("Cancel");
        cancel.setName(name + ".cancel");
        cancel.addActionListener(event -> cancelled());
        primary = FlatWorkbenchControls.button(primaryLabel);
        primary.setName(name + ".primary");
        primary.addActionListener(event -> accepted());
        problem.putClientProperty("html.disable", true);
        problem.setVisible(false);
        var buttons = new JPanel(new FlowLayout(FlowLayout.TRAILING, WorkbenchStyle.px(5), 0));
        buttons.add(cancel);
        buttons.add(primary);
        var footer = new JPanel(new BorderLayout(WorkbenchStyle.px(10), 0));
        footer.add(problem, BorderLayout.CENTER);
        footer.add(buttons, BorderLayout.EAST);
        surface.add(footer, BorderLayout.SOUTH);
        getRootPane().setDefaultButton(cancel);
        initialFocus = cancel;
    }

    /** Muted secondary line under the heading, such as the project and time limit. */
    AgentPrompt detail(String text) {
        detail.setText(text);
        detail.setVisible(text != null && !text.isBlank());
        return this;
    }

    AgentPrompt body(JComponent body) {
        content.add(body, BorderLayout.CENTER);
        return this;
    }

    /** Muted explanatory text below the body. */
    AgentPrompt note(String text) {
        var note = paragraph();
        note.setText(text);
        content.add(note, BorderLayout.SOUTH);
        return this;
    }

    /** Marks the primary action as consequential (error intent), as file discards do. */
    AgentPrompt consequential() {
        WorkbenchStyle.intent(primary, "error");
        return this;
    }

    AgentPrompt cancelLabel(String text) { cancel.setText(text); return this; }
    AgentPrompt onPrimary(Supplier<String> action) { onPrimary = action; return this; }
    AgentPrompt onCancel(Runnable action) { onCancel = action; return this; }
    AgentPrompt focus(Component component) { initialFocus = component; return this; }

    /** Shows the prompt at a workbench size; returns after it closes when the prompt is modal. */
    void open(Component near, int width, int height) {
        editor.editorUiController.prepareDialog(this, width, height);
        var muted = UIManager.getColor("shed.muted");
        if (muted != null) detail.setForeground(muted);
        for (var component : content.getComponents()) if (component instanceof JTextArea text && !text.isEditable() && muted != null) text.setForeground(muted);
        pack();
        setLocationRelativeTo(near == null || !near.isShowing() ? editor : near);
        var target = initialFocus;
        SwingUtilities.invokeLater(() -> { if (isDisplayable() && target != null) target.requestFocusInWindow(); });
        setVisible(true);
    }

    void problem(String text) {
        problem.setText(text == null ? "" : text);
        problem.setToolTipText(text);
        WorkbenchStyle.intent(problem, "error");
        problem.setVisible(text != null && !text.isBlank());
        revalidate();
    }

    private void accepted() {
        if (decided) return;
        String failure;
        try { failure = onPrimary.get(); }
        catch (RuntimeException error) { failure = error.getMessage() == null ? "Could not continue" : error.getMessage(); }
        if (failure != null) { problem(failure); return; }
        decided = true;
        dispose();
    }

    private void cancelled() {
        if (decided) return;
        decided = true;
        dispose();
        onCancel.run();
    }

    private static JTextArea paragraph() {
        var text = new JTextArea();
        text.setEditable(false);
        text.setFocusable(false);
        text.setLineWrap(true);
        text.setWrapStyleWord(true);
        text.setOpaque(false);
        text.setBorder(BorderFactory.createEmptyBorder());
        // Prose, not code: start from the label font so theme font refreshes keep it proportional.
        var font = UIManager.getFont("Label.font");
        if (font != null) text.setFont(font);
        return text;
    }
}
