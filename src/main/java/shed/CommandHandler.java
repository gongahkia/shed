package shed;

// Command Handler Class
// Parses and executes ex-style commands (:w, :q, :e, ranged :s/:d/:! etc.)

import java.io.File;
import java.io.IOException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Supplier;

public class CommandHandler {
    private final Texteditor editor;
    private final DateTimeFormatter timeFormat;
    private final Map<String, CommandAction> commandRegistry;

    public CommandHandler(Texteditor editor) {
        this.editor = editor;
        this.timeFormat = DateTimeFormatter.ofPattern("HH:mm:ss dd/MM/yyyy");
        this.commandRegistry = new HashMap<>();
        registerCommands();
    }

    public String execute(String command) {
        if (command == null || command.isEmpty()) {
            return "No command entered";
        }

        command = command.trim();
        if (command.startsWith(":")) {
            command = command.substring(1);
        }
        if(editor.agentOwnsEditor()&&!command.equals("agent takeback"))return "Take back agent control before using editor commands.";
        editor.rememberExCommand(":" + command);

        if (command.startsWith("/")) {
            return editor.search(command.substring(1));
        }
        if (command.startsWith("?")) {
            return editor.searchBackward(command.substring(1));
        }

        try {
            RangeParseResult range = parseRange(command);
            String working = range.remaining.trim();

            if (working.startsWith("!")) {
                String shellCommand = working.substring(1).trim();
                if (range.hasRange()) {
                    return editor.filterRangeWithCommand(range.start, range.resolveEnd(editor), shellCommand);
                }
                return editor.runShellCommand(shellCommand);
            }

            if (working.startsWith("s/")) {
                return handleSubstitute(working, range);
            }
            if (working.startsWith("g/") || working.startsWith("v/")) {
                return handleGlobal(working);
            }

            String cmd;
            String args;
            int firstSpace = working.indexOf(' ');
            if (firstSpace >= 0) {
                cmd = working.substring(0, firstSpace);
                args = working.substring(firstSpace + 1).trim();
            } else {
                cmd = working;
                args = "";
            }

            boolean force = cmd.endsWith("!");
            if (force) {
                cmd = cmd.substring(0, cmd.length() - 1);
            }
            String normalizedCmd = cmd.toLowerCase(Locale.ROOT);
            String resolvedCmd = editor.resolveCommandAlias(normalizedCmd);

            if (resolvedCmd.isEmpty()) {
                return "";
            }
            if (force && ("close".equals(resolvedCmd) || "clo".equals(resolvedCmd))) {
                return "Command not recognised: " + cmd + "!";
            }

            CommandAction action = commandRegistry.get(resolvedCmd);
            if (action != null) {
                return action.execute(args, range, force);
            }

            // Check user-defined commands from ~/.shed/config.toml
            Map<String, String> userCommands = editor.getConfigManager().getUserCommands();
            if (userCommands.containsKey(resolvedCmd)) {
                String shellCmd = userCommands.get(resolvedCmd);
                if (args != null && !args.isEmpty()) shellCmd += " " + args;
                return editor.runUserCommand(resolvedCmd, shellCmd);
            }

            try {
                return editor.gotoLine(Integer.parseInt(resolvedCmd));
            } catch (NumberFormatException ignored) {
                return "Command not recognised: " + cmd;
            }
        } catch (Exception e) {
            return "Error: " + e.getMessage();
        }
    }

    private void registerCommands() {
        registerCommand((args, range, force) -> handleWrite(args.isEmpty() ? null : args, force), "w", "write");
        registerCommand((args, range, force) -> editor.documents.closeWindow(force), "q", "quit");
        registerCommand((args, range, force) -> handleWriteQuit(args.isEmpty() ? null : args, force), "wq", "x");
        registerCommand((args, range, force) -> handleEdit(args), "e", "edit");
        registerCommand((args, range, force) -> editor.nextBuffer(), "bn", "bnext");
        registerCommand((args, range, force) -> editor.prevBuffer(), "bp", "bprev");
        registerCommand((args, range, force) -> editor.documents.navigate(false), "back");
        registerCommand((args, range, force) -> editor.documents.navigate(true), "forward");
        registerCommand((args, range, force) -> editor.deleteBuffer(force), "bd", "bdelete");
        registerCommand((args, range, force) -> handleDiscard(args), "discard");
        registerCommand((args, range, force) -> handleSet(args, force), "set");
        registerCommand((args, range, force) -> handleConfig(args, force), "settings", "config");
        registerCommand((args, range, force) -> { LocalHistoryDialog.showFor(editor); return "Local history requested"; }, "localhistory");
        registerCommand((args, range, force) -> { editor.toggleOutline(); return "Outline toggled"; }, "outline-sidebar");
        registerCommand((args, range, force) -> handleKeymap(args), "keymap", "keymaps");
        registerCommand((args, range, force) -> handleCommand(args), "command");
        registerCommand((args, range, force) -> handleCommand("log"), "log", "commandlog");
        registerCommand((args, range, force) -> editor.handleSessionCommand(args), "session", "sessions");
        registerCommand((args, range, force) -> editor.handleAgentCommand(args), "agent");
        registerCommand((args, range, force) -> editor.handleWorkspaceProfileCommand(args), "workspace", "ws");
        registerCommand((args, range, force) -> editor.showPerfReport(args), "perf");
        registerCommand((args, range, force) -> handleApp(args), "app");
        registerCommand((args, range, force) -> handleApp("about"), "version", "about", "buildinfo");
        registerCommand((args, range, force) -> editor.runDropCommand(args), "drop");
        registerCommand((args, range, force) -> editor.handleTaskCommand(args), "task");
        registerCommand((args, range, force) -> editor.handleTestCommand(args), "test");
        registerCommand((args, range, force) -> editor.handleCoverageCommand(args), "coverage", "cov");
        registerCommand((args, range, force) -> editor.handleToolchainCommand(args), "toolchain", "toolchains");
        registerCommand((args, range, force) -> editor.handleTreeCommand(args), "tree");
        registerCommand((args, range, force) -> editor.handleGitCommand(args), "git");
        registerCommand((args, range, force) -> editor.handleScmCommand(args), "scm");
        registerCommand((args, range, force) -> editor.handleNotebookCommand(args), "notebook", "nb");
        registerCommand((args, range, force) -> editor.handleContainerCommand(args), "container", "devcontainer", "dev-container");
        registerCommand((args, range, force) -> editor.handleDockerCommand(args), "docker", "containers");
        registerCommand((args, range, force) -> editor.handleComposeCommand(args), "compose", "docker-compose");
        registerCommand((args, range, force) -> editor.handleDatabaseCommand(args), "database", "db");
        registerCommand((args, range, force) -> editor.handleRemoteWorkspaceCommand(args), "remote", "remotes");
        registerCommand((args, range, force) -> editor.handleGitHubCommand(args), "github", "gh");
        registerCommand((args, range, force) -> editor.handleUpdateCommand(args), "update", "updates");
        registerCommand((args, range, force) -> handleHelp(args), "help", "h");
        registerCommand((args, range, force) -> editor.recoveryController.openDeferredRecovery(), "recover");
        registerCommand((args, range, force) -> handleWordCount(), "wc", "wordcount");
        registerCommand((args, range, force) -> editor.showRecentFiles(), "recent");
        registerCommand((args, range, force) -> handleDelete(range), "d", "delete");
        registerCommand((args, range, force) -> handleOpen(args), "open");
        registerCommand((args, range, force) -> editor.showFileFinder(), "files");
        registerCommand((args, range, force) -> editor.showFolderFinder(), "folder", "folders");
        registerCommand((args, range, force) -> editor.showBufferFinder(), "buffers", "buf");
        registerCommand((args, range, force) -> editor.documents.split(false), "split", "sp", "s");
        registerCommand((args, range, force) -> editor.documents.split(true), "vsplit", "vsp", "vs");
        registerCommand((args, range, force) -> editor.closeActiveWindow(), "close", "clo");
        registerCommand((args, range, force) -> handleWindow(args), "window", "win");
        registerCommand((args, range, force) -> handleZoom(args), "zoom", "uizoom");
        registerCommand((args, range, force) -> editor.showGrepFinder(args), "grep", "rg");
        registerCommand((args, range, force) -> editor.paletteController.promptWorkspaceSearch(), "findinfiles");
        registerCommand((args, range, force) -> {
            editor.inputController.performMenuAction(PlainKeymap.Action.FIND);
            return "";
        }, "find");
        registerCommand((args, range, force) -> {
            editor.inputController.performMenuAction(PlainKeymap.Action.REPLACE);
            return "";
        }, "replace");
        registerCommand((args, range, force) -> {
            editor.inputController.performMenuAction(PlainKeymap.Action.GO_TO_LINE);
            return "";
        }, "gotoline");
        registerCommand((args, range, force) -> handleTools(args), "tools");
        registerCommand((args, range, force) -> handleProject(args), "project");
        registerCommand((args, range, force) -> editor.handleProjectReplace(args), "projectreplace", "preplace");
        registerCommand((args, range, force) -> handleQuickfix(args), "quickfix", "qf");
        registerCommand((args, range, force) -> handleQuickfix("open"), "copen");
        registerCommand((args, range, force) -> handleQuickfix("close"), "cclose");
        registerCommand((args, range, force) -> handleQuickfix("next"), "cnext", "cn");
        registerCommand((args, range, force) -> handleQuickfix("previous"), "cprev", "cp");
        registerCommand((args, range, force) -> handleQuickfix("first"), "cfirst");
        registerCommand((args, range, force) -> handleQuickfix("last"), "clast");
        registerCommand((args, range, force) -> handleQuickfix("current " + args), "cc");
        registerCommand((args, range, force) -> editor.handleLspCommand(args), "lsp");
        registerCommand((args, range, force) -> editor.handleLspCommand("manage"),
            "languageservices", "language-services", "lspmanage");
        registerCommand((args, range, force) -> handleFormat(args), "format", "fmt");
        registerCommand((args, range, force) -> handleFormat("policy"), "formatter", "formatpolicy");
        registerCommand((args, range, force) -> editor.handleDebugCommand(args), "debug", "dap");
        registerCommand((args, range, force) -> editor.lspGoToDefinition(), "definition");
        registerCommand((args, range, force) -> editor.lspGoToTypeDefinition(), "typedefinition", "typedef");
        registerCommand((args, range, force) -> editor.lspGoToImplementation(), "implementation", "impl");
        registerCommand((args, range, force) -> editor.lspDocumentHighlights(args), "highlights", "documenthighlights");
        registerCommand((args, range, force) -> editor.lspHover(), "hover");
        registerCommand((args, range, force) -> editor.lspReferences(), "references");
        registerCommand((args, range, force) -> handleDiagnostic(args), "diagnostic");
        registerCommand((args, range, force) -> handleDiagnostic("show"), "diagnostics", "diag", "ldiag");
        registerCommand((args, range, force) -> editor.handleProblemsCommand(args), "problems", "problem");
        registerCommand((args, range, force) -> handleDiagnostic("next"), "dnext", "dn");
        registerCommand((args, range, force) -> handleDiagnostic("previous"), "dprev", "dp");
        registerCommand((args, range, force) -> handleDocument(args), "document");
        registerCommand((args, range, force) -> handleDocument("symbols " + args), "symbols", "sym");
        registerCommand((args, range, force) -> handleRegister(args), "register");
        registerCommand((args, range, force) -> handleRegister("list"), "registers", "reg");
        registerCommand((args, range, force) -> handleYank(args), "yank");
        registerCommand((args, range, force) -> handleYank("ring"), "yankring", "pastepicker", "yr");
        registerCommand((args, range, force) -> handleMark(args), "mark");
        registerCommand((args, range, force) -> handleMark("list"), "marks");
        registerCommand((args, range, force) -> handleTheme(args), "theme");
        registerCommand((args, range, force) -> handleTheme("list"), "themes");
        registerCommand((args, range, force) -> editor.sessionConfigController.handleDensityCommand(args), "density");
        registerCommand((args, range, force) -> handleToggle(args, "zen", editor::toggleZenMode), "zen");
        registerCommand((args, range, force) -> handleToggle(args, "goyo", editor::toggleGoyoMode), "goyo");
        registerCommand((args, range, force) -> editor.focusModeController.handleFocusCommand(args), "focus");
        registerCommand((args, range, force) -> editor.focusModeController.handleCenterCommand(args), "center");
        registerCommand((args, range, force) -> handleToggle(args, "limelight", editor::toggleLimelight), "limelight");
        registerCommand((args, range, force) -> handleToggle(args, "minimap", editor::toggleMinimap), "minimap");
        registerCommand((args, range, force) -> handleNormal(args, range), "normal", "norm");
        registerCommand((args, range, force) -> handleConfig("reload", force), "reload", "source");
        registerCommand((args, range, force) -> editor.cleanShedDataFiles(), "clean", "shedclean");
        registerCommand((args, range, force) -> handleSearch(args), "search");
        registerCommand((args, range, force) -> handleSearch("highlights clear"), "noh", "nohlsearch");
        registerCommand((args, range, force) -> editor.showCommandPalette(), "palette", "commands");
        registerCommand((args, range, force) -> handleUndo(args), "undo");
        registerCommand((args, range, force) -> handleUndo("history"), "undolist", "undotree");
        registerCommand((args, range, force) -> editor.writeAll(), "wa", "wall");
        registerCommand((args, range, force) -> editor.quitAll(force), "qa", "qall");
        registerCommand((args, range, force) -> editor.writeAllAndQuit(force), "wqa", "wqall", "xa", "xall");

        // Markdown / orgmode commands
        registerCommand((args, range, force) -> handleDocument("toc"), "toc");
        registerCommand((args, range, force) -> handleDocument("outline"), "outline");
        registerCommand((args, range, force) -> handleMarkdown(args), "markdown", "md");
        registerCommand((args, range, force) -> handleMarkdown("preview"), "markdownpreview", "mdpreview");
        registerCommand((args, range, force) -> handleMarkdown("checkbox toggle"), "toggle", "checkbox");
        registerCommand((args, range, force) -> handleTableCommand(args), "table");
        registerCommand((args, range, force) -> editor.insertLink(), "link");
        registerCommand((args, range, force) -> editor.insertImage(), "img", "image");
        registerCommand((args, range, force) -> {
            String operation = args == null ? "" : args.trim().toLowerCase(Locale.ROOT);
            return operation.equals("open") || operation.equals("edit") ? editor.openSnippetsBuffer() : editor.listSnippets();
        }, "snippets", "snippet");
        registerCommand((args, range, force) -> handleBrackets(args), "bracket");
        registerCommand((args, range, force) -> handleBrackets("colors toggle"), "bracketcolor", "bracketcolors");
        registerCommand((args, range, force) -> handleTerminal(args), "term", "terminal");
        registerCommand((args, range, force) -> handleConceal(args), "conceal", "conceallevel");

    }

    private void registerCommand(CommandAction action, String... names) {
        for (String name : names) {
            if (name != null && !name.isEmpty()) {
                commandRegistry.put(name, action);
            }
        }
    }

    public List<String> getCommandNames() {
        List<String> names = new ArrayList<>(commandRegistry.keySet());
        Collections.sort(names);
        return names;
    }

    private String handleWrite(String targetPath, boolean force) {
        String refusal = overwriteRefusal(targetPath, force);
        return refusal != null ? refusal : editor.documents.save(targetPath, false, false);
    }

    private String handleWriteQuit(String targetPath, boolean force) {
        String refusal = overwriteRefusal(targetPath, force);
        return refusal != null ? refusal : editor.documents.save(targetPath, true, force);
    }

    /** Like Save As, writing to another existing file asks first; the ! form keeps Vim's explicit override. */
    private String overwriteRefusal(String targetPath, boolean force) {
        if (force || targetPath == null || targetPath.isBlank()) return null;
        File target = new File(targetPath).getAbsoluteFile();
        if (!target.isFile()) return null;
        FileBuffer current = editor.getCurrentBuffer();
        File currentFile = current == null ? null : current.getFile();
        if (currentFile != null && target.toPath().normalize().equals(currentFile.toPath().toAbsolutePath().normalize())) return null;
        if (java.awt.GraphicsEnvironment.isHeadless()) return "Not saved: " + target.getName() + " already exists; use :w! to replace it";
        return FileConfirmationDialog.overwrite(editor, target) ? null : "Not saved: " + target.getName() + " already exists";
    }

    private String handleDiscard(String target) {
        String selection = target == null ? "" : target.trim().toLowerCase(Locale.ROOT);
        return switch (selection) {
            case "", "buffer", "current", "current buffer" -> editor.deleteBuffer(true);
            case "window", "current window" -> editor.requestCloseActiveWindow(true);
            case "all" -> editor.quitAll(true);
            default -> "Usage: :discard [current buffer|current window|all]";
        };
    }

    private String handleEdit(String filename) {
        if (filename == null || filename.isEmpty()) {
            return "Error: :e requires filename argument";
        }
        editor.openFileAsync(new File(filename));
        return "Opening: " + filename;
    }

    private String handleOpen(String target) {
        String selection = target == null ? "" : target.trim().toLowerCase(Locale.ROOT);
        if (selection.isEmpty() || "file".equals(selection)) {
            editor.openFileChooser();
            return "Open file dialog shown";
        }
        if ("folder".equals(selection)) {
            return editor.openFolder();
        }
        return "Usage: :open [file|folder]";
    }

    private String handleWindow(String argument) {
        CommandOperation command = CommandOperation.parse(argument);
        String operation = command.name();
        return switch (operation) {
            case "next", "cycle" -> editor.cycleWindowFocus();
            case "previous", "prev" -> editor.cycleWindowFocus(-1);
            case "left" -> editor.focusWindowDirection(-1, 0);
            case "right" -> editor.focusWindowDirection(1, 0);
            case "up", "above" -> editor.focusWindowDirection(0, -1);
            case "down", "below" -> editor.focusWindowDirection(0, 1);
            case "equalize", "balance" -> editor.equalizeWindows();
            case "grow", "+" -> resizeWindow(command.argument(), 1);
            case "shrink", "-" -> resizeWindow(command.argument(), -1);
            default -> "Usage: :window next|previous|left|right|up|down|equalize|grow [percent]|shrink [percent]";
        };
    }

    private String handleZoom(String argument) {
        CommandOperation command = CommandOperation.parse(argument);
        String operation = command.name();
        return switch (operation) {
            case "in", "+" -> adjustUiZoom(command.argument(), 1);
            case "out", "-" -> adjustUiZoom(command.argument(), -1);
            case "reset", "default", "0" -> editor.resetUiZoom();
            default -> "Usage: :zoom in [percent]|out [percent]|reset";
        };
    }

    private String handleTools(String argument) {
        switch (argument.trim().toLowerCase(java.util.Locale.ROOT)) {
            case "hide" -> {
                editor.hideToolWindow();
                editor.requestActivePaneFocus();
            }
            case "reattach" -> {
                if (editor.toolWindowHost != null) editor.toolWindowHost.reattachAll();
            }
            case "results" -> {
                editor.showToolWindow(ToolWindowHost.Tab.QUICKFIX);
                if (editor.toolWindowHost != null) editor.toolWindowHost.focus(ToolWindowHost.Tab.QUICKFIX);
            }
            default -> { return "Usage: :tools hide|reattach|results"; }
        }
        return "";
    }

    private String handleQuickfix(String argument) {
        CommandOperation command = CommandOperation.parse(argument);
        return switch (command.name()) {
            case "open" -> editor.openQuickfixList();
            case "close" -> editor.closeQuickfixList();
            case "next" -> editor.quickfixNext();
            case "previous", "prev" -> editor.quickfixPrev();
            case "first" -> editor.quickfixFirst();
            case "last" -> editor.quickfixLast();
            case "current" -> editor.quickfixCurrent(command.argument());
            default -> "Usage: :quickfix open|close|next|previous|first|last|current [index]";
        };
    }

    private String handleDiagnostic(String argument) {
        CommandOperation command = CommandOperation.parse(argument);
        return switch (command.name()) {
            case "show" -> editor.showDiagnostics();
            case "next" -> editor.diagnosticsNext();
            case "previous", "prev" -> editor.diagnosticsPrev();
            default -> "Usage: :diagnostic show|next|previous";
        };
    }

    private String handleCommand(String argument) {
        return "log".equalsIgnoreCase(argument == null ? "" : argument.trim())
            ? editor.openCommandLogBuffer()
            : "Usage: :command log";
    }

    private String handleApp(String argument) {
        String operation = argument == null ? "" : argument.trim();
        return operation.isEmpty() || "about".equalsIgnoreCase(operation)
            ? editor.showAbout()
            : "Usage: :app about";
    }

    private String handleHelp(String argument) {
        String topic = argument == null ? "" : argument.trim();
        editor.showHelp("open".equalsIgnoreCase(topic) ? "" : topic);
        return "Showing help";
    }

    private String handleProject(String argument) {
        CommandOperation command = CommandOperation.parse(argument);
        if (!"replace".equals(command.name())) return "Usage: :project replace [settings]";
        return editor.handleProjectReplace(command.argument());
    }

    private String handleFormat(String argument) {
        String operation = argument == null ? "" : argument.trim();
        if (operation.isEmpty() || "current".equalsIgnoreCase(operation)) return editor.formatCurrentBuffer();
        if ("policy".equalsIgnoreCase(operation)) return editor.showFormatterPolicy();
        return "Usage: :format current|policy";
    }

    private String handleTheme(String argument) {
        String operation = argument == null ? "" : argument.trim();
        if (operation.isEmpty() || "list".equalsIgnoreCase(operation) || "gallery".equalsIgnoreCase(operation)) {
            return editor.showThemes();
        }
        return editor.setThemeFromCommand(operation);
    }

    private String handleToggle(String argument, String feature, Supplier<String> toggle) {
        String operation = argument == null ? "" : argument.trim();
        return operation.isEmpty() || "toggle".equalsIgnoreCase(operation)
            ? toggle.get()
            : "Usage: :" + feature + " toggle";
    }

    private String handleUndo(String argument) {
        String operation = argument == null ? "" : argument.trim();
        return operation.isEmpty() || "history".equalsIgnoreCase(operation)
            ? editor.showUndoHistory()
            : "Usage: :undo history";
    }

    private String handleSearch(String argument) {
        return "highlights clear".equalsIgnoreCase(argument == null ? "" : argument.trim())
            ? editor.clearSearchHighlights()
            : "Usage: :search highlights clear";
    }

    private String handleDocument(String argument) {
        CommandOperation command = CommandOperation.parse(argument);
        return switch (command.name()) {
            case "toc" -> command.argument().isEmpty() ? editor.showTableOfContents() : "Usage: :document toc";
            case "outline" -> command.argument().isEmpty() ? editor.showOutline() : "Usage: :document outline";
            case "symbols" -> editor.showSymbols(command.argument());
            case "wordcount" -> command.argument().isEmpty() ? handleWordCount() : "Usage: :document wordcount";
            default -> "Usage: :document toc|outline|symbols|wordcount";
        };
    }

    private String handleRegister(String argument) {
        String operation = argument == null ? "" : argument.trim();
        return operation.isEmpty() || "list".equalsIgnoreCase(operation)
            ? editor.showRegisters()
            : "Usage: :register list";
    }

    private String handleYank(String argument) {
        String operation = argument == null ? "" : argument.trim();
        return "ring".equalsIgnoreCase(operation) ? editor.showYankRingPicker() : "Usage: :yank ring";
    }

    private String handleMark(String argument) {
        String operation = argument == null ? "" : argument.trim();
        return operation.isEmpty() || "list".equalsIgnoreCase(operation)
            ? editor.showMarks()
            : "Usage: :mark list";
    }

    private String handleMarkdown(String argument) {
        CommandOperation command = CommandOperation.parse(argument);
        return switch (command.name()) {
            case "preview", "close", "refresh" -> command.argument().isEmpty()
                ? editor.handleMarkdownPreview(command.name()) : "Usage: :markdown preview|close|refresh";
            case "toc" -> command.argument().isEmpty()
                ? editor.showTableOfContents() : "Usage: :markdown toc";
            case "outline" -> command.argument().isEmpty()
                ? editor.showOutline() : "Usage: :markdown outline";
            case "heading" -> switch (command.argument().toLowerCase(java.util.Locale.ROOT)) {
                case "promote" -> editor.markdownHeadingShift(false);
                case "demote" -> editor.markdownHeadingShift(true);
                case "promote-subtree" -> editor.markdownSubtreeShift(false);
                case "demote-subtree" -> editor.markdownSubtreeShift(true);
                default -> "Usage: :markdown heading promote|demote|promote-subtree|demote-subtree";
            };
            case "checkbox" -> "toggle".equalsIgnoreCase(command.argument())
                ? editor.toggleCheckbox() : "Usage: :markdown checkbox toggle";
            case "table" -> "insert".equalsIgnoreCase(command.argument())
                ? handleTableCommand("") : "Usage: :markdown table insert";
            case "link" -> switch (command.argument().toLowerCase(java.util.Locale.ROOT)) {
                case "insert" -> editor.insertLink(); case "follow" -> editor.goToMarkdownLink();
                default -> "Usage: :markdown link insert|follow";
            };
            case "outgoing", "backlinks" -> command.argument().isEmpty()
                ? editor.showMarkdownLinks(command.name().equals("backlinks")) : "Usage: :markdown outgoing|backlinks";
            case "image" -> "insert".equalsIgnoreCase(command.argument())
                ? editor.insertImage() : "Usage: :markdown image insert";
            default -> "Usage: :markdown preview|close|refresh|toc|outline|heading promote|heading demote|heading promote-subtree|heading demote-subtree|outgoing|backlinks|checkbox toggle|table insert|link insert|link follow|image insert";
        };
    }

    private String handleBrackets(String argument) {
        return "colors toggle".equalsIgnoreCase(argument == null ? "" : argument.trim())
            ? editor.toggleBracketColors()
            : "Usage: :bracket colors toggle";
    }

    private String handleTerminal(String argument) {
        String operation = argument == null ? "" : argument.trim();
        return operation.isEmpty() || "open".equalsIgnoreCase(operation)
            ? editor.handleTerminalCommand("")
            : editor.handleTerminalCommand(argument);
    }

    private String resizeWindow(String percentageArgument, int direction) {
        Double percentage = parsePercentage(percentageArgument, 5.0);
        if (percentage == null) {
            return "Usage: :window " + (direction < 0 ? "shrink" : "grow") + " [positive percent]";
        }
        return editor.resizeActiveWindow(direction * percentage / 100.0);
    }

    private String adjustUiZoom(String percentageArgument, int direction) {
        Double percentage = parsePercentage(percentageArgument, 10.0);
        if (percentage == null) {
            return "Usage: :zoom " + (direction < 0 ? "out" : "in") + " [positive percent]";
        }
        return editor.adjustUiZoom(direction, percentage);
    }

    private static Double parsePercentage(String value, double defaultValue) {
        String normalized = value == null ? "" : value.trim();
        if (normalized.isEmpty()) {
            return defaultValue;
        }
        if ("default".equalsIgnoreCase(normalized)) {
            return defaultValue;
        }
        if (normalized.endsWith("%")) {
            normalized = normalized.substring(0, normalized.length() - 1).trim();
        }
        try {
            double percentage = Double.parseDouble(normalized);
            return Double.isFinite(percentage) && percentage > 0.0 ? percentage : null;
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private record CommandOperation(String name, String argument) {
        static CommandOperation parse(String value) {
            String normalized = value == null ? "" : value.trim();
            int split = normalized.indexOf(' ');
            if (split < 0) {
                return new CommandOperation(normalized.toLowerCase(Locale.ROOT), "");
            }
            return new CommandOperation(normalized.substring(0, split).toLowerCase(Locale.ROOT), normalized.substring(split + 1).trim());
        }
    }

    private String handleSet(String option, boolean persist) {
        if (option == null || option.isEmpty()) {
            return "Error: :set requires argument";
        }

        if (persist) {
            int separator = option.indexOf('=');
            if (separator <= 0) {
                return "Persistent set requires key=value (example: :set! limelight.coefficient=0.5)";
            }
            String key = option.substring(0, separator).trim();
            String value = option.substring(separator + 1).trim();
            return editor.setConfigOptionPersistent(key, value);
        }

        if (option.equals("nu") || option.equals("number")) {
            editor.toggleLineNumbers(true);
            return "Line numbers enabled";
        }
        if (option.equals("nonu") || option.equals("nonumber")) {
            editor.toggleLineNumbers(false);
            return "Line numbers disabled";
        }
        if (option.equals("rnu") || option.equals("relativenumber")) {
            editor.setLineNumberMode(LineNumberMode.RELATIVE);
            return "Relative line numbers enabled";
        }
        if (option.equals("nornu") || option.equals("norelativenumber")) {
            editor.setLineNumberMode(LineNumberMode.ABSOLUTE);
            return "Relative line numbers disabled";
        }
        if (option.equals("list")) {
            editor.setConfigOption("list", "true");
            return "Whitespace visualization enabled";
        }
        if (option.equals("nolist")) {
            editor.setConfigOption("list", "false");
            return "Whitespace visualization disabled";
        }
        if (option.equals("wrap")) {
            editor.setWrap(true);
            return "Line wrapping enabled";
        }
        if (option.equals("nowrap")) {
            editor.setWrap(false);
            return "Line wrapping disabled";
        }
        if (option.equals("hls") || option.equals("hlsearch")) {
            editor.setHighlightSearch(true);
            return "Search highlighting enabled";
        }
        if (option.equals("nohls") || option.equals("nohlsearch")) {
            editor.setHighlightSearch(false);
            return "Search highlighting disabled";
        }
        if (option.equals("ai") || option.equals("autoindent")) {
            editor.setAutoIndent(true);
            return "Auto-indent enabled";
        }
        if (option.equals("noai") || option.equals("noautoindent")) {
            editor.setAutoIndent(false);
            return "Auto-indent disabled";
        }
        if (option.equals("et") || option.equals("expandtab")) {
            editor.setExpandTab(true);
            return "Expand tab enabled";
        }
        if (option.equals("noet") || option.equals("noexpandtab")) {
            editor.setExpandTab(false);
            return "Expand tab disabled";
        }
        if (option.equals("cul") || option.equals("cursorline")) {
            editor.setShowCurrentLine(true);
            return "Current line highlight enabled";
        }
        if (option.equals("nocul") || option.equals("nocursorline")) {
            editor.setShowCurrentLine(false);
            return "Current line highlight disabled";
        }
        if (option.startsWith("tabstop=") || option.startsWith("ts=")) {
            return editor.setTabSizeFromCommand(option.substring(option.indexOf('=') + 1));
        }
        if (option.startsWith("line.numbers=")) {
            return editor.setLineNumberMode(option.substring(option.indexOf('=') + 1));
        }
        if (option.equals("theme")) {
            return "Current theme: " + editor.getCurrentThemeName();
        }
        if (option.startsWith("theme=")) {
            return editor.setThemeFromCommand(option.substring(option.indexOf('=') + 1).trim());
        }
        if (option.startsWith("colorscheme=")) {
            return editor.setThemeFromCommand(option.substring(option.indexOf('=') + 1).trim());
        }
        if (option.startsWith("theme ")) {
            return editor.setThemeFromCommand(option.substring("theme ".length()).trim());
        }
        if (option.startsWith("colorscheme ")) {
            return editor.setThemeFromCommand(option.substring("colorscheme ".length()).trim());
        }
        if (option.startsWith("conceallevel=")) {
            try {
                int level = Integer.parseInt(option.substring("conceallevel=".length()).trim());
                return editor.setConcealLevel(level);
            } catch (NumberFormatException e) {
                return "Invalid conceal level";
            }
        }
        if (option.equals("bracketcolor") || option.equals("bracketcolors")) {
            return editor.toggleBracketColors();
        }
        if (option.equals("autopairs")) {
            editor.setConfigOption("auto.pairs", "true");
            return "Auto-pairs enabled";
        }
        if (option.equals("noautopairs")) {
            editor.setConfigOption("auto.pairs", "false");
            return "Auto-pairs disabled";
        }
        if (option.startsWith("textwidth=") || option.startsWith("tw=")) {
            return editor.setConfigOption("textwidth", option.substring(option.indexOf('=') + 1).trim());
        }
        if (option.startsWith("scrolloff=") || option.startsWith("so=")) {
            return editor.setConfigOption("scrolloff", option.substring(option.indexOf('=') + 1).trim());
        }
        int separator = option.indexOf('=');
        if (separator > 0) {
            String key = option.substring(0, separator).trim();
            String value = option.substring(separator + 1).trim();
            return editor.setConfigOption(key, value);
        }
        return "Unknown option: " + option;
    }

    private String handleConfig(String args, boolean force) {
        if (args == null || args.isBlank()) {
            return editor.showSettingsInspector();
        }
        String trimmed = args.trim().toLowerCase(Locale.ROOT);
        if ("file".equals(trimmed) || "toml".equals(trimmed) || "text".equals(trimmed)) {
            return editor.openSettingsBuffer();
        }
        if ("save".equals(trimmed) || "write".equals(trimmed)) {
            return editor.saveConfigToDisk();
        }
        if ("heal".equals(trimmed)) {
            return editor.persistSuggestedConfigRepairs();
        }
        if ("status".equals(trimmed)) {
            return editor.showConfigLoadStatus();
        }
        if ("reload".equals(trimmed)) {
            return editor.reloadConfigFromDisk();
        }
        if ("defaults".equals(trimmed)) {
            return editor.materializeDefaultConfig(force);
        }
        if ("inspector".equals(trimmed) || "ui".equals(trimmed)) {
            return editor.showSettingsInspector();
        }
        if ("reference".equals(trimmed)) {
            return editor.showTypedSettingsReference();
        }
        if (trimmed.startsWith("reset ")) {
            return editor.resetConfigOptionPersistent(args.substring("reset".length()).trim());
        }
        return "Usage: :config[!] [file|save|heal|status|reload|defaults|inspector|reference|reset <key>]";
    }

    private String handleKeymap(String args) {
        String value = args == null ? "" : args.trim();
        if (value.isEmpty() || value.equalsIgnoreCase("inspector")) {
            return editor.showKeymapInspector();
        }
        if (value.equalsIgnoreCase("list")) {
            return editor.showEffectiveKeybindings("");
        }
        if (value.regionMatches(true, 0, "list ", 0, 5)) {
            return editor.showEffectiveKeybindings(value.substring(5).trim());
        }
        if (value.regionMatches(true, 0, "reset ", 0, 6)) {
            String[] parts = value.substring(6).trim().split("\\s+", 2);
            return parts.length == 2 ? editor.resetKeybindingPersistent(parts[0], parts[1]) : "Usage: :keymap reset <scope> <lhs>";
        }
        if (value.regionMatches(true, 0, "set ", 0, 4)) {
            String remaining = value.substring(4).trim();
            int firstSpace = remaining.indexOf(' ');
            int equals = remaining.indexOf('=');
            if (firstSpace <= 0 || equals <= firstSpace + 1) {
                return "Usage: :keymap set <scope> <lhs>=<rhs>";
            }
            return editor.setKeybindingPersistent(remaining.substring(0, firstSpace), remaining.substring(firstSpace + 1, equals), remaining.substring(equals + 1));
        }
        return "Usage: :keymap [inspector|list [query]|set <scope> <lhs>=<rhs>|reset <scope> <lhs>]";
    }

    private String handleWordCount() {
        String text = editor.getTextArea().getText();
        int lines = text.isEmpty() ? 0 : text.split("\n", -1).length;
        int words = text.isBlank() ? 0 : text.trim().split("\\s+").length;
        int chars = text.length();
        return lines + " lines, " + words + " words, " + chars + " characters";
    }

    private String handleDelete(RangeParseResult range) {
        if (!range.hasRange()) {
            int line = editor.getCurrentLineNumber();
            return editor.deleteLineRange(line, line);
        }
        return editor.deleteLineRange(range.start, range.resolveEnd(editor));
    }

    private String handleTableCommand(String args) {
        if (args == null || args.isEmpty()) {
            return editor.insertTableTemplate("3x2");
        }
        String sub = args.trim().toLowerCase(Locale.ROOT);
        if (sub.startsWith("align")) {
            return editor.alignMarkdownTable();
        } else if (sub.startsWith("sort")) {
            String sortArgs = args.trim().length() > 4 ? args.trim().substring(4).trim() : "";
            return editor.sortMarkdownTable(sortArgs);
        } else if (sub.startsWith("insert-col") || sub.startsWith("insertcol") || sub.startsWith("addcol")) {
            return editor.insertTableColumn(args.contains(" ") ? args.substring(args.indexOf(' ') + 1).trim() : "");
        } else if (sub.startsWith("delete-col") || sub.startsWith("deletecol") || sub.startsWith("delcol")) {
            return editor.deleteTableColumn(args.contains(" ") ? args.substring(args.indexOf(' ') + 1).trim() : "");
        } else if (sub.matches("\\d+[xX]\\d+")) {
            return editor.insertTableTemplate(sub);
        } else {
            return "Unknown table subcommand: " + args + " (try: align, sort, insert-col, delete-col, NxM)";
        }
    }

    private String handleConceal(String args) {
        if (args == null || args.isEmpty()) {
            return "Usage: :conceal 0|1|2";
        }
        try {
            int level = Integer.parseInt(args.trim());
            return editor.setConcealLevel(level);
        } catch (NumberFormatException e) {
            return "Invalid conceal level: " + args;
        }
    }

    private String handleNormal(String keys, RangeParseResult range) {
        int currentLine = editor.getCurrentLineNumber();
        int start = range.hasRange() ? range.start : currentLine;
        int end = range.hasRange() ? range.resolveEnd(editor) : currentLine;
        return editor.executeNormalKeys(keys, start, end);
    }

    private String handleGlobal(String command) {
        boolean invert = command.startsWith("v/");
        String rest = command.substring(2); // skip "g/" or "v/"
        int slashIdx = rest.indexOf('/');
        if (slashIdx < 0) return "Error: :g/pattern/command syntax required";
        String pattern = rest.substring(0, slashIdx);
        String subCommand = rest.substring(slashIdx + 1).trim();
        if (pattern.isEmpty()) return "Error: empty pattern";
        if (subCommand.isEmpty()) return "Error: empty command";
        java.util.regex.Pattern compiled;
        try { compiled = java.util.regex.Pattern.compile(pattern); }
        catch (java.util.regex.PatternSyntaxException e) { return "Error: invalid regex: " + e.getMessage(); }
        javax.swing.JTextArea area = editor.getTextArea();
        // collect matching line numbers first, then execute bottom-to-top
        String text = area.getText();
        String[] lines = text.split("\n", -1);
        List<Integer> matchingLines = new java.util.ArrayList<>();
        for (int i = 0; i < lines.length; i++) {
            boolean matches = compiled.matcher(lines[i]).find();
            if (matches != invert) matchingLines.add(i);
        }
        int matchCount = matchingLines.size();
        // execute bottom-to-top so deletions don't shift unprocessed lines
        for (int idx = matchingLines.size() - 1; idx >= 0; idx--) {
            int lineNum = matchingLines.get(idx);
            // re-check bounds since prior commands may have changed line count
            if (lineNum >= area.getLineCount()) continue;
            editor.gotoLine(lineNum + 1);
            execute(":" + subCommand);
        }
        return matchCount + " line" + (matchCount == 1 ? "" : "s") + " matched";
    }

    private String handleSubstitute(String command, RangeParseResult range) {
        SubstituteCommand parsed = parseSubstitute(command);
        if (parsed == null) {
            return "Error: Invalid substitute syntax";
        }

        if (range.hasRange()) {
            return editor.substituteRange(parsed.searchPattern, parsed.replacement, range.start, range.resolveEnd(editor), parsed.replaceAll);
        }
        return editor.substitute(parsed.searchPattern, parsed.replacement, false, parsed.replaceAll);
    }

    private SubstituteCommand parseSubstitute(String command) {
        if (!command.startsWith("s/")) {
            return null;
        }

        String[] parts = command.substring(2).split("/", -1);
        if (parts.length < 2 || parts.length > 3) {
            return null;
        }

        String searchPattern = parts[0];
        String replacement = parts[1];
        String flags = parts.length == 3 ? parts[2] : "";
        if (searchPattern.isEmpty()) {
            return null;
        }
        if (!flags.isEmpty() && !"g".equals(flags)) {
            return null;
        }
        return new SubstituteCommand(searchPattern, replacement, "g".equals(flags));
    }

    private RangeParseResult parseRange(String input) {
        if (input.startsWith("%")) {
            return new RangeParseResult(1, Integer.MAX_VALUE, input.substring(1), true);
        }

        int index = 0;
        while (index < input.length()) {
            char c = input.charAt(index);
            if (Character.isDigit(c) || c == ',') {
                index++;
            } else {
                break;
            }
        }

        if (index == 0 || index >= input.length()) {
            return new RangeParseResult(0, 0, input, false);
        }

        String rangePart = input.substring(0, index);
        String[] parts = rangePart.split(",", -1);
        try {
            if (parts.length == 1) {
                int line = Integer.parseInt(parts[0]);
                return new RangeParseResult(line, line, input.substring(index), true);
            }
            if (parts.length == 2) {
                int start = Integer.parseInt(parts[0]);
                int end = Integer.parseInt(parts[1]);
                return new RangeParseResult(start, end, input.substring(index), true);
            }
        } catch (NumberFormatException ignored) {
        }

        return new RangeParseResult(0, 0, input, false);
    }

    private static class RangeParseResult {
        private final int start;
        private final int end;
        private final String remaining;
        private final boolean present;

        private RangeParseResult(int start, int end, String remaining, boolean present) {
            this.start = start;
            this.end = end;
            this.remaining = remaining;
            this.present = present;
        }

        private boolean hasRange() {
            return present;
        }

        private int resolveEnd(Texteditor editor) {
            if (end == Integer.MAX_VALUE) {
                return editor.getTextArea().getLineCount();
            }
            return end;
        }
    }

    private static class SubstituteCommand {
        private final String searchPattern;
        private final String replacement;
        private final boolean replaceAll;

        private SubstituteCommand(String searchPattern, String replacement, boolean replaceAll) {
            this.searchPattern = searchPattern;
            this.replacement = replacement;
            this.replaceAll = replaceAll;
        }
    }

    @FunctionalInterface
    private interface CommandAction {
        String execute(String args, RangeParseResult range, boolean force);
    }
}
