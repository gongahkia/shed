package shed;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Rectangle;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import javax.swing.AbstractAction;
import javax.swing.JComponent;
import javax.swing.KeyStroke;

final class GitGraphCanvas extends JComponent {
    private final ConfigManager config;
    private final java.util.function.Supplier<Font> fontSupplier;
    private final java.util.function.Consumer<GitGraphModel.Commit> selectionListener;
    private Font textFont() { return fontSupplier.get(); }
    private int px(int value) { return UiZoom.scale(value, config.getUiZoom()); }
    private int rowHeight() { return Math.max(px(40), getFontMetrics(textFont()).getHeight() + px(12)); }
    private GitGraphModel.Snapshot snapshot = GitGraphModel.unavailable("");
    private int selected = -1;

    GitGraphCanvas(ConfigManager config, java.util.function.Supplier<Font> fontSupplier,
                java.util.function.Consumer<GitGraphModel.Commit> selectionListener) {
        this.config = config;
        this.fontSupplier = fontSupplier;
        this.selectionListener = selectionListener;
        setFocusable(true);
        setOpaque(true);
        setToolTipText("");
        setBackground(config.getNormalColor());
        AccessibilitySupport.describe(this, "Git commit graph", "Colored local Git commit topology. Arrow keys select commits.");
        addFocusListener(new FocusAdapter() {
            @Override public void focusGained(FocusEvent event) { repaint(); }
            @Override public void focusLost(FocusEvent event) { repaint(); }
        });
        addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent event) {
                select(event.getY() / rowHeight());
                requestFocusInWindow();
            }
        });
        getInputMap(WHEN_FOCUSED).put(KeyStroke.getKeyStroke("UP"), "previous");
        getInputMap(WHEN_FOCUSED).put(KeyStroke.getKeyStroke("DOWN"), "next");
        getInputMap(WHEN_FOCUSED).put(KeyStroke.getKeyStroke("HOME"), "first");
        getInputMap(WHEN_FOCUSED).put(KeyStroke.getKeyStroke("END"), "last");
        getActionMap().put("previous", new AbstractAction() { @Override public void actionPerformed(java.awt.event.ActionEvent event) { select(selected - 1); } });
        getActionMap().put("next", new AbstractAction() { @Override public void actionPerformed(java.awt.event.ActionEvent event) { select(selected + 1); } });
        getActionMap().put("first", new AbstractAction() { @Override public void actionPerformed(java.awt.event.ActionEvent event) { select(0); } });
        getActionMap().put("last", new AbstractAction() { @Override public void actionPerformed(java.awt.event.ActionEvent event) { select(snapshot.rows().size() - 1); } });
    }

    void setSnapshot(GitGraphModel.Snapshot snapshot) {
        this.snapshot = snapshot == null ? GitGraphModel.unavailable("") : snapshot;
        selected = -1;
        setBackground(config.getNormalColor());
        revalidate();
        repaint();
    }

    void select(int index) {
        if (index < 0 || index >= snapshot.rows().size()) return;
        selected = index;
        selectionListener.accept(snapshot.rows().get(index).commit());
        scrollRectToVisible(new Rectangle(getVisibleRect().x, index * rowHeight(), 1, rowHeight()));
        repaint();
    }

    GitGraphModel.Commit selectedCommit() {
        return selected < 0 ? null : snapshot.rows().get(selected).commit();
    }

    void selectCommit(String hash) {
        for (int index = 0; index < snapshot.rows().size(); index++) {
            if (snapshot.rows().get(index).commit().hash().equals(hash)) {
                select(index);
                return;
            }
        }
    }

    int rowAt(int y) { return y / rowHeight(); }

    @Override public String getToolTipText(MouseEvent event) {
        int row = rowAt(event.getY());
        if (row < 0 || row >= snapshot.rows().size()) return null;
        var commit = snapshot.rows().get(row).commit();
        return commit.shortHash() + " · " + commit.author() + " · " + commit.subject();
    }

    @Override
    public Dimension getPreferredSize() {
        int graphWidth = graphWidth();
        int widest = 0;
        Font font = textFont();
        FontMetrics metrics = getFontMetrics(font);
        FontMetrics hashMetrics = getFontMetrics(font.deriveFont(Font.BOLD));
        for (GitGraphModel.Row row : snapshot.rows()) {
            GitGraphModel.Commit commit = row.commit();
            int width = metrics.stringWidth(commit.timestamp()) + px(16)
                + hashMetrics.stringWidth(commit.shortHash()) + px(16) + metrics.stringWidth(commit.subject());
            if (!commit.decorations().isBlank()) width += metrics.stringWidth(commit.decorations()) + px(16);
            widest = Math.max(widest, width);
        }
        return new Dimension(Math.max(px(760), graphWidth + widest + px(36)), Math.max(1, snapshot.rows().size()) * rowHeight());
    }

    @Override
    protected void paintComponent(Graphics graphics) {
        super.paintComponent(graphics);
        Graphics2D g = (Graphics2D) graphics.create();
        try {
            g.setColor(config.getNormalColor());
            g.fillRect(0, 0, getWidth(), getHeight());
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setStroke(new BasicStroke(Math.max(1.5f, (float) config.getUiZoom() * 1.6f),
                BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            int rowHeight = rowHeight();
            Font font = textFont();
            Rectangle clip = g.getClipBounds();
            int first = clip == null ? 0 : Math.max(0, clip.y / rowHeight);
            int last = clip == null ? snapshot.rows().size() : Math.min(snapshot.rows().size(), (clip.y + clip.height) / rowHeight + 1);
            for (int index = first; index < last; index++) drawRow(g, snapshot.rows().get(index), index, rowHeight, font);
        } finally {
            g.dispose();
        }
    }

    private void drawRow(Graphics2D g, GitGraphModel.Row row, int index, int rowHeight, Font font) {
        int top = index * rowHeight;
        int middle = top + rowHeight / 2;
        int bottom = top + rowHeight;
        if (index == selected) {
            g.setColor(config.getCurrentLineHighlightColor());
            g.fillRect(0, top, getWidth(), rowHeight);
            g.setColor(config.getFocusColor());
            g.fillRect(0, top, px(3), rowHeight);
            if (hasFocus()) g.drawRect(0, top, getWidth() - 1, rowHeight - 1);
        }
        for (int lane = 0; lane < row.beforeLanes().size(); lane++) {
            int x = laneX(lane);
            if (lane == row.lane()) {
                drawLine(g, x, top, x, middle, lane);
                continue;
            }
            int target = row.afterLanes().indexOf(row.beforeLanes().get(lane));
            if (target >= 0) drawLine(g, x, top, laneX(target), bottom, target);
        }
        for (String parent : row.commit().parents()) {
            int target = row.afterLanes().indexOf(parent);
            if (target >= 0) drawLine(g, laneX(row.lane()), middle, laneX(target), bottom, target);
        }
        g.setColor(laneColor(row.lane()));
        g.fillOval(laneX(row.lane()) - px(5), middle - px(5), px(10), px(10));
        FontMetrics metrics = g.getFontMetrics(font);
        int baseline = top + (rowHeight - metrics.getHeight()) / 2 + metrics.getAscent();
        drawMetadata(g, row.commit(), graphWidth() + px(8), baseline, font);
    }

    private void drawMetadata(Graphics2D g, GitGraphModel.Commit commit, int x, int baseline, Font font) {
        g.setFont(font);
        FontMetrics metrics = g.getFontMetrics();
        g.setColor(config.getMutedForegroundColor());
        g.drawString(commit.timestamp(), x, baseline);
        x += metrics.stringWidth(commit.timestamp()) + px(16);
        if (!commit.decorations().isBlank()) {
            g.setColor(config.getSyntaxStringColor());
            g.drawString(commit.decorations(), x, baseline);
            x += metrics.stringWidth(commit.decorations()) + px(16);
        }
        g.setFont(font.deriveFont(Font.BOLD));
        metrics = g.getFontMetrics();
        g.setColor(config.getCaretColor());
        g.drawString(commit.shortHash(), x, baseline);
        x += metrics.stringWidth(commit.shortHash()) + px(16);
        g.setFont(font);
        g.setColor(config.getEditorForeground());
        g.drawString(commit.subject(), x, baseline);
    }

    private void drawLine(Graphics2D g, int x1, int y1, int x2, int y2, int lane) {
        g.setColor(laneColor(lane));
        if (x1 == x2) {
            g.drawLine(x1, y1, x2, y2);
            return;
        }
        var path = new java.awt.geom.Path2D.Float();
        double bend = (y1 + y2) * 0.5;
        path.moveTo(x1, y1);
        path.curveTo(x1, bend, x2, bend, x2, y2);
        g.draw(path);
    }

    private int graphWidth() {
        return px(16) + Math.max(1, snapshot.laneCount()) * px(19) + px(12);
    }

    private int laneX(int lane) {
        return px(16) + lane * px(19);
    }

    private Color laneColor(int lane) {
        return switch (Math.floorMod(lane, 7)) {
            case 0 -> config.getSyntaxKeywordColor();
            case 1 -> config.getSyntaxTypeColor();
            case 2 -> config.getSyntaxStringColor();
            case 3 -> config.getSyntaxNumberColor();
            case 4 -> config.getSyntaxFunctionColor();
            case 5 -> config.getSyntaxAnnotationColor();
            default -> config.getSyntaxConstantColor();
        };
    }
}
