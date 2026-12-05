package shed;

import java.awt.Component;
import java.util.function.DoubleConsumer;
import javax.swing.Timer;

/** A short, elapsed-time transition confined to the Swing event thread. */
final class UiTransition {
    private final Component surface;
    private final Component motionOwner;
    private Timer timer;

    UiTransition(Component surface, Component motionOwner) {
        this.surface = surface;
        this.motionOwner = motionOwner;
    }

    void start(int durationMillis, DoubleConsumer frame) {
        stop();
        if (!surface.isShowing() || !UiMotion.enabled(motionOwner)) {
            frame.accept(1);
            return;
        }
        long started = System.nanoTime();
        frame.accept(0);
        timer = new Timer(16, event -> {
            double elapsed = (System.nanoTime() - started) / (durationMillis * 1_000_000.0);
            if (elapsed >= 1 || !surface.isShowing() || !UiMotion.enabled(motionOwner)) {
                stop();
                frame.accept(1);
                return;
            }
            double remaining = 1 - elapsed;
            frame.accept(1 - remaining * remaining);
        });
        timer.start();
    }

    void stop() {
        if (timer == null) return;
        timer.stop();
        timer = null;
    }
}
