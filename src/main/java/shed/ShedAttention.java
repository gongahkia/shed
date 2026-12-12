package shed;

import java.awt.*;

/**
 * Brings Shed forward when an agent works in it or the person must answer something. Windows opened from a
 * terminal often land on another macOS desktop, where requests expire unseen; activating the app switches to it.
 */
final class ShedAttention {
    private ShedAttention() {}

    /** Brings the window (and Shed) to the front; with ask, also bounces the Dock icon until the person looks. */
    static void bringForward(Window window, boolean ask) {
        if (window == null || GraphicsEnvironment.isHeadless()) return;
        var active = KeyboardFocusManager.getCurrentKeyboardFocusManager().getActiveWindow();
        if (active == null) {
            try {
                if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.APP_REQUEST_FOREGROUND))
                    Desktop.getDesktop().requestForeground(false);
            } catch (RuntimeException unsupported) {}
        }
        if (ask) {
            try {
                if (Taskbar.isTaskbarSupported() && Taskbar.getTaskbar().isSupported(Taskbar.Feature.USER_ATTENTION))
                    Taskbar.getTaskbar().requestUserAttention(true, false);
            } catch (RuntimeException unsupported) {}
        }
        if (active != window && window.isShowing()) window.toFront();
    }
}
