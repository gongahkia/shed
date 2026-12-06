package shed;

import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import javax.swing.AbstractButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JTextField;

/** Shared, zoom-aware hit areas for the three search surfaces. */
final class SearchControlMetrics {
    private SearchControlMetrics() { }
    static void apply(Container parent, Texteditor editor) {
        double zoom = editor.configManager.getUiZoom();
        for (Component child : parent.getComponents()) {
            if (child instanceof javax.swing.JScrollPane) continue;
            if (child instanceof javax.swing.JLabel || child instanceof AbstractButton || child instanceof JTextField || child instanceof JComboBox<?>)
                child.setFont(editor.resolveUiFont());
            java.awt.Insets insets = child instanceof javax.swing.JComponent c ? c.getInsets() : new java.awt.Insets(0, 0, 0, 0);
            int height = Math.max(UiZoom.scale(40, zoom), child.getFont() == null ? 0
                : child.getFontMetrics(child.getFont()).getHeight() + Math.max(UiZoom.scale(10, zoom), insets.top + insets.bottom));
            if (child instanceof AbstractButton button) {
                if (button.getUI() instanceof com.formdev.flatlaf.ui.FlatButtonUI) continue;
                if (button instanceof javax.swing.JButton push) styleButton(push, editor.configManager);
                int width = button.getFontMetrics(button.getFont()).stringWidth(button.getText() == null ? "" : button.getText())
                    + UiZoom.scale(button instanceof JCheckBox ? 34 : 24, zoom);
                button.setPreferredSize(new Dimension(width, height));
            } else if (child instanceof JTextField field) {
                field.setPreferredSize(new Dimension(UiZoom.scale(180, zoom), height));
            } else if (child instanceof JComboBox<?> combo) {
                combo.setBackground(editor.configManager.getRaisedSurfaceColor());
                combo.setForeground(editor.configManager.getEditorForeground());
                combo.setPreferredSize(new Dimension(UiZoom.scale(145, zoom), height));
            } else if (child instanceof Container nested) apply(nested, editor);
        }
        parent.invalidate();
        if (parent instanceof javax.swing.JComponent component) component.revalidate();
    }
    static void styleButton(javax.swing.JButton button, ConfigManager config) {
        button.setUI(new WorkbenchStyle.ButtonUI());
        button.setOpaque(false);
        button.setBorder(javax.swing.UIManager.getBorder("Button.border"));
        button.setBackground(config.getRaisedSurfaceColor());
        button.setForeground(config.getEditorForeground());
    }
}
