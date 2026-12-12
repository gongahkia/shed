package shed;

import java.awt.Window;
import java.util.function.Consumer;
import javax.swing.JDialog;
import javax.swing.JRootPane;

/**
 * Confirmations only the person can answer. Agents may drive Shed up to a step that raises what they can do (a
 * protected setting, an allowed command, a push, another folder, an install, quitting); that step then asks the
 * person here. Agents never see or operate these windows: AgentWorkbenchUi skips any window marked person-only and,
 * while a modal one is open, offers agents nothing to act on.
 */
final class PersonConfirmation {
    static final String PERSON_ONLY = "shed.person.only";

    private PersonConfirmation() { }

    /** Marks a window so agents can neither see nor operate it. */
    static <T extends Window> T personOnly(T window) {
        JRootPane root = window instanceof JDialog dialog ? dialog.getRootPane() : window instanceof javax.swing.JFrame frame ? frame.getRootPane() : null;
        if (root != null) root.putClientProperty(PERSON_ONLY, Boolean.TRUE);
        return window;
    }

    static boolean isPersonOnly(Window window) {
        JRootPane root = window instanceof JDialog dialog ? dialog.getRootPane() : null;
        return root != null && Boolean.TRUE.equals(root.getClientProperty(PERSON_ONLY));
    }

    /**
     * Asks the person, without blocking, whether the agent may go ahead. answer gets true only for the primary button;
     * Cancel, Escape and closing the window give false. Cancel has focus, so pressing Enter declines.
     */
    static AgentPrompt ask(Texteditor editor, String agent, String heading, String detail, String note, String primary, boolean consequential, Consumer<Boolean> answer) {
        boolean[] answered = {false};
        var prompt = new AgentPrompt(editor, "agent.approval.request", (agent == null || agent.isBlank() ? "Agent" : agent) + " is asking", heading, primary, false)
            .detail(detail)
            .cancelLabel("Don't Allow")
            .onPrimary(() -> { if (!answered[0]) { answered[0] = true; answer.accept(true); } return null; })
            .onCancel(() -> { if (!answered[0]) { answered[0] = true; answer.accept(false); } });
        if (note != null && !note.isBlank()) prompt.note(note);
        if (consequential) prompt.consequential();
        personOnly(prompt);
        prompt.setAlwaysOnTop(false);
        prompt.open(editor, 480, 220);
        ShedAttention.bringForward(prompt, true);
        return prompt;
    }

    /** Closes the questions agents left open (each counts as Don't Allow); for when the agent's session ends. */
    static void closeAgentQuestions(java.awt.Window owner) {
        for (java.awt.Window window : java.awt.Window.getWindows()) {
            if (!window.isShowing() || !"agent.approval.request".equals(window.getName())) continue;
            for (java.awt.Window current = window.getOwner(); current != null; current = current.getOwner())
                if (current == owner) { window.dispatchEvent(new java.awt.event.WindowEvent(window, java.awt.event.WindowEvent.WINDOW_CLOSING)); break; }
        }
    }

    /** A yes/no question from a panel, answered by the person only (replaces JOptionPane.showConfirmDialog there). */
    static boolean confirm(java.awt.Component parent, String message, String title) {
        var pane = new javax.swing.JOptionPane(message, javax.swing.JOptionPane.WARNING_MESSAGE, javax.swing.JOptionPane.YES_NO_OPTION);
        var dialog = personOnly(pane.createDialog(parent, title));
        ShedAttention.bringForward(javax.swing.SwingUtilities.getWindowAncestor(parent), true);
        dialog.setVisible(true);
        dialog.dispose();
        return Integer.valueOf(javax.swing.JOptionPane.YES_OPTION).equals(pane.getValue());
    }
}
