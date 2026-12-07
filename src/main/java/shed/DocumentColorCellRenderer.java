package shed;

import java.awt.Color;
import java.awt.Component;
import java.awt.Graphics;
import javax.swing.Icon;
import javax.swing.JTable;
import javax.swing.table.DefaultTableCellRenderer;

final class DocumentColorCellRenderer extends DefaultTableCellRenderer {
    @Override public Component getTableCellRendererComponent(JTable table, Object value, boolean selected,
                                                              boolean focused, int row, int column) {
        super.getTableCellRendererComponent(table, value, selected, focused, row, column);
        long rgba = Long.parseLong(value.toString().substring(1), 16);
        Color color = new Color((int) ((rgba >>> 8) | (rgba << 24)), true);
        int size = Math.min(WorkbenchStyle.px(14), table.getRowHeight(row) - 4);
        setIcon(new Swatch(color, size, getForeground()));
        setIconTextGap(WorkbenchStyle.px(7));
        return this;
    }

    private record Swatch(Color color, int size, Color border) implements Icon {
        @Override public int getIconWidth() { return size; }
        @Override public int getIconHeight() { return size; }

        @Override public void paintIcon(Component component, Graphics graphics, int x, int y) {
            if (color.getAlpha() < 255) {
                graphics.setColor(Color.WHITE);
                graphics.fillRect(x, y, size, size);
                int half = size / 2;
                graphics.setColor(Color.GRAY);
                graphics.fillRect(x, y, half, half);
                graphics.fillRect(x + half, y + half, size - half, size - half);
            }
            graphics.setColor(color);
            graphics.fillRect(x, y, size, size);
            graphics.setColor(border);
            graphics.drawRect(x, y, size - 1, size - 1);
        }
    }
}
