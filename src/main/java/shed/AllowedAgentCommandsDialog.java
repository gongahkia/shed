package shed;

import java.awt.BorderLayout;
import java.io.IOException;
import java.nio.file.Path;
import javax.swing.*;

/**
 * The person's list of commands agents may run in this project without asking. Agents never operate this window
 * (it is person-only); they can ask to add a command, which the person confirms, or remove one (AgentAdminActions).
 */
final class AllowedAgentCommandsDialog {
    private AllowedAgentCommandsDialog() { }
    /** The open window, if any, so changes made for an agent show up in it. */
    private static java.lang.ref.WeakReference<AgentPrompt> open = new java.lang.ref.WeakReference<>(null);
    private static Runnable reload = () -> { };

    static AgentPrompt current() { var prompt = open.get(); return prompt != null && prompt.isShowing() ? prompt : null; }
    static void reloadOpen() { if (current() != null) reload.run(); }

    static String show(Texteditor editor) {
        var showing = current();
        if (showing != null) { showing.toFront(); return "Allowed agent commands opened"; }
        Path root = editor.workspaceController.activeRoot();
        if (root == null) return "Select a workspace folder first";
        var list = editor.terminalController.agentCommandAllowList();
        var model = new DefaultListModel<AgentCommandAllowList.Entry>();
        list.entries(root).forEach(model::addElement);
        var view = new JList<>(model);
        view.setName("agent.commands.list");
        view.putClientProperty("shed.agent.disabled", true);
        view.setCellRenderer((items, entry, index, selected, focused) -> {
            var label = new JLabel(entry.display());
            label.putClientProperty("html.disable", true);
            label.setFont(editor.resolveEditorFont());
            label.setOpaque(true);
            label.setBorder(BorderFactory.createEmptyBorder(WorkbenchStyle.px(3), WorkbenchStyle.px(6), WorkbenchStyle.px(3), WorkbenchStyle.px(6)));
            label.setBackground(selected ? items.getSelectionBackground() : items.getBackground());
            label.setForeground(selected ? items.getSelectionForeground() : items.getForeground());
            return label;
        });
        var remove = FlatWorkbenchControls.button("Remove");
        remove.setName("agent.commands.remove");
        remove.setEnabled(false);
        view.addListSelectionListener(event -> remove.setEnabled(view.getSelectedIndex() >= 0));
        var body = new JPanel(new BorderLayout(0, WorkbenchStyle.px(8)));
        body.setOpaque(false);
        body.putClientProperty("shed.agent.disabled", true);
        var scroll = new JScrollPane(view);
        scroll.setBorder(new WorkbenchStyle.FieldBorder());
        body.add(scroll, BorderLayout.CENTER);
        var row = new JPanel(new java.awt.FlowLayout(java.awt.FlowLayout.LEADING, 0, 0));
        row.setOpaque(false);
        row.add(remove);
        body.add(row, BorderLayout.SOUTH);
        var prompt = new AgentPrompt(editor, "agent.commands", "Allowed Agent Commands", "Commands agents may run without asking", "Done", false)
            .detail((root.getFileName() == null ? root.toString() : root.getFileName().toString()) + " · " + model.size() + (model.size() == 1 ? " command" : " commands"))
            .body(body)
            .note(model.isEmpty() ? "None yet. When an agent asks to run a command, tick \"Always allow\" to add it here." : "Each runs only with exactly these arguments in that folder, typed visibly into a Shed terminal.");
        prompt.getRootPane().putClientProperty("shed.agent.disabled", true);
        PersonConfirmation.personOnly(prompt);
        open = new java.lang.ref.WeakReference<>(prompt);
        reload = () -> {
            var selected = view.getSelectedValue();
            model.clear();
            list.entries(root).forEach(model::addElement);
            if (selected != null) view.setSelectedValue(selected, true);
            prompt.detail((root.getFileName() == null ? root.toString() : root.getFileName().toString()) + " · " + model.size() + (model.size() == 1 ? " command" : " commands"));
        };
        remove.addActionListener(event -> {
            var entry = view.getSelectedValue();
            if (entry == null) return;
            try { list.remove(root, entry); model.removeElement(entry); }
            catch (IOException failure) { prompt.problem(failure.getMessage() == null ? "Could not save the list" : failure.getMessage()); }
        });
        prompt.open(editor, 560, 380);
        return "Allowed agent commands opened";
    }
}
