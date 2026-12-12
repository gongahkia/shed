package shed;

import java.awt.Window;
import java.awt.event.WindowEvent;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;
import javax.swing.JDialog;
import javax.swing.Timer;

/**
 * Closes the Shed windows an agent action opened once it finishes, after a short pause so the person sees the
 * outcome. Windows that were already open, and anything the person must answer, are left alone.
 */
final class AgentWindowTidy {
    static final int LINGER_MILLIS = 1500;
    private final Window owner;
    private final Set<Window> before = Collections.newSetFromMap(new IdentityHashMap<>());

    /** Remembers which windows are showing now; call on the event thread before the action opens anything. */
    AgentWindowTidy(Window owner) {
        this.owner = owner;
        for (Window window : Window.getWindows()) if (window.isShowing()) before.add(window);
    }

    /** After the pause, closes dialogs owned by Shed's window that the action opened and are still showing. */
    void tidy() {
        // Only windows open now, when the action finishes: anything opened during the pause belongs to the next action.
        Set<Window> opened = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Window window : Window.getWindows()) if (window.isShowing() && !before.contains(window)) opened.add(window);
        var timer = new Timer(LINGER_MILLIS, event -> {
            for (Window window : opened) {
                if (!(window instanceof JDialog dialog) || !dialog.isShowing()) continue;
                // The allowed-commands list is the person's to edit but only shows what the agent just changed, so it closes too.
                boolean viewer = "agent.commands".equals(dialog.getName());
                if (!ownedBy(dialog) || PersonConfirmation.isPersonOnly(dialog) && !viewer || String.valueOf(dialog.getName()).startsWith("agent.approval")) continue;
                dialog.dispatchEvent(new WindowEvent(dialog, WindowEvent.WINDOW_CLOSING));
            }
        });
        timer.setRepeats(false);
        timer.start();
    }

    private boolean ownedBy(Window window) {
        for (Window current = window.getOwner(); current != null; current = current.getOwner()) if (current == owner) return true;
        return false;
    }
}
