package shed;

import com.formdev.flatlaf.FlatClientProperties;
import com.formdev.flatlaf.ui.FlatButtonBorder;
import com.formdev.flatlaf.ui.FlatButtonUI;
import com.formdev.flatlaf.ui.FlatTextBorder;
import com.formdev.flatlaf.ui.FlatTextFieldUI;
import com.formdev.flatlaf.ui.FlatToggleButtonUI;
import java.awt.Insets;
import javax.swing.AbstractButton;
import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.JTextField;
import javax.swing.JToggleButton;
import javax.swing.UIManager;

/** FlatLaf controls for workbench screens that use the active Shed palette. */
final class FlatWorkbenchControls {
    private FlatWorkbenchControls() { }

    static JButton button(String text) { return button(text, null); }

    static JButton more(JMenuItem... items) {
        JButton button = button("More…");
        JPopupMenu menu = new JPopupMenu();
        for (JMenuItem item : items) menu.add(item);
        button.addActionListener(event -> menu.show(button, 0, button.getHeight()));
        return button;
    }

    static JMenuItem menuItem(String text, Runnable action) {
        JMenuItem item = new JMenuItem(text);
        item.addActionListener(event -> action.run());
        return item;
    }

    static JButton button(String text, Icon icon) {
        return new JButton(text, icon) {
            @Override public void updateUI() {
                setUI(new FlatButtonUI(false) {
                    @Override protected void installDefaults(AbstractButton button) {
                        super.installDefaults(button);
                        hoverBackground = UIManager.getColor("shed.surface");
                        pressedBackground = UIManager.getColor("shed.selection");
                        installButtonBorder(button);
                    }
                });
            }
        };
    }

    static JToggleButton toggle(String text) {
        return new JToggleButton(text) {
            @Override public void updateUI() {
                setUI(new FlatToggleButtonUI(false) {
                    @Override protected void installDefaults(AbstractButton button) {
                        super.installDefaults(button);
                        hoverBackground = UIManager.getColor("shed.surface");
                        pressedBackground = UIManager.getColor("shed.selection");
                        selectedBackground = pressedBackground;
                        selectedForeground = UIManager.getColor("List.selectionForeground");
                        toolbarHoverBackground = UIManager.getColor("shed.raised");
                        toolbarPressedBackground = selectedBackground;
                        toolbarSelectedBackground = selectedBackground;
                        toolbarSelectedForeground = selectedForeground;
                        installButtonBorder(button);
                    }
                });
            }
        };
    }

    private static void installButtonBorder(AbstractButton button) {
        button.setBorder(new ButtonBorder());
        int vertical = WorkbenchStyle.px(5);
        int horizontal = WorkbenchStyle.px(10);
        button.setMargin(new Insets(vertical, horizontal, vertical, horizontal));
    }

    static JTextField search(String placeholder) {
        JTextField field = textField(placeholder);
        field.putClientProperty(FlatClientProperties.TEXT_FIELD_LEADING_ICON, WorkbenchIcons.SEARCH);
        return field;
    }

    static JTextField textField(String placeholder) {
        JTextField field = new JTextField() {
            @Override public void updateUI() {
                setUI(new FlatTextFieldUI() {
                    @Override protected void installDefaults() {
                        super.installDefaults();
                        placeholderForeground = UIManager.getColor("shed.muted");
                        iconTextGap = 6;
                        getComponent().setBorder(new FieldBorder());
                    }
                });
            }
        };
        field.putClientProperty(FlatClientProperties.PLACEHOLDER_TEXT, placeholder);
        field.setMargin(new Insets(6, 8, 6, 8));
        return field;
    }

    private static final class ButtonBorder extends FlatButtonBorder {
        ButtonBorder() {
            arc = 8;
            focusWidth = 1;
            borderWidth = 1;
            borderColor = UIManager.getColor("shed.border");
            focusColor = UIManager.getColor("shed.focus");
            focusedBorderColor = focusColor;
            toolbarFocusColor = focusColor;
            toolbarMargin = new Insets(3, 3, 3, 3);
            toolbarSpacingInsets = new Insets(1, 2, 1, 2);
        }
    }

    private static final class FieldBorder extends FlatTextBorder {
        FieldBorder() {
            focusWidth = 1;
            borderWidth = 1;
            borderColor = UIManager.getColor("shed.border");
            focusColor = UIManager.getColor("shed.focus");
            focusedBorderColor = focusColor;
        }

        @Override protected int getArc(java.awt.Component component) { return 8; }
    }
}
