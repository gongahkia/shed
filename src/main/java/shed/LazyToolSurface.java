package shed;

import java.awt.BorderLayout;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javax.swing.JPanel;

/** Keeps a stable dock component while deferring controls and listeners until first use. */
final class LazyToolSurface implements ToolWindowHost.ToolSurface {
    private final JPanel panel = new JPanel(new BorderLayout());
    private Supplier<ToolWindowHost.ToolSurface> factory;
    private final Consumer<ToolWindowHost.ToolSurface> appearance;
    private ToolWindowHost.ToolSurface delegate;
    private boolean closed;

    LazyToolSurface(Supplier<ToolWindowHost.ToolSurface> factory, Consumer<ToolWindowHost.ToolSurface> appearance) {
        this.factory = factory;
        this.appearance = appearance;
    }

    ToolWindowHost.ToolSurface get() {
        if (closed) throw new IllegalStateException("Tool surface is closed");
        if (delegate == null) {
            delegate = Objects.requireNonNull(factory.get());
            factory = null;
            panel.add(delegate.component(), BorderLayout.CENTER);
            appearance.accept(delegate);
            panel.revalidate();
            panel.repaint();
        }
        return delegate;
    }

    ToolWindowHost.ToolSurface peek() { return delegate; }
    @Override public JPanel component() { return panel; }
    @Override public void refresh() { if (delegate != null && !closed) delegate.refresh(); }
    @Override public void refreshAppearance() { if (delegate != null && !closed) delegate.refreshAppearance(); }
    @Override public void focus() { get().focus(); }
    @Override public void close() {
        if (closed) return;
        closed = true;
        factory = null;
        if (delegate != null) delegate.close();
    }
}
