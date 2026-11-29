package shed;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.text.ComponentView;
import javax.swing.text.Element;
import javax.swing.text.html.HTML;

/** In-document zoom and panning for generated Mermaid images. */
final class MarkdownDiagramView extends ComponentView {
    MarkdownDiagramView(Element element) { super(element); }
    @Override protected java.awt.Component createComponent() {
        var source = getElement().getAttributes().getAttribute(HTML.Attribute.SRC);
        try {
            var uri = java.net.URI.create(String.valueOf(source));
            if (!"file".equalsIgnoreCase(uri.getScheme())) throw new IllegalArgumentException("local diagram expected");
            var image = javax.imageio.ImageIO.read(java.nio.file.Path.of(uri).toFile());
            if (image == null) throw new IllegalArgumentException("unreadable diagram");
            return new DiagramPanel(image, getContainer());
        } catch (java.io.IOException | IllegalArgumentException error) {
            return new JLabel("Diagram unavailable: " + error.getMessage());
        }
    }
    @Override public float getMinimumSpan(int axis) { return axis == X_AXIS ? 32 : getPreferredSpan(axis); }
    @Override public float getPreferredSpan(int axis) {
        int width = getContainer() == null ? 640 : Math.max(1, getContainer().getWidth() - 52);
        if (axis == X_AXIS) return width;
        return getComponent() instanceof DiagramPanel panel ? panel.preferredHeight(width) : 160;
    }
    @Override public float getMaximumSpan(int axis) { return axis == X_AXIS ? Integer.MAX_VALUE : getPreferredSpan(axis); }
    @Override public void paint(Graphics graphics, java.awt.Shape allocation) {
        super.paint(graphics, allocation);
        if (getComponent() instanceof java.awt.Container component && getContainer() != null && !getContainer().isShowing()) {
            layout(component);
            var bounds = allocation.getBounds();var local = graphics.create(bounds.x,bounds.y,bounds.width,bounds.height);
            try { component.paint(local); } finally { local.dispose(); }
        }
    }
    private static void layout(java.awt.Container container) {
        container.doLayout();for (var child : container.getComponents()) if (child instanceof java.awt.Container nested) layout(nested);
    }

    static final class DiagramPanel extends JPanel {
        private final java.awt.image.BufferedImage image;
        private final JPanel canvas;
        private final JScrollPane scroll;
        private final JLabel percentage = new JLabel();
        private double zoom = 1;
        private boolean fit = true;
        DiagramPanel(java.awt.image.BufferedImage image, java.awt.Component owner) {
            super(new BorderLayout());this.image = image;
            if (owner != null) { setFont(owner.getFont());setBackground(owner.getBackground());setForeground(owner.getForeground()); }
            var controls = new JPanel(new java.awt.FlowLayout(java.awt.FlowLayout.LEADING,4,2));
            controls.setBackground(getBackground());
            var label = new JLabel("Mermaid");label.setFont(getFont());label.setForeground(getForeground());controls.add(label);
            button(controls,"−","Zoom out",()->setZoom(scale() / 1.25));
            button(controls,"+","Zoom in",()->setZoom(scale() * 1.25));
            button(controls,"Fit","Fit diagram to width",()->{fit = true;updateZoom();});
            button(controls,"100%","Actual size",()->setZoom(1));
            percentage.setFont(getFont());percentage.setForeground(getForeground());controls.add(percentage);
            canvas = new JPanel() {
                @Override public Dimension getPreferredSize() { double s=scale();return new Dimension((int)Math.ceil(image.getWidth()*s),(int)Math.ceil(image.getHeight()*s)); }
                @Override protected void paintComponent(Graphics graphics) {
                    super.paintComponent(graphics);var g=(Graphics2D)graphics.create();
                    try {g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_BICUBIC);var size=getPreferredSize();g.drawImage(image,0,0,size.width,size.height,null);}finally{g.dispose();}
                }
            };
            canvas.setBackground(getBackground());
            canvas.getAccessibleContext().setAccessibleName("Mermaid diagram. Use zoom buttons and scrollbars to inspect.");
            scroll = new JScrollPane(canvas);scroll.setBorder(javax.swing.BorderFactory.createEmptyBorder());scroll.getViewport().setBackground(getBackground());
            scroll.addMouseWheelListener(event->{if(event.isControlDown()){setZoom(scale() * Math.pow(1.15,-event.getPreciseWheelRotation()));event.consume();}});
            scroll.addComponentListener(new java.awt.event.ComponentAdapter(){@Override public void componentResized(java.awt.event.ComponentEvent event){if(fit)updateZoom();}});
            if (owner instanceof javax.swing.JComponent component && component.getClientProperty(MarkdownPreviewHtmlKit.FOCUS_HANDLER) instanceof Runnable activate)
                canvas.addMouseListener(new java.awt.event.MouseAdapter(){@Override public void mousePressed(java.awt.event.MouseEvent event){activate.run();}});
            add(controls,BorderLayout.NORTH);add(scroll,BorderLayout.CENTER);updateZoom();
        }
        private void button(JPanel controls,String text,String tooltip,Runnable action) {
            var button = new JButton(text);button.setFont(getFont());button.setToolTipText(tooltip);
            button.getAccessibleContext().setAccessibleName(tooltip);button.addActionListener(event->action.run());controls.add(button);
        }
        private double scale() {return fit ? Math.min(1,Math.max(1,scroll.getViewport().getWidth())/(double)image.getWidth()) : zoom;}
        private void setZoom(double scale) {fit=false;zoom=Math.max(0.1,Math.min(8,scale));updateZoom();}
        private void updateZoom() {percentage.setText(Math.round(scale()*100)+"%");canvas.revalidate();canvas.repaint();}
        int preferredHeight(int width) {return Math.min(480,Math.max(120,(int)Math.ceil(image.getHeight()*Math.min(1,width/(double)image.getWidth()))+44));}
    }
}
