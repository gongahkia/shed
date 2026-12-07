package shed;

import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Toolkit;
import java.awt.datatransfer.StringSelection;
import java.net.URI;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.swing.BorderFactory;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;

final class LspHoverDialog extends JDialog {
    private static final Pattern SOURCE_LINK = Pattern.compile(
        "(?m)^Source:\\h*(?:\\R\\h*)?\\*?\\[[^\\]\\r\\n]+]\\((file:[^\\r\\n]+?)\\)\\*?\\h*"
            + "(?:\\R\\h*\\*\\h*)?$");

    LspHoverDialog(Texteditor editor, String symbol, String location, String contents) {
        super(editor, "Hover Information", false);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        KeyboardFocusSupport.installEscape(getRootPane(), this::dispose);
        int gap = WorkbenchStyle.px(10);
        var surface = PopupMotion.panel(editor.getRootPane(), new BorderLayout(0, gap));
        surface.setBorder(BorderFactory.createEmptyBorder(gap, gap, gap, gap));
        setContentPane(surface);

        var header = new JPanel(new BorderLayout(0, WorkbenchStyle.px(5)));
        var heading = new JLabel(symbol.isBlank() ? "Hover Information" : symbol);
        heading.putClientProperty("html.disable", true);
        heading.setFont(heading.getFont().deriveFont(Font.BOLD, heading.getFont().getSize2D() + 4f));
        header.add(heading, BorderLayout.NORTH);
        var source = new JLabel(location);
        source.putClientProperty("html.disable", true);
        WorkbenchStyle.intent(source, "muted");
        header.add(source, BorderLayout.SOUTH);
        surface.add(header, BorderLayout.NORTH);

        String displayed = displayContents(contents);
        var detail = new JTextArea(displayed);
        detail.setEditable(false);
        detail.setLineWrap(true);
        detail.setWrapStyleWord(true);
        detail.setCaretPosition(0);
        AccessibilitySupport.describe(detail, "Hover details", "Information provided by the language server.");
        detail.setBorder(BorderFactory.createEmptyBorder(gap, gap, gap, gap));
        surface.add(new JScrollPane(detail), BorderLayout.CENTER);

        var copy = FlatWorkbenchControls.button("Copy");
        copy.addActionListener(event -> {
            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(displayed), null);
            copy.setText("Copied");
        });
        var close = FlatWorkbenchControls.button("Close");
        close.addActionListener(event -> dispose());
        var footer = new JPanel(new FlowLayout(FlowLayout.TRAILING, WorkbenchStyle.px(5), 0));
        footer.add(copy);
        footer.add(close);
        surface.add(footer, BorderLayout.SOUTH);
        getRootPane().setDefaultButton(close);
        editor.editorUiController.prepareDialog(this, 610, 300);
        pack();
        setLocationRelativeTo(editor);
    }

    static String displayContents(String contents) {
        String bounded = FileVersionPreview.bound(contents.strip()).display();
        // JDT LS can include a Markdown source link even in a plaintext hover.
        return SOURCE_LINK.matcher(bounded).replaceAll(match -> {
            String formatted = match.group();
            try {
                URI source = URI.create(match.group(1));
                String path = source.getPath();
                if (path != null && !path.endsWith("/")) {
                    String file = path.substring(path.lastIndexOf('/') + 1);
                    String line = source.getFragment();
                    formatted = "Source: " + file + (line != null && line.matches("[0-9]+") ? ":" + line : "");
                }
            } catch (IllegalArgumentException ignored) { }
            return Matcher.quoteReplacement(formatted);
        });
    }
}
