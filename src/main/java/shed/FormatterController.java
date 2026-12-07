package shed;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.event.ItemEvent;
import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.DefaultListCellRenderer;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;

final class FormatterController {
    private record Request(FileBuffer buffer, String content) { }
    private record LanguageOption(String extension, String label) {
        @Override public String toString() { return label; }
    }
    private record PolicyDraft(FormatterPolicy.Mode mode, String command, String args, boolean onSave) { }
    private final Texteditor editor;

    FormatterController(Texteditor editor) { this.editor = editor; }

    String formatCurrent() {
        FileBuffer buffer = editor.getCurrentBuffer();
        if (buffer == null || !buffer.hasFilePath() || buffer.isLargeFile()) return "Formatting requires a file-backed buffer";
        FormatterPolicy policy = policy(buffer);
        if (policy.mode() == FormatterPolicy.Mode.DISABLED) return "Formatting is disabled for ." + policy.extension();
        if (policy.mode() == FormatterPolicy.Mode.LSP) return editor.lspController.lspFormat();
        String content = editor.writingArea.getText();
        try {
            Path file = new File(buffer.getFilePath()).toPath().toAbsolutePath().normalize();
            Path workspace = editor.lspController.resolveWorkspaceRoot(file.getParent());
            Request request = new Request(buffer, content);
            int jobId = editor.asyncJobService.submit("External format", token -> {
                ExternalFormatter.Result result = ExternalFormatter.format(policy, workspace, file, content,
                    editor.configManager.getProcessTimeoutMs(), editor.configManager.getProcessOutputMaxBytes(), token);
                if (!result.succeeded()) throw new IOException(result.error());
                return new ExternalFormat(request, result.text());
            }, this::completeExternalFormat);
            return "External formatting requested (job " + jobId + ").";
        } catch (IOException error) {
            return "External formatting failed: " + error.getMessage();
        }
    }

    String showPolicyDialog() {
        FileBuffer buffer = editor.getCurrentBuffer();
        String active = buffer != null && buffer.hasFilePath() ? policy(buffer).extension() : "text";
        JDialog dialog = new JDialog(editor, "Formatter Policy", true);
        dialog.setDefaultCloseOperation(JDialog.DISPOSE_ON_CLOSE);
        KeyboardFocusSupport.installEscape(dialog.getRootPane(), dialog::dispose);
        int inset = WorkbenchStyle.px(14);
        var surface = PopupMotion.panel(editor.getRootPane(), new BorderLayout(0, WorkbenchStyle.px(8)));
        surface.setBorder(BorderFactory.createEmptyBorder(inset, inset, inset, inset));
        dialog.setContentPane(surface);
        var heading = new JLabel("Formatter Policy");
        heading.setFont(heading.getFont().deriveFont(Font.BOLD, heading.getFont().getSize2D() + WorkbenchStyle.px(5)));
        surface.add(heading, BorderLayout.NORTH);

        var language = new JComboBox<>(formatterLanguages(active));
        language.setSelectedItem(languageOption(active));
        language.setMaximumRowCount(12);
        var mode = new JComboBox<>(FormatterPolicy.Mode.values());
        mode.setRenderer(new DefaultListCellRenderer() {
            @Override public Component getListCellRendererComponent(JList<?> list, Object value, int index,
                    boolean selected, boolean focused) {
                Object label = value instanceof FormatterPolicy.Mode option ? switch (option) {
                    case LSP -> "Language server";
                    case EXTERNAL -> "External formatter";
                    case DISABLED -> "Off";
                } : value;
                return super.getListCellRendererComponent(list, label, index, selected, focused);
            }
        });
        var command = FlatWorkbenchControls.textField("Executable name or path");
        var args = FlatWorkbenchControls.textField("Optional arguments");
        var onSave = new JCheckBox("Format on save");
        var fields = new JPanel(new GridBagLayout());
        addField(fields, 0, "Language", language);
        addField(fields, 1, "Formatter", mode);
        var executableLabel = addField(fields, 2, "Executable", command);
        var argumentsLabel = addField(fields, 3, "Arguments", args);

        var hint = new JTextArea(2, 1);
        hint.setEditable(false);
        hint.setFocusable(false);
        hint.setLineWrap(true);
        hint.setWrapStyleWord(true);
        hint.setOpaque(false);
        var form = new JPanel();
        form.setLayout(new BoxLayout(form, BoxLayout.Y_AXIS));
        for (var component : new JComponent[] {fields, onSave, hint}) {
            component.setAlignmentX(Component.LEFT_ALIGNMENT);
            form.add(component);
            form.add(Box.createVerticalStrut(WorkbenchStyle.px(5)));
        }
        form.add(Box.createVerticalGlue());
        var scroll = new JScrollPane(form);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        surface.add(scroll, BorderLayout.CENTER);

        var feedback = new JLabel();
        var save = FlatWorkbenchControls.button("Save Policy");
        var cancel = FlatWorkbenchControls.button("Cancel");
        var drafts = new HashMap<String, PolicyDraft>();
        Runnable update = () -> {
            var selected = (FormatterPolicy.Mode) mode.getSelectedItem();
            boolean external = selected == FormatterPolicy.Mode.EXTERNAL;
            for (var component : new JComponent[] {executableLabel, command, argumentsLabel, args}) {
                component.setVisible(external);
            }
            onSave.setEnabled(selected != FormatterPolicy.Mode.DISABLED);
            hint.setText(switch (selected) {
                case LSP -> "Use the language server configured for this file type.";
                case EXTERNAL -> "Reads from stdin and writes to stdout.\nUse ${file} for the current file path.";
                case DISABLED -> "Skip formatting for this file type.";
            });
            feedback.setVisible(false);
        };
        mode.addActionListener(event -> update.run());
        Consumer<String> load = extension -> {
            var draft = drafts.computeIfAbsent(extension, this::loadPolicyDraft);
            command.setText(draft.command());
            args.setText(draft.args());
            onSave.setSelected(draft.onSave());
            mode.setSelectedItem(draft.mode());
            update.run();
        };
        language.addItemListener(event -> {
            var option = (LanguageOption) event.getItem();
            if (event.getStateChange() == ItemEvent.DESELECTED) {
                drafts.put(option.extension(), new PolicyDraft((FormatterPolicy.Mode) mode.getSelectedItem(),
                    command.getText(), args.getText(), onSave.isSelected()));
            } else {
                load.accept(option.extension());
            }
        });
        load.accept(active);
        save.addActionListener(event -> {
            var option = (LanguageOption) language.getSelectedItem();
            try {
                editor.configManager.saveFormatterPolicy(option.extension(), (FormatterPolicy.Mode) mode.getSelectedItem(),
                    command.getText(), args.getText(), onSave.isSelected());
                editor.showMessage("Saved formatter policy for " + option.label());
                dialog.dispose();
            } catch (IOException failure) {
                WorkbenchStyle.message(feedback, failure.getMessage(), "error");
                feedback.setVisible(true);
            }
        });
        cancel.addActionListener(event -> dialog.dispose());
        var buttons = new JPanel(new FlowLayout(FlowLayout.TRAILING, WorkbenchStyle.px(6), 0));
        buttons.add(cancel);
        buttons.add(save);
        var footer = new JPanel(new BorderLayout(0, WorkbenchStyle.px(8)));
        footer.add(feedback, BorderLayout.NORTH);
        footer.add(buttons);
        surface.add(footer, BorderLayout.SOUTH);
        dialog.getRootPane().setDefaultButton(save);
        editor.editorUiController.prepareDialog(dialog, 545, 420);
        dialog.pack();
        dialog.setLocationRelativeTo(editor);
        dialog.setVisible(true);
        return "Formatter policy dialog closed";
    }

    private PolicyDraft loadPolicyDraft(String extension) {
        var policy = editor.configManager.getFormatterPolicy(extension);
        String args = editor.configManager.get("formatter." + extension + ".args", "");
        return new PolicyDraft(policy.mode(), policy.command(), args, policy.formatOnSave());
    }

    private LanguageOption[] formatterLanguages(String active) {
        var extensions = new HashSet<>(editor.lspService.getBuiltinExtensions());
        extensions.addAll(List.of("bash", "cjs", "cmake", "cts", "fish", "mjs", "mts", "ps1", "psd1", "psm1",
            "sh", "sql", "text", "toml", "txt", "xml", "yaml", "yml", "zsh"));
        extensions.addAll(editor.configManager.getConfiguredFormatterExtensions());
        editor.configManager.getConfiguredLspServers().keySet().stream().map(FormatterPolicy::normalizeExtension).forEach(extensions::add);
        extensions.add(active);
        return extensions.stream().map(FormatterController::languageOption)
            .sorted(Comparator.comparing(LanguageOption::label)).toArray(LanguageOption[]::new);
    }

    private static LanguageOption languageOption(String extension) {
        if ("text".equals(extension)) return new LanguageOption(extension, "Plain text (default)");
        FileType type = FileType.detect(new File("file." + extension), "");
        String name = switch (extension) {
            case "bash" -> "Bash";
            case "fish" -> "Fish";
            case "ps1", "psm1", "psd1" -> "PowerShell";
            case "xml" -> "XML";
            case "zsh" -> "Zsh";
            default -> switch (type) {
                case C, CSS, HTML, JSON, PHP, SQL, TOML, YAML -> type.name();
                case CMAKE -> "CMake";
                case CPP -> "C++";
                case CSHARP -> "C#";
                case JAVASCRIPT -> "JavaScript";
                case TYPESCRIPT -> "TypeScript";
                case TEXT -> "Plain text";
                case UNKNOWN -> "";
                default -> Character.toUpperCase(type.getDisplayName().charAt(0)) + type.getDisplayName().substring(1);
            };
        };
        return new LanguageOption(extension, name.isEmpty() ? "." + extension : name + " (." + extension + ")");
    }

    private record ExternalFormat(Request request, String content) { }

    private void completeExternalFormat(AsyncJobService.JobSnapshot job, ExternalFormat result, Exception error) {
        if (job.getStatus() == AsyncJobService.Status.CANCELLED) { editor.showMessage("External formatting cancelled"); return; }
        if (error != null || result == null) { editor.showMessage("External formatting failed: " + (error == null ? "unknown error" : error.getMessage())); return; }
        FileBuffer buffer = result.request().buffer();
        if (buffer != editor.getCurrentBuffer() || !Objects.equals(result.request().content(), editor.writingArea.getText())) {
            editor.showMessage("External formatting became stale");
            return;
        }
        String formatted = result.content() == null ? "" : result.content();
        if (formatted.equals(result.request().content())) { editor.showMessage("No formatting changes"); return; }
        editor.paneBufferController.withSuppressedDocumentEvents(() -> buffer.setContent(formatted, true));
        editor.syncLspChange(buffer);
        editor.applySyntaxHighlighting();
        editor.refreshLineNumberPanel();
        editor.updateStatusBar();
        editor.showMessage("Applied external formatting");
    }

    private FormatterPolicy policy(FileBuffer buffer) {
        return editor.configManager.getFormatterPolicy(editor.lspController.bufferExtension(buffer));
    }

    private static JLabel addField(JPanel panel, int row, String name, Component field) {
        var label = new JLabel(name);
        label.setLabelFor(field);
        var layout = new GridBagConstraints();
        layout.gridx = 0;
        layout.gridy = row;
        layout.anchor = GridBagConstraints.WEST;
        layout.insets = new Insets(WorkbenchStyle.px(4), 0, WorkbenchStyle.px(4), WorkbenchStyle.px(8));
        panel.add(label, layout);
        layout.gridx = 1;
        layout.weightx = 1;
        layout.fill = GridBagConstraints.HORIZONTAL;
        layout.insets.right = 0;
        panel.add(field, layout);
        return label;
    }
}
