package shed;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.Font;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.swing.BorderFactory;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTextArea;

final class FileVersionPreview extends JPanel {
    private static final int PREVIEW_LIMIT = 128 * 1024;
    private static final String TRUNCATED = "\n\n[Preview truncated]";

    private final JTextArea disk = readOnly("Disk version");
    private final JTextArea draft = readOnly("Draft version");
    private final JLabel diskTitle = new JLabel("Disk version");
    private final JPanel diskPanel = column(diskTitle, disk);
    private final JSplitPane split;

    FileVersionPreview(String draftTitle, Font codeFont) {
        super(new BorderLayout());
        disk.setFont(codeFont);
        draft.setFont(codeFont);
        split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, diskPanel, column(new JLabel(draftTitle), draft));
        split.setResizeWeight(0.5);
        add(split);
        showDisk(false);
    }

    void setDraft(String text) {
        setPreview(draft, limit(text));
    }

    void setDisk(String title, String text) {
        diskTitle.setText(title);
        setPreview(disk, text);
    }

    void showDisk(boolean visible) {
        diskPanel.setVisible(visible);
        split.setDividerSize(visible ? WorkbenchStyle.px(6) : 0);
        if (visible) {
            javax.swing.SwingUtilities.invokeLater(() -> {
                if (diskPanel.isVisible()) split.setDividerLocation(0.5);
            });
        } else split.setDividerLocation(0);
    }

    static String readDisk(Path path) throws IOException {
        try (var reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            char[] preview = new char[PREVIEW_LIMIT + 1];
            int count = 0;
            for (int read; count < preview.length && (read = reader.read(preview, count, preview.length - count)) != -1;) {
                count += read;
            }
            return limit(new String(preview, 0, count));
        }
    }

    private static String limit(String text) {
        if (text == null) return "";
        if (text.length() <= PREVIEW_LIMIT) return text;
        int end = PREVIEW_LIMIT;
        if (Character.isHighSurrogate(text.charAt(end - 1))) end--;
        return text.substring(0, end) + TRUNCATED;
    }

    private static void setPreview(JTextArea area, String text) {
        area.setText(text);
        area.setCaretPosition(0);
    }

    private static JPanel column(JLabel heading, JTextArea text) {
        var column = new JPanel(new BorderLayout(0, WorkbenchStyle.px(6)));
        column.setMinimumSize(new Dimension());
        heading.setBorder(BorderFactory.createEmptyBorder(0, WorkbenchStyle.px(6), 0, 0));
        heading.setLabelFor(text);
        column.add(heading, BorderLayout.NORTH);
        var scroll = new JScrollPane(text);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        column.add(scroll, BorderLayout.CENTER);
        return column;
    }

    private static JTextArea readOnly(String name) {
        var area = new JTextArea();
        area.setName("recovery." + (name.equals("Disk version") ? "disk" : "draft"));
        area.setEditable(false);
        area.setMargin(new java.awt.Insets(WorkbenchStyle.px(6), WorkbenchStyle.px(8),
            WorkbenchStyle.px(6), WorkbenchStyle.px(8)));
        AccessibilitySupport.describe(area, name, "Read-only file preview.");
        return area;
    }
}
