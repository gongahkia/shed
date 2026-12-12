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
 * outcome. Windows that were already open, and anything the person must answer, are left alone. If the next agent
 * action starts during the pause, the pending close is called off and those windows become the new action's to
 * close, so a window the next action reuses (Settings, Source Control) is never closed under it.
 */
final class AgentWindowTidy {
    static final int LINGER_MILLIS = 1500;
    /** The finished action whose close is still pending; only touched on the event thread. */
    private static AgentWindowTidy pending;
    private final Window owner;
    private final Set<Window> before = Collections.newSetFromMap(new IdentityHashMap<>());
    private final Set<Window> opened = Collections.newSetFromMap(new IdentityHashMap<>());
    private Timer timer;

    /** Remembers which windows are showing now; call on the event thread before the action opens anything. */
    AgentWindowTidy(Window owner) {
        this.owner = owner;
        Set<Window> carried = Collections.newSetFromMap(new IdentityHashMap<>());
        if (pending != null) { pending.timer.stop(); carried.addAll(pending.opened); pending = null; }
        for (Window window : Window.getWindows()) if (window.isShowing() && !carried.contains(window)) before.add(window);
    }

    /** After the pause, closes dialogs owned by Shed's window that the action opened and are still showing. */
    void tidy() {
        for (Window window : Window.getWindows()) if (window.isShowing() && !before.contains(window)) opened.add(window);
        timer = new Timer(LINGER_MILLIS, event -> {
            if (pending == this) pending = null;
            for (Window window : opened) {
                if (!(window instanceof JDialog dialog) || !dialog.isShowing()) continue;
                // The allowed-commands list is the person's to edit but only shows what the agent just changed, so it closes too.
                boolean viewer = "agent.commands".equals(dialog.getName());
                if (!ownedBy(dialog) || PersonConfirmation.isPersonOnly(dialog) && !viewer || String.valueOf(dialog.getName()).startsWith("agent.approval")) continue;
                dialog.dispatchEvent(new WindowEvent(dialog, WindowEvent.WINDOW_CLOSING));
            }
        });
        timer.setRepeats(false);
        pending = this;
        timer.start();
    }

    private boolean ownedBy(Window window) {
        for (Window current = window.getOwner(); current != null; current = current.getOwner()) if (current == owner) return true;
        return false;
    }
}
