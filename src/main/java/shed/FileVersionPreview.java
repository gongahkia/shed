package shed;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import javax.swing.BorderFactory;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTextArea;
import javax.swing.UIManager;
import javax.swing.text.BadLocationException;
import javax.swing.text.DefaultHighlighter;

final class FileVersionPreview extends JPanel {
    private static final int PREVIEW_LIMIT = 128 * 1024;
    private static final String TRUNCATED = "\n\n[Preview truncated]";

    private final JTextArea disk = readOnly("Disk version");
    private final JTextArea draft = readOnly("Draft version");
    private final JLabel diskTitle = new JLabel("Disk version");
    private final JScrollPane diskScroll = scroll(disk);
    private final JScrollPane draftScroll = scroll(draft);
    private final JPanel diskPanel = column(diskTitle, disk, diskScroll);
    private final JSplitPane split;
    private boolean aligned;

    FileVersionPreview(String draftTitle, Font codeFont) {
        super(new BorderLayout());
        disk.setFont(codeFont);
        draft.setFont(codeFont);
        split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, diskPanel, column(new JLabel(draftTitle), draft, draftScroll));
        split.setResizeWeight(0.5);
        diskScroll.getVerticalScrollBar().addAdjustmentListener(event -> syncScroll(draftScroll, event.getValue()));
        draftScroll.getVerticalScrollBar().addAdjustmentListener(event -> syncScroll(diskScroll, event.getValue()));
        add(split);
        showDisk(false);
    }

    void setDraft(String text) {
        aligned = false;
        setPreview(draft, bound(text).display());
    }

    void setDisk(String title, String text) {
        diskTitle.setText(title);
        setPreview(disk, text);
    }

    void showComparison(String title, SideBySide comparison) {
        setDisk(title, comparison.disk().text());
        setPreview(draft, comparison.draft().text());
        highlight(disk, comparison.disk(), "shed.error", new Color(0xCC4855));
        highlight(draft, comparison.draft(), "shed.success", new Color(0x27815C));
        diskScroll.getVerticalScrollBar().setValue(0);
        draftScroll.getVerticalScrollBar().setValue(0);
        aligned = true;
    }

    private void syncScroll(JScrollPane target, int value) {
        if (aligned) target.getVerticalScrollBar().setValue(value);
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
        return readDiskText(path).display();
    }

    static PreviewText readDiskText(Path path) throws IOException {
        try (var reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            char[] preview = new char[PREVIEW_LIMIT + 1];
            int count = 0;
            for (int read; count < preview.length && (read = reader.read(preview, count, preview.length - count)) != -1;) {
                count += read;
            }
            return bound(new String(preview, 0, count));
        }
    }

    static PreviewText bound(String text) {
        if (text == null) return new PreviewText("", false);
        if (text.length() <= PREVIEW_LIMIT) return new PreviewText(text, false);
        int end = PREVIEW_LIMIT;
        if (Character.isHighSurrogate(text.charAt(end - 1))) end--;
        return new PreviewText(text.substring(0, end), true);
    }

    record PreviewText(String content, boolean truncated) {
        String display() { return truncated ? content + TRUNCATED : content; }
    }

    record SideBySide(ComparisonColumn disk, ComparisonColumn draft) {
        static SideBySide compare(PreviewText disk, PreviewText draft) {
            var diff = DiffStyle.AMP.compare(disk.content(), draft.content());
            var left = new ColumnBuilder(disk);
            var right = new ColumnBuilder(draft);
            for (var edit : diff.edits()) {
                left.appendUnchanged(edit.getBeginA());
                right.appendUnchanged(edit.getBeginB());
                int rows = Math.max(edit.getLengthA(), edit.getLengthB());
                left.appendChanged(edit.getEndA(), rows);
                right.appendChanged(edit.getEndB(), rows);
            }
            left.appendUnchanged(diff.left().size());
            right.appendUnchanged(diff.right().size());
            boolean showLineEnding = !disk.truncated() && !draft.truncated()
                && diff.left().size() > 0 && diff.right().size() > 0
                && diff.left().isMissingNewlineAtEnd() != diff.right().isMissingNewlineAtEnd();
            return new SideBySide(left.finish(showLineEnding && diff.left().isMissingNewlineAtEnd()),
                right.finish(showLineEnding && diff.right().isMissingNewlineAtEnd()));
        }
    }

    record ComparisonColumn(String text, List<ChangedSpan> changes) { }
    record ChangedSpan(int start, int end) { }

    private static final class ColumnBuilder {
        private final PreviewText preview;
        private final String[] lines;
        private final StringBuilder text = new StringBuilder();
        private final List<ChangedSpan> changes = new ArrayList<>();
        private int line;

        private ColumnBuilder(PreviewText preview) {
            this.preview = preview;
            lines = preview.content().split("\n", -1);
        }

        private void appendUnchanged(int end) {
            while (line < end) text.append(lines[line++]).append('\n');
        }

        private void appendChanged(int end, int rows) {
            int actual = end - line;
            int start = text.length();
            appendUnchanged(end);
            if (actual > 0) changes.add(new ChangedSpan(start, text.length()));
            text.append("\n".repeat(rows - actual));
        }

        private ComparisonColumn finish(boolean missingNewline) {
            if (missingNewline) text.append("\\ No newline at end of file\n");
            if (preview.truncated()) text.append(TRUNCATED);
            return new ComparisonColumn(text.toString(), List.copyOf(changes));
        }
    }

    private static void setPreview(JTextArea area, String text) {
        area.getHighlighter().removeAllHighlights();
        area.setText(text);
        area.setCaretPosition(0);
    }

    private static void highlight(JTextArea area, ComparisonColumn column, String colorKey, Color fallback) {
        Color color = UIManager.getColor(colorKey);
        if (color == null) color = fallback;
        var tint = new Color(color.getRed(), color.getGreen(), color.getBlue(), 65);
        var painter = new DefaultHighlighter.DefaultHighlightPainter(tint);
        for (var change : column.changes()) {
            try {
                area.getHighlighter().addHighlight(change.start(), change.end(), painter);
            } catch (BadLocationException impossible) {
                throw new IllegalStateException(impossible);
            }
        }
    }

    private static JPanel column(JLabel heading, JTextArea text, JScrollPane scroll) {
        var column = new JPanel(new BorderLayout(0, WorkbenchStyle.px(6)));
        column.setMinimumSize(new Dimension());
        heading.setBorder(BorderFactory.createEmptyBorder(0, WorkbenchStyle.px(6), 0, 0));
        heading.setLabelFor(text);
        column.add(heading, BorderLayout.NORTH);
        column.add(scroll, BorderLayout.CENTER);
        return column;
    }

    private static JScrollPane scroll(JTextArea text) {
        var scroll = new JScrollPane(text);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        return scroll;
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
