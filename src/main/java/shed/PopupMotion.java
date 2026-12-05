package shed;

import java.awt.AlphaComposite;
import java.awt.Component;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.LayoutManager;
import java.awt.event.HierarchyEvent;
import java.util.function.Consumer;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;

/** Fades the content in after a popup is already visible and interactive. */
final class PopupMotion {
    private final UiTransition entrance;
    private float alpha = 1;

    private PopupMotion(JComponent surface, Component motionOwner) {
        entrance = new UiTransition(surface, motionOwner);
        surface.addHierarchyListener(event -> {
            if ((event.getChangeFlags() & HierarchyEvent.SHOWING_CHANGED) == 0) return;
            if (surface.isShowing()) entrance.start(110, progress -> {
                alpha = (float) (0.60 + 0.40 * progress);
                surface.repaint();
            });
            else {
                entrance.stop();
                alpha = 1;
            }
        });
    }

    static JPanel panel(Component motionOwner, LayoutManager layout) {
        return new JPanel(layout) {
            private final PopupMotion motion = new PopupMotion(this, motionOwner);
            @Override protected void paintChildren(Graphics graphics) {
                motion.paint(graphics, super::paintChildren);
            }
        };
    }

    static final class Menu extends JPopupMenu {
        private final PopupMotion motion;
        Menu(Component motionOwner) { motion = new PopupMotion(this, motionOwner); }

        @Override protected void paintChildren(Graphics graphics) {
            motion.paint(graphics, super::paintChildren);
        }
    }

    private void paint(Graphics graphics, Consumer<Graphics> paint) {
        if (alpha == 1 || !(graphics instanceof Graphics2D)) {
            paint.accept(graphics);
            return;
        }
        Graphics2D frame = (Graphics2D) graphics.create();
        try {
            frame.setComposite(AlphaComposite.SrcOver.derive(alpha));
            paint.accept(frame);
        } finally {
            frame.dispose();
        }
    }
}
