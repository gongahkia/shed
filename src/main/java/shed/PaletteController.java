package shed;

import javax.swing.*;
import javax.swing.text.BadLocationException;
import java.awt.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import java.util.List;

final class PaletteController {
    private static final int PALETTE_RESULT_LIMIT = 200;
    private record PaletteAction(String label, String command, String description) { }
    private record PaletteSelection(String value, String query) { }

    /*
     * Keep surface actions separate from raw Ex commands. A top-level command such as
     * :git is searchable, but it cannot communicate or invoke its graphical sub-surfaces.
     */
    private static final List<PaletteAction> SURFACE_ACTIONS = actions(
        action("Open File", "open file", "Choose and open a local file."),
        action("Open Folder", "open folder", "Choose a local folder, activate it as the workspace, and show its file tree."),
        action("Toggle File Tree", "tree toggle", "Open or close the workspace file tree."),
        action("File Finder", "files", "Open the project file finder."),
        action("Local File History", "localhistory", "Compare saved versions or restore an undoable buffer draft."),
        action("Outline", "outline-sidebar", "Open the active file’s symbols in a popup."),
        action("Recent Files", "recent", "Search and open recently used files."),
        action("Buffer Picker", "buffers", "Show every open buffer, filter the list, and switch to a selected buffer."),
        action("Switch to Next Open Buffer", "bn", "Switch to the next open buffer."),
        action("Switch to Previous Open Buffer", "bp", "Switch to the previous open buffer."),
        action("Go Back", "back", "Return to the previous location in an open document."),
        action("Go Forward", "forward", "Return to the next location in navigation history."),
        action("Close Current Buffer", "bdelete", "Close the current buffer, prompting when needed."),
        action("Discard Current Buffer", "discard current buffer", "Close the current buffer without saving its changes."),
        action("Save Current Buffer", "write", "Write the current buffer."),
        action("Save All Buffers", "wall", "Write all modified file-backed buffers."),
        action("Save and Close Active Window", "wq", "Write the current buffer, then close its editor split."),
        action("Save All and Quit", "wqa", "Write all modified buffers and quit."),
        action("Close Active Window", "q", "Close the active editor split, prompting when its buffer has unsaved changes."),
        action("Close Active Window Without Saving", "q!", "Close the active editor split without saving its changes."),
        action("Quit All", "qa", "Quit all buffers, prompting when needed."),
        action("Quit All Without Saving", "qa!", "Quit Shed without saving modified buffers."),

        action("Split Below", "s", "Create a horizontal split below the active editor."),
        action("Split Right", "vs", "Create a vertical split beside the active editor."),
        action("Focus Next Split", "window next", "Focus the next editor split."),
        action("Focus Previous Split", "window previous", "Focus the previous editor split."),
        action("Focus Split Left", "window left", "Focus the split to the left."),
        action("Focus Split Right", "window right", "Focus the split to the right."),
        action("Focus Split Above", "window up", "Focus the split above."),
        action("Focus Split Below", "window down", "Focus the split below."),
        action("Equalize Splits", "window equalize", "Give each editor split an equal share of space."),
        action("Grow Current Split", "window grow", "Increase the active split by 5%, or specify a percentage after grow."),
        action("Shrink Current Split", "window shrink", "Decrease the active split by 5%, or specify a percentage after shrink."),
        action("Zoom In", "zoom in default", "Increase the interface scale by the default 10% increment."),
        action("Zoom Out", "zoom out default", "Decrease the interface scale by the default 10% increment."),

        action("Open Quickfix", "quickfix open", "Open the current quickfix list."),
        action("Next Quickfix Result", "quickfix next", "Move to the next quickfix result."),
        action("Previous Quickfix Result", "quickfix previous", "Move to the previous quickfix result."),
        action("First Quickfix Result", "quickfix first", "Move to the first quickfix result."),
        action("Last Quickfix Result", "quickfix last", "Move to the last quickfix result."),
        action("Open Current Quickfix Result", "quickfix current", "Open the selected quickfix result."),
        action("Problems", "problems", "Open the Problems popup with diagnostics and quickfix entries."),
        action("Show Diagnostics", "diagnostic show", "Show diagnostics for the active buffer."),
        action("Next Diagnostic", "diagnostic next", "Move to the next diagnostic."),
        action("Previous Diagnostic", "diagnostic previous", "Move to the previous diagnostic."),

        action("Settings", "settings", "Open the Settings inspector, including font and Markdown-preview settings."),
        action("Open Settings TOML", "settings file", "Open the persisted settings.toml buffer."),
        action("Configuration Status", "config status", "Show configuration loading and recovery details."),
        action("Crash Recovery", "recover", "Review deferred recovery snapshots."),
        action("Apply Suggested Config Repairs", "config heal", "Persist the reviewed deterministic configuration repairs."),
        action("Reload Configuration", "config reload", "Reload configuration from disk."),
        action("Keymap Inspector", "keymap inspector", "Inspect and edit validated keymap overlays."),
        action("Themes", "theme list", "Browse and apply built-in themes with palette previews."),
        action("Compact UI Density", "density compact", "Reduce workbench spacing without changing fonts."),
        action("Default UI Density", "density default", "Restore the standard workbench spacing."),
        action("Comfortable UI Density", "density comfortable", "Increase workbench spacing without changing fonts."),
        action("Toggle Zen Mode", "zen toggle", "Toggle the distraction-free Zen layout."),
        action("Toggle Goyo Mode", "goyo toggle", "Toggle the Goyo layout."),
        action("Toggle Focus Mode", "focus toggle", "Hide workbench chrome and center the current editors."),
        action("Exit Focus Mode", "focus off", "Restore the layout from before focus mode."),
        action("Toggle Centered Writing", "center toggle", "Center source viewports without hiding workbench panels."),
        action("Toggle Limelight", "limelight toggle", "Toggle paragraph focus dimming."),
        action("Toggle Minimap", "minimap toggle", "Toggle the minimap panel."),
        action("Undo History", "undo history", "Show the undo history summary."),
        action("Clear Search Highlights", "search highlights clear", "Clear active search highlights."),
        action("Command Log", "command log", "Open the command log buffer."),
        action("Performance Diagnostics", "perf", "Show local editing, startup, and language-server timings."),
        action("Show Help", "help open", "Open the searchable Help window."),
        action("About Shed", "about", "Show Shed version and local runtime details."),

        action("Format Current Buffer", "format current", "Format the active buffer with its selected formatter."),
        action("Formatter Policy", "format policy", "Configure the current language's formatter and format-on-save policy."),
        action("Markdown Preview", "markdown preview", "Open the live native Markdown preview beside the source buffer."),
        action("Table of Contents", "markdown toc", "Open the current Markdown document's table of contents."),
        action("Promote Markdown Heading", "markdown heading promote", "Promote the current verified ATX heading by one level."),
        action("Demote Markdown Heading", "markdown heading demote", "Demote the current verified ATX heading by one level."),
        action("Promote Markdown Subtree", "markdown heading promote-subtree", "Promote the current standalone ATX heading and its verified subheadings."),
        action("Demote Markdown Subtree", "markdown heading demote-subtree", "Demote the current standalone ATX heading and its verified subheadings."),
        action("Toggle Markdown Checkbox", "markdown checkbox toggle", "Toggle the checkbox at the caret."),
        action("Insert Markdown Table", "markdown table insert", "Insert the default Markdown table template."),
        action("Follow Markdown Link", "markdown link follow", "Follow the verified Markdown link or wiki-link under the caret."),
        action("Markdown Outgoing Links", "markdown outgoing", "Inspect verified outgoing links, including current unsaved edits."),
        action("Markdown Backlinks", "markdown backlinks", "Inspect known project references, with explicit index completeness."),
        action("Insert Link", "markdown link insert", "Insert a Markdown link template or use selected text as its label."),
        action("Insert Image", "markdown image insert", "Insert a Markdown image template or use selected text as alt text."),
        action("Edit Snippets", "snippet edit", "Open the user snippets buffer for editing."),
        action("Toggle Bracket Colors", "bracket colors toggle", "Toggle matching bracket colorization."),
        action("Integrated Terminal", "terminal dock", "Open the terminal below the editor."),
        action("Terminal Pop-out", "terminal popout", "Open the terminal in its own window."),
        action("New Terminal", "terminal new", "Open a new terminal tab."),
        action("Word Count", "document wordcount", "Show line, word, and character counts."),
        action("Registers", "register list", "Show register contents."),
        action("Yank Ring", "yank ring", "Open the copied and deleted text history."),
        action("Marks", "mark list", "Show marks for the active buffer."),

        action("Language Services", "lsp manage", "Open the Language Services popup."),
        action("Show Completions", "lsp completion", "Request completion candidates at the caret."),
        action("AI: Complete", "agent complete", "Request an inline suggestion through the configured OpenCode model. Tab accepts; Escape dismisses."),
        action("Inline Suggestions: Enable", "agent complete on", "Opt in to sending bounded source context to your configured OpenCode model."),
        action("Inline Suggestions: Disable", "agent complete off", "Stop inline suggestions and cancel pending requests."),
        action("AI: Edit Selection", "agent edit", "Describe a change to selected code, then review the proposal before applying."),
        action("AI: Ask/Search", "agent ask", "Ask about the project and navigate to referenced code."),
        action("AI: Run Task", "agent run", "Request changes across files and review the proposed changes."),
        action("Agents: Enable Reviewed Editor Control", "agent api start control", "Explicitly authorize local file opening, bounded source reads and proposed edits. Changes require review."),
        action("Go to Definition", "lsp definition", "Go to the definition at the caret."),
        action("Go to Type Definition", "lsp type definition", "Go to the type definition at the caret."),
        action("Go to Implementation", "lsp implementation", "Go to the implementation at the caret."),
        action("Highlight Symbol Occurrences", "lsp highlights", "Highlight server-reported occurrences for the symbol at the caret."),
        action("Show Hover Information", "lsp hover", "Show language-service hover information at the caret."),
        action("Find References", "lsp references", "Find references for the symbol at the caret."),
        action("Code Actions", "lsp codeaction", "Show diagnostic-anchored code actions at the caret."),
        action("Rename Symbol", "lsp rename", "Enter a new name for the symbol at the caret and review the proposed edits."),
        action("Incoming Call Hierarchy", "lsp calls incoming", "Open the incoming-call hierarchy for the symbol at the caret."),
        action("Outgoing Call Hierarchy", "lsp calls outgoing", "Open the outgoing-call hierarchy for the symbol at the caret."),
        action("Type Supertypes", "lsp typehierarchy supertypes", "Open the supertype hierarchy for the symbol at the caret."),
        action("Type Subtypes", "lsp typehierarchy subtypes", "Open the subtype hierarchy for the symbol at the caret."),
        action("Document Symbols", "document symbols", "Open the document-symbol picker, with a local fallback."),

        action("Workspace Folders", "workspace folders", "Open the workspace-folder manager."),
        action("Workspace Index Status", "workspace index status", "Show the workspace search index status."),
        action("Project Replace", "project replace", "Open the reviewed project-wide replacement panel."),
        action("Find in Files", "findinfiles", "Search text across workspace files and open matching locations."),
        action("Find in Current File", "find", "Open the Find palette for the active document."),
        action("Replace in Current File", "replace", "Open the Replace palette for the active document."),
        action("Go to Line", "gotoline", "Jump to a line number in the active document."),
        action("Open Results", "tools results", "Open the Results popup to filter and navigate quickfix locations."),
        action("Agent Chat", "agent chat", "Open the docked coding-agent chat."),
        action("Tasks", "task open", "Open the workspace Tasks popup."),
        action("Tests", "test open", "Open the Test Explorer popup."),
        action("Import Coverage Report", "coverage open", "Open Tests, then use Import Coverage to choose a local coverage report."),
        action("Debug", "debug open", "Open the Debug popup."),
        action("Toolchain Status", "toolchain status", "Show selected local toolchains and advisory candidates."),
        action("Git Changes", "git workbench", "Open Git changes in the Source Control popup."),
        action("Git Diff", "git diff", "Compare working changes, staged changes, or a commit in a popup."),
        action("Git Diff Hunks", "git hunks", "Browse changed files and jump to a selected hunk."),
        action("Git Status", "git status", "Show the active repository's Git status."),
        action("Git Branches", "git branches", "Show the active repository's branches."),
        action("Git Conflict Resolution", "git conflict", "Open the graphical conflict-resolution view."),
        action("Source Control", "scm gui", "Open the Git workspace."),
        action("Git History and Remotes", "git history", "Open graphical local history and explicit remote controls."),
        action("Git Worktrees and Stashes", "git worktrees", "Open graphical worktree and stash controls."),
        action("Git Graph", "git log", "Open graphical local Git history when enabled."),
        action("GitHub Pull Requests", "github prs", "Open pull requests and approve GitHub review on first use."),
        action("Remote Workspaces", "remote list", "Inspect explicit remote connections, active execution sessions, and loopback SSH forwards."),
        action("Dev Container", "container status", "Inspect the active workspace's Dev Container configuration and session routing state."),
        action("Docker Containers", "docker", "Open the themed local Docker workbench."),
        action("Compose Status", "compose status", "Show workspace Compose configuration status."),
        action("Database Status", "database status", "Show workspace database configuration status."),
        action("Update Status", "update status", "Show the configured update channel's status.")
    );

    private static PaletteAction action(String label, String command, String description) {
        return new PaletteAction(label, command, description);
    }

    private static List<PaletteAction> actions(PaletteAction... actions) {
        Set<String> labels = new HashSet<>();
        Set<String> commands = new HashSet<>();
        for (PaletteAction action : actions) {
            if (action == null || action.label().isBlank() || action.command().isBlank()) {
                throw new IllegalStateException("Command palette actions require a label and command");
            }
            if (!labels.add(normalize(action.label()))) {
                throw new IllegalStateException("Duplicate command palette label: " + action.label());
            }
            if (!commands.add(normalize(action.command()))) {
                throw new IllegalStateException("Duplicate command palette command: " + action.command());
            }
        }
        return List.copyOf(Arrays.asList(actions));
    }

    private static String normalize(String value) {
        return value.trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }

    private final Texteditor editor;
    private final WorkspaceSearchCoordinator workspaceSearchCoordinator;
    private final WorkspaceReplaceCoordinator workspaceReplaceCoordinator;

    PaletteController(Texteditor editor) {
        this.editor = editor;
        this.workspaceSearchCoordinator = new WorkspaceSearchCoordinator(editor);
        this.workspaceReplaceCoordinator = new WorkspaceReplaceCoordinator(editor);
    }

    void close() {
        workspaceSearchCoordinator.close();
    }

    public String showCommandPalette() {
        List<String> candidates = commandPaletteCandidates();
        if(editor.agentOwnsEditor())candidates=candidates.stream().filter(label->AgentWorkbenchUi.paletteAllowed(surfaceActionCommand(label))).toList();
        String selected = showPaletteDialog("Command Palette", candidates,
            this::describeCommandPaletteCandidate, commandPaletteRenderer());
        if (selected == null || selected.isEmpty()) return "Command palette cancelled";
        PaletteAction action = surfaceAction(selected);
        return action == null ? "Command palette selection unavailable" : editor.agentOwnsEditor()?AgentWorkbenchUi.paletteCommand(editor,action.command()):editor.commandHandler.execute(action.command());
    }

    static List<String> surfaceActionNames() {
        return SURFACE_ACTIONS.stream().map(PaletteAction::label).toList();
    }

    static List<String> commandPaletteCandidates() {
        return surfaceActionNames();
    }

    static List<String> surfaceActionCommands() {
        return SURFACE_ACTIONS.stream().map(PaletteAction::command).toList();
    }

    static String surfaceActionCommand(String label) {
        PaletteAction action = surfaceAction(label);
        return action == null ? null : action.command();
    }

    private static PaletteAction surfaceAction(String label) {
        if (label == null) return null;
        for (PaletteAction action : SURFACE_ACTIONS) {
            if (action.label().equals(label)) return action;
        }
        return null;
    }


    public String showBufferFinder() {
        DocumentWorkspace application = editor.documents;
        List<DocumentWorkspace.Document> snapshot = application.documents();
        var active = application.activeDocument();
        List<BufferPalette.Item> items = snapshot.stream().map(document -> new BufferPalette.Item(
            Long.toString(document.id().value()), document.name(), document.modified(),
            active != null && active.id().equals(document.id()))).toList();
        try (PaletteSession session = new BufferPalette(items, editor.fuzzyMatchService, id ->
                application.activate(new DocumentWorkspace.Id(Long.parseLong(id)))
                    ? "Switched to buffer" : "Buffer finder cancelled")) {
            PaletteSelection selected = showPicker("Open Buffers", session.candidates(),
                value -> "Switch to " + value, null, session::query, null);
            return selected == null ? "Buffer finder cancelled" : session.accept(selected.value(), selected.query());
        }
    }

    private static List<BufferPalette.Item> bufferItems(List<FileBuffer> buffers, int current) {
        List<BufferPalette.Item> items = new ArrayList<>();
        for (int i = 0; i < buffers.size(); i++) {
            FileBuffer buffer = buffers.get(i);
            items.add(new BufferPalette.Item(Integer.toString(i), buffer == null ? "[Unavailable]" : buffer.getDisplayName(),
                buffer != null && buffer.isModified(), i == current));
        }
        return items;
    }

    static List<String> bufferPickerCandidates(List<FileBuffer> buffers, int currentBufferIndex) {
        if (buffers == null) return List.of();
        try (PaletteSession session = new BufferPalette(bufferItems(buffers, currentBufferIndex),
                new FuzzyMatchService(), id -> "")) {
            return session.candidates();
        }
    }


    public String showGrepFinder(String pattern) {
        return workspaceSearchCoordinator.search(pattern);
    }

    WorkspaceSearchCoordinator workspaceSearch() { return workspaceSearchCoordinator; }

    void showWorkspaceSearch(SearchPattern pattern) { workspaceSearchCoordinator.show(pattern); }

    String promptWorkspaceSearch() {
        String selected = editor.writingArea.getSelectedText();
        SearchPattern initial = selected == null || selected.isEmpty() || selected.contains("\n") || selected.contains("\r")
            ? null : SearchPattern.literal(selected);
        workspaceSearchCoordinator.show(initial);
        return "Search panel opened";
    }


    String handleProjectReplace(String argument) {
        String trimmed = argument == null ? "" : argument.trim();
        if (trimmed.isEmpty() || "ui".equalsIgnoreCase(trimmed)) {
            editor.showToolWindow(ToolWindowHost.Tab.REPLACE);
            return "Project Replace panel opened";
        }
        if (trimmed.equalsIgnoreCase("text")) return workspaceReplaceCoordinator.handle("settings");
        if (trimmed.regionMatches(true, 0, "text ", 0, 5)) return workspaceReplaceCoordinator.handle(trimmed.substring(5).trim());
        return workspaceReplaceCoordinator.handle(argument);
    }

    WorkspaceReplaceCoordinator workspaceReplaceCoordinator() { return workspaceReplaceCoordinator; }


    String showHeuristicSymbols(String argument) {
        FileBuffer buffer = editor.getCurrentBuffer();
        if (buffer == null) {
            return "No buffer";
        }
        if (buffer.getFileType() == FileType.MARKDOWN && !buffer.isLargeFile()) return editor.showMarkdownSymbols(argument);
        List<SymbolService.Symbol> symbols = editor.symbolService.collectSymbols(editor.writingArea.getText(), buffer.getFileType());
        return showLocalSymbols(symbols, argument, () -> true, symbol -> editor.gotoLine(symbol.getLine()));
    }

    String showMarkdownSymbols(FileBuffer buffer, EditorPane pane, MarkdownHeadingAnalysis result, String argument) {
        Map<SymbolService.Symbol, MarkdownHeadingAnalysis.Heading> targets = new java.util.IdentityHashMap<>();
        List<SymbolService.Symbol> symbols = new ArrayList<>();
        for (var heading : result.headings()) {
            if (result.path() != MarkdownHeadingAnalysis.Path.SEMANTIC && heading.title().isEmpty()) continue;
            var symbol = new SymbolService.Symbol(heading.title(), "heading", heading.line(), heading.level());
            symbols.add(symbol); targets.put(symbol, heading);
        }
        return showLocalSymbols(symbols, argument,
            () -> editor.getActivePane() == pane && pane.getBuffer() == buffer && editor.editorPanes.contains(pane)
                && editor.isMarkdownSourceCurrent(buffer, result.source()),
            symbol -> editor.gotoMarkdownHeading(buffer, result.source(), targets.get(symbol)));
    }

    private String showLocalSymbols(List<SymbolService.Symbol> symbols, String argument,
                                    java.util.function.BooleanSupplier current, java.util.function.Function<SymbolService.Symbol, String> navigate) {
        if (symbols.isEmpty()) {
            return "No symbols found";
        }
        String query = argument == null ? "" : argument.trim().toLowerCase(Locale.ROOT);
        List<SymbolService.Symbol> filtered = new ArrayList<>();
        for (SymbolService.Symbol symbol : symbols) {
            if (query.isEmpty()) {
                filtered.add(symbol);
                continue;
            }
            String haystack = (symbol.getName() + " " + symbol.getKind()).toLowerCase(Locale.ROOT);
            if (haystack.contains(query)) {
                filtered.add(symbol);
            }
        }
        if (filtered.isEmpty()) {
            return "No symbols matched: " + query;
        }

        Map<String, SymbolService.Symbol> candidateMap = new LinkedHashMap<>();
        for (SymbolService.Symbol symbol : filtered) {
            String candidate = formatSymbolCandidate(symbol);
            if (candidateMap.containsKey(candidate)) {
                candidate = candidate + "  [#" + symbol.getLine() + "]";
            }
            candidateMap.put(candidate, symbol);
        }
        List<String> candidates = new ArrayList<>(candidateMap.keySet());
        String selection = showPaletteDialog("Symbols", candidates, value -> describeSymbolCandidate(value, candidateMap, symbols));
        if (selection == null || selection.isEmpty()) {
            return "Symbols cancelled";
        }
        SymbolService.Symbol selected = candidateMap.get(selection);
        if (selected == null) {
            return "Invalid symbol selection";
        }
        if (!current.getAsBoolean()) return "Markdown headings changed; request again";
        return navigate.apply(selected);
    }

    String showLspSymbols(List<LspClient.NavigationSymbol> symbols, String argument, boolean workspace) {
        if (symbols == null || symbols.isEmpty()) return "No symbols found";
        String query = argument == null ? "" : argument.trim().toLowerCase(Locale.ROOT);
        Map<String, LspClient.NavigationSymbol> candidates = new LinkedHashMap<>();
        for (LspClient.NavigationSymbol symbol : symbols) {
            if (symbol == null || symbol.getName().isBlank()) continue;
            String haystack = (symbol.getName() + " " + symbol.getDetail() + " " + symbolKind(symbol.getKind())).toLowerCase(Locale.ROOT);
            if (!query.isEmpty() && !haystack.contains(query)) continue;
            String candidate = formatLspSymbolCandidate(symbol, workspace);
            int duplicate = 2;
            String unique = candidate;
            while (candidates.containsKey(unique)) unique = candidate + "  [#" + duplicate++ + "]";
            candidates.put(unique, symbol);
        }
        if (candidates.isEmpty()) return "No symbols matched: " + query;
        String selection = showPaletteDialog(workspace ? "Workspace Symbols" : "Symbols", new ArrayList<>(candidates.keySet()),
            value -> describeLspSymbol(value, candidates));
        if (selection == null || selection.isEmpty()) return "Symbols cancelled";
        LspClient.NavigationSymbol selected = candidates.get(selection);
        return selected == null ? "Invalid symbol selection" : editor.openLspSymbol(selected);
    }

    String showWorkspaceHeuristicSymbols(List<WorkspaceSymbolService.Match> symbols, String argument, boolean truncated) {
        if (symbols == null || symbols.isEmpty()) return "No local workspace symbols found";
        Map<String, WorkspaceSymbolService.Match> candidates = new LinkedHashMap<>();
        for (WorkspaceSymbolService.Match symbol : symbols) {
            if (symbol == null || symbol.name().isBlank()) continue;
            String candidate = formatWorkspaceSymbolCandidate(symbol);
            int duplicate = 2;
            String unique = candidate;
            while (candidates.containsKey(unique)) unique = candidate + "  [#" + duplicate++ + "]";
            candidates.put(unique, symbol);
        }
        if (candidates.isEmpty()) return "No local workspace symbols found";
        String title = truncated ? "Workspace Symbols (local, limited)" : "Workspace Symbols (local)";
        String selection = showPaletteDialog(title, new ArrayList<>(candidates.keySet()), value -> describeWorkspaceSymbol(value, candidates));
        if (selection == null || selection.isEmpty()) return "Workspace symbols cancelled";
        WorkspaceSymbolService.Match selected = candidates.get(selection);
        if (selected == null) return "Invalid workspace symbol selection";
        File file = new File(selected.filePath());
        if (!file.isFile()) return "Workspace symbol file is no longer available: " + selected.relativePath();
        return editor.openFileAtAsync(file, selected.line(), 1, "Opened workspace symbol");
    }


    String formatSymbolCandidate(SymbolService.Symbol symbol) {
        StringBuilder indent = new StringBuilder();
        for (int i = 1; i < symbol.getLevel(); i++) {
            indent.append("  ");
        }
        return String.format("%4d  %-8s  %s%s",
            symbol.getLine(),
            symbol.getKind(),
            indent,
            symbol.getName());
    }

    private String formatLspSymbolCandidate(LspClient.NavigationSymbol symbol, boolean workspace) {
        StringBuilder indent = new StringBuilder();
        for (int i = 1; i < symbol.getLevel(); i++) indent.append("  ");
        String detail = symbol.getDetail().isBlank() ? "" : "  " + symbol.getDetail();
        String path = workspace ? "  " + displayUriPath(symbol.getUri()) : "";
        return String.format("%4d  %-10s  %s%s%s%s", symbol.getLine() + 1, symbolKind(symbol.getKind()), indent,
            symbol.getName(), detail, path);
    }

    private String formatWorkspaceSymbolCandidate(WorkspaceSymbolService.Match symbol) {
        StringBuilder indent = new StringBuilder();
        for (int index = 1; index < symbol.level(); index++) indent.append("  ");
        return String.format("%4d  %-10s  %s%s  %s", symbol.line(), symbol.kind(), indent, symbol.name(), symbol.relativePath());
    }

    private String describeWorkspaceSymbol(String selection, Map<String, WorkspaceSymbolService.Match> candidates) {
        WorkspaceSymbolService.Match symbol = candidates.get(selection);
        if (symbol == null) return selection == null ? "Select a symbol to jump." : selection;
        return "Line " + symbol.line() + " [" + symbol.kind() + "]\n" + symbol.relativePath();
    }

    private String describeLspSymbol(String selection, Map<String, LspClient.NavigationSymbol> candidates) {
        LspClient.NavigationSymbol symbol = candidates.get(selection);
        if (symbol == null) return selection == null ? "Select a symbol to jump." : selection;
        String detail = symbol.getDetail().isBlank() ? "" : "\n" + symbol.getDetail();
        return "Line " + (symbol.getLine() + 1) + " [" + symbolKind(symbol.getKind()) + "]" + detail + "\n" + displayUriPath(symbol.getUri());
    }

    private static String symbolKind(int kind) {
        return switch (kind) {
            case 5 -> "class";
            case 6 -> "method";
            case 7 -> "property";
            case 8 -> "field";
            case 11 -> "interface";
            case 12 -> "function";
            case 13 -> "variable";
            case 22 -> "enum";
            case 23 -> "constructor";
            case 24 -> "namespace";
            default -> "symbol";
        };
    }

    private static String displayUriPath(String uri) {
        if (uri == null || uri.isBlank()) return "";
        try {
            java.net.URI parsed = java.net.URI.create(uri);
            if ("file".equalsIgnoreCase(parsed.getScheme())) return new File(parsed).getPath();
        } catch (Exception ignored) {
        }
        return uri;
    }


    String describeSymbolCandidate(
        String selection,
        Map<String, SymbolService.Symbol> candidateMap,
        List<SymbolService.Symbol> allSymbols
    ) {
        if (selection == null || selection.isBlank()) {
            return "Select a symbol to jump.";
        }
        SymbolService.Symbol symbol = candidateMap.get(selection);
        if (symbol == null) {
            return selection;
        }
        List<SymbolService.Symbol> trail = editor.symbolService.breadcrumbTrail(allSymbols, symbol.getLine());
        StringBuilder breadcrumb = new StringBuilder();
        for (int i = 0; i < trail.size(); i++) {
            if (i > 0) {
                breadcrumb.append(" > ");
            }
            breadcrumb.append(trail.get(i).getName());
        }
        return "Line " + symbol.getLine()
            + " [" + symbol.getKind() + "]\n"
            + (breadcrumb.length() == 0 ? symbol.getName() : breadcrumb.toString());
    }


    void collectFiles(File directory, List<String> results) {
        if (directory == null || results.size() >= 200 || shouldSkipHiddenPath(directory)) {
            return;
        }
        File[] files = directory.listFiles();
        if (files == null) {
            return;
        }
        for (File file : files) {
            if (results.size() >= 200) {
                return;
            }
            if (file.isDirectory()) {
                collectFiles(file, results);
            } else {
                results.add(file.getPath());
            }
        }
    }


    List<String> grepFiles(String pattern) {
        if (pattern == null || pattern.isEmpty()) {
            return new ArrayList<>();
        }
        List<String> rgResults = grepFilesWithRipgrep(pattern);
        if (!rgResults.isEmpty()) {
            return rgResults;
        }
        List<String> results = new ArrayList<>();
        grepFilesRecursive(new File("."), pattern, results);
        return results;
    }

    List<String> grepFilesWithRipgrep(String pattern) {
        List<String> results = new ArrayList<>();
        String rg = findExecutableOnPath("rg");
        if (rg == null) {
            return results;
        }
        try {
            Process process = new ProcessBuilder(
                rg, "--line-number", "--no-heading", "--color", "never", "--", pattern, "."
            ).redirectErrorStream(true).start();
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    if (!line.isBlank()) {
                        results.add(line);
                    }
                    if (results.size() >= 200) {
                        process.destroyForcibly();
                        return results;
                    }
                }
            }
            if (!process.waitFor(5, java.util.concurrent.TimeUnit.SECONDS)) {
                process.destroyForcibly();
                return new ArrayList<>();
            }
            return process.exitValue() == 0 ? results : new ArrayList<>();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new ArrayList<>();
        } catch (IOException e) {
            return new ArrayList<>();
        }
    }

    String findExecutableOnPath(String name) {
        String path = System.getenv("PATH");
        if (path == null || path.isBlank()) {
            return null;
        }
        for (String entry : path.split(File.pathSeparator)) {
            File candidate = new File(entry, name);
            if (candidate.isFile() && candidate.canExecute()) {
                return candidate.getAbsolutePath();
            }
        }
        return null;
    }


    void grepFilesRecursive(File directory, String pattern, List<String> results) {
        if (directory == null || results.size() >= 200 || shouldSkipHiddenPath(directory)) {
            return;
        }
        File[] files = directory.listFiles();
        if (files == null) {
            return;
        }
        for (File file : files) {
            if (results.size() >= 200) {
                return;
            }
            if (file.isDirectory()) {
                grepFilesRecursive(file, pattern, results);
                continue;
            }
            try {
                List<String> lines = Files.readAllLines(file.toPath(), StandardCharsets.UTF_8);
                for (int i = 0; i < lines.size(); i++) {
                    if (lines.get(i).contains(pattern)) {
                        results.add(file.getPath() + ":" + (i + 1) + ":" + lines.get(i).trim());
                    }
                    if (results.size() >= 200) {
                        return;
                    }
                }
            } catch (IOException ignored) {
            }
        }
    }


    String describeCommandPaletteCandidate(String selection) {
        if (selection == null || selection.isBlank()) {
            return "Type to fuzzy-filter actions and commands, then press Enter.";
        }
        PaletteAction action = surfaceAction(selection);
        if (action != null) return action.description();
        String cmd = selection.startsWith(":") ? selection.substring(1) : selection;
        int split = cmd.indexOf(' ');
        String base = (split >= 0 ? cmd.substring(0, split) : cmd).toLowerCase(Locale.ROOT);
        switch (base) {
            case "w":
            case "write":
                return "Write current buffer to disk.";
            case "q":
            case "quit":
            case "q!":
                return "Close the active editor window.";
            case "wq":
            case "x":
                return "Write the current buffer, then close its editor window.";
            case "e":
            case "edit":
                return "Open file into a buffer.";
            case "bn":
            case "bnext":
                return "Switch to next buffer.";
            case "bp":
            case "bprev":
                return "Switch to previous buffer.";
            case "buffers":
            case "buf":
                return "Show all open buffers, filter the list, and switch to a selected buffer.";
            case "bd":
            case "bdelete":
                return "Delete current buffer.";
            case "set":
                return "Set runtime option (use :set! key=value to persist).";
            case "settings":
                return "Open global settings file.";
            case "config":
                return "Open settings or persist with :config save.";
            case "keymap":
            case "keymaps":
                return "Inspect, search, save, or reset validated Vim keymap overlays.";
            case "log":
            case "commandlog":
                return "Open command log scratch buffer.";
            case "session":
            case "sessions":
                return "Save/load/list named sessions.";
            case "workspace":
            case "ws":
                return "Save/load/list profiles; inspect or control persistent workspace indexing.";
            case "drop":
                return "Run async command against current file path.";
            case "task":
                return "Run project tasks (:task test/build) with quickfix integration.";
            case "remote":
                return "Inspect or explicitly control remote workspace mirrors, session routing, and SSH forwards.";
            case "container":
                return "Inspect or explicitly control the local Dev Container CLI bridge.";
            case "test":
                return "Open or control the explicit-refresh Test Explorer.";
            case "coverage":
            case "cov":
                return "Import, clear, or inspect session-local coverage in Tests.";
            case "help":
            case "h":
                return "Open help text (topic optional).";
            case "wc":
            case "wordcount":
                return "Show line/word/character counts.";
            case "recent":
                return "Search and open recently used files.";
            case "d":
            case "delete":
                return "Delete current line or a range.";
            case "files":
                return "Open project file finder.";
            case "projectreplace":
            case "preplace":
                return "Preview and explicitly apply selected project-wide literal replacements.";
            case "split":
            case "sp":
                return "Create horizontal split.";
            case "vsplit":
            case "vsp":
                return "Create vertical split.";
            case "close":
            case "clo":
                return "Close active split/window.";
            case "tree":
                return "Open tree pane and perform file operations.";
            case "git":
                return "Run integrated git subcommands.";
            case "grep":
            case "rg":
                return "Search project text and populate quickfix.";
            case "copen":
                return "Open quickfix list.";
            case "cclose":
                return "Close quickfix list.";
            case "cnext":
            case "cn":
                return "Jump to next quickfix entry.";
            case "cprev":
            case "cp":
                return "Jump to previous quickfix entry.";
            case "cfirst":
                return "Jump to first quickfix entry.";
            case "clast":
                return "Jump to last quickfix entry.";
            case "cc":
                return "Jump to selected quickfix entry.";
            case "lsp":
                return "Run LSP actions and server management.";
            case "debug":
            case "dap":
                return "Select and control explicit Debug Adapter Protocol sessions.";
            case "definition":
                return "Jump to symbol definition.";
            case "typedefinition":
            case "typedef":
                return "Jump to the type definition behind the symbol.";
            case "highlights":
            case "documenthighlights":
                return "Highlight server-reported occurrences for the symbol at the caret.";
            case "hover":
                return "Show hover docs in scratch buffer.";
            case "references":
                return "Find references and open quickfix.";
            case "diagnostics":
            case "diag":
            case "ldiag":
                return "Push diagnostics into quickfix.";
            case "problems":
            case "problem":
                return "Open unified LSP and quickfix problems.";
            case "dnext":
            case "dn":
                return "Jump to next diagnostic.";
            case "dprev":
            case "dp":
                return "Jump to previous diagnostic.";
            case "symbols":
            case "sym":
                return "Open LSP symbol picker, with local fallback.";
            case "registers":
            case "reg":
                return "Show register contents.";
            case "yankring":
            case "pastepicker":
            case "yr":
                return "Pick from yank/delete history and paste.";
            case "marks":
                return "Show mark list for active buffer.";
            case "themes":
                return "Show and switch built-in themes.";
            case "zen":
                return "Toggle Goyo layout with Limelight.";
            case "goyo":
                return "Toggle centered Goyo layout.";
            case "limelight":
                return "Toggle paragraph focus dimming.";
            case "minimap":
                return "Toggle minimap side panel.";
            case "normal":
            case "norm":
                return "Execute normal-mode keys on current/ranged lines.";
            case "reload":
            case "source":
                return "Reload ~/.shed/config.toml from disk.";
            case "clean":
            case "shedclean":
                return "Remove Shed metadata files.";
            case "noh":
            case "nohlsearch":
                return "Clear search highlights.";
            case "palette":
            case "commands":
                return "Open command palette.";
            case "undolist":
            case "undotree":
                return "Show undo history.";
            case "wa":
            case "wall":
                return "Write all modified buffers.";
            case "qa":
            case "qall":
                return "Quit all buffers/windows.";
            case "wqa":
            case "wqall":
            case "xa":
            case "xall":
                return "Write all buffers, then quit all.";
            case "toc":
                return "Open markdown table of contents.";
            case "outline":
                return "Open markdown outline split.";
            case "toggle":
            case "checkbox":
                return "Toggle markdown checkbox under cursor.";
            case "table":
                return "Insert/align/sort/edit markdown table.";
            case "link":
                return "Insert markdown link template.";
            case "img":
            case "image":
                return "Insert markdown image template.";
            case "snippets":
            case "snippet":
                return "List snippets for current file type.";
            case "bracketcolor":
            case "bracketcolors":
                return "Toggle bracket pair colorization.";
            case "term":
            case "terminal":
                return "Open an integrated shell split.";
            case "conceal":
            case "conceallevel":
                return "Set markdown conceal level (0/1/2).";
            default:
                return "Run command :" + base;
        }
    }


    String describeGrepCandidate(String selection) {
        if (selection == null || selection.isBlank()) {
            return "No match selected.";
        }
        String[] parts = selection.split(":", 3);
        if (parts.length >= 3) {
            return "Open " + parts[0] + " line " + parts[1] + "\n" + parts[2];
        }
        return selection;
    }


    String showPaletteDialog(String title, List<String> candidates) {
        return showPaletteDialog(title, candidates, null, null);
    }

    String showPaletteDialog(String title, List<String> candidates, ListCellRenderer<? super String> renderer) {
        return showPaletteDialog(title, candidates, null, renderer);
    }

    String showPaletteDialog(String title, List<String> candidates, PalettePreviewProvider previewProvider) {
        return showPaletteDialog(title, candidates, previewProvider, null);
    }

    private String showPaletteDialog(String title, List<String> candidates, PalettePreviewProvider previewProvider,
                                     ListCellRenderer<? super String> renderer) {
        PaletteSelection selected = showPicker(title, candidates, previewProvider, renderer,
            query -> editor.fuzzyMatchService.matchStrings(query, candidates, PALETTE_RESULT_LIMIT), null);
        return selected == null ? null : selected.value();
    }

    String showFilePicker(String title, Map<String, File> files) {
        if (files.isEmpty()) return "No files found";
        Map<String, String> paths = new LinkedHashMap<>();
        files.forEach((label, file) -> paths.put(label, file.getPath()));
        DocumentWorkspace application = editor.documents;
        var current = application.activeDocument();
        String currentPath = current == null ? null : current.path();
        try (PaletteSession session = new FilePalette(paths, List.copyOf(editor.recentFiles), currentPath,
                editor.fuzzyMatchService, new FilePalette.Opener() {
                    public boolean isOpen(String path) {
                        return application.isOpen(java.nio.file.Path.of(path));
                    }
                    public String open(String path, int line, int column, String label) {
                        return application.open(java.nio.file.Path.of(path), line, column, label);
                    }
                })) {
            PaletteSelection selection = showPicker(title, session.candidates(), null,
                FileFinderIcons.renderer(editor, paths), session::query,
                "File name · file:line:column · :line for the current file");
            return selection == null ? title + " cancelled" : session.accept(selection.value(), selection.query());
        }
    }

    private PaletteSelection showPicker(String title, List<String> candidates, PalettePreviewProvider previewProvider,
                                        ListCellRenderer<? super String> renderer,
                                        java.util.function.Function<String, List<String>> matcher, String hint) {
        // undecorated modal dialog styled as floating picker
        JDialog dialog = new JDialog(editor, title, true);
        dialog.setName("picker."+AgentUiTargets.slug(title));
        dialog.setUndecorated(true);
        dialog.setContentPane(PopupMotion.picker(editor.getRootPane(), new BorderLayout(6, 6)));
        dialog.getRootPane().setBorder(javax.swing.BorderFactory.createLineBorder(editor.configManager.getCaretColor(), 1));
        dialog.getContentPane().setBackground(editor.configManager.getCommandBarBackground());
        java.awt.Font uiFont = editor.resolveUiFont();
        JTextField filterField = new JTextField();
        filterField.setName("picker.query");
        AccessibilitySupport.describe(filterField, title + " filter", "Filter available " + title.toLowerCase(Locale.ROOT) + " entries.");
        filterField.setFont(uiFont);
        filterField.setBackground(editor.configManager.getCommandBarBackground());
        filterField.setForeground(editor.configManager.getCommandBarForeground());
        filterField.setCaretColor(editor.configManager.getCaretColor());
        filterField.setBorder(javax.swing.BorderFactory.createCompoundBorder(
            javax.swing.BorderFactory.createMatteBorder(0, 0, 1, 0, editor.configManager.getCaretColor()),
            javax.swing.BorderFactory.createEmptyBorder(6, 8, 6, 8)));
        int rowHeight = editor.configManager.getUiDensity().pickerHeight(filterField, editor.configManager.getUiZoom());
        filterField.putClientProperty(UiDensity.PICKER_FILTER, Boolean.TRUE);
        filterField.setPreferredSize(new Dimension(1, rowHeight));
        DefaultListModel<String> model = new DefaultListModel<>();
        for (int index = 0; index < Math.min(PALETTE_RESULT_LIMIT, candidates.size()); index++) {
            model.addElement(candidates.get(index));
        }
        JList<String> list = new JList<>(model);
        list.setName("picker.results");
        list.putClientProperty(UiDensity.PICKER_LIST, Boolean.TRUE);
        AccessibilitySupport.describe(list, title + " results", "Matching " + title.toLowerCase(Locale.ROOT) + " entries. Use Up and Down to select, Enter to open, or Escape to dismiss.");
        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        list.setFont(uiFont);
        list.setFixedCellHeight(rowHeight);
        list.setBackground(editor.configManager.getCommandBarBackground());
        list.setForeground(editor.configManager.getCommandBarForeground());
        list.setSelectionBackground(editor.configManager.getSelectionColor());
        list.setSelectionForeground(editor.configManager.getSelectionTextColor());
        if (renderer != null) list.setCellRenderer(renderer);
        if (!model.isEmpty()) list.setSelectedIndex(0);
        JLabel titleLabel = new JLabel(" " + title);
        titleLabel.setForeground(editor.configManager.getCaretColor());
        titleLabel.setFont(uiFont.deriveFont(java.awt.Font.BOLD));
        titleLabel.setBorder(javax.swing.BorderFactory.createEmptyBorder(4, 6, 2, 6));
        JTextArea previewArea = new JTextArea() {
            @Override public Dimension getPreferredSize() {
                return editor.editorUiController.scaleUiDimension(260, 320);
            }
        };
        AccessibilitySupport.describe(previewArea, title + " preview", "Preview of the selected " + title.toLowerCase(Locale.ROOT) + " entry.");
        previewArea.setEditable(false);
        previewArea.setLineWrap(true);
        previewArea.setWrapStyleWord(true);
        previewArea.setFocusable(false);
        previewArea.setFont(uiFont.deriveFont(Math.max(11f, uiFont.getSize2D() - 1f)));
        previewArea.setBackground(editor.configManager.getStatusBarBackground());
        previewArea.setForeground(editor.configManager.getStatusBarForeground());
        previewArea.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createMatteBorder(1, 0, 0, 0, editor.configManager.getCaretColor()),
            BorderFactory.createEmptyBorder(6, 8, 6, 8)
        ));
        previewArea.setVisible(previewProvider != null);
        final Runnable syncPreview = () -> {
            String value = list.getSelectedValue();
            if (previewProvider == null) {
                previewArea.setText(value == null ? "" : value);
                return;
            }
            String preview = previewProvider.preview(value);
            previewArea.setText(preview == null ? "" : preview);
            previewArea.setCaretPosition(0);
        };
        list.addListSelectionListener(event -> {
            if (!event.getValueIsAdjusting()) syncPreview.run();
        });
        final PaletteSelection[] selection = new PaletteSelection[1];
        JLabel status = new JLabel();
        status.setFont(uiFont);
        status.setForeground(editor.configManager.getCommandBarForeground());
        status.setBorder(BorderFactory.createEmptyBorder(6, 8, 6, 8));
        AccessibilitySupport.describe(status, title + " status", "Current filter progress and result count.");
        PaletteFilterSession filtering = new PaletteFilterSession(filterField, list, status,
            matcher, (value, query) -> { selection[0] = new PaletteSelection(value, query); dialog.dispose(); });
        try {
            dialog.getRootPane().getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW)
                .put(KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_ESCAPE, 0), "dismiss");
            dialog.getRootPane().getActionMap().put("dismiss", new AbstractAction() {
                public void actionPerformed(java.awt.event.ActionEvent event) { dialog.dispose(); }
            });
            dialog.add(status, BorderLayout.SOUTH);
            JPanel header = new JPanel(new BorderLayout());
            header.setOpaque(false);
            header.add(titleLabel, BorderLayout.NORTH);
            if (hint != null) {
                JLabel guidance = new JLabel(hint);
                guidance.setForeground(editor.configManager.getCommandBarForeground());
                guidance.setFont(uiFont);
                guidance.setBorder(BorderFactory.createEmptyBorder(2, 8, 4, 8));
                header.add(guidance, BorderLayout.CENTER);
                filterField.getAccessibleContext().setAccessibleDescription(hint);
            }
            header.add(filterField, BorderLayout.SOUTH);
            dialog.add(header, BorderLayout.NORTH);
            JScrollPane sp = new JScrollPane(list) {
                @Override public Dimension getPreferredSize() {
                    return editor.editorUiController.scaleUiDimension(previewProvider == null ? 600 : 520, 320);
                }
            };
            sp.setBorder(null);
            dialog.add(sp, BorderLayout.CENTER);
            if (previewProvider != null) dialog.add(previewArea, BorderLayout.EAST);
            syncPreview.run();
            Dimension targetSize = previewProvider == null ? new Dimension(620, 400) : new Dimension(860, 420);
            editor.editorUiController.prepareDialog(dialog, targetSize.width, targetSize.height);
            dialog.pack();
            dialog.setLocationRelativeTo(editor);
            dialog.setVisible(true);
        } finally {
            filtering.close();
            dialog.dispose();
        }
        return selection[0];
    }

    private ListCellRenderer<? super String> commandPaletteRenderer() {
        return (list, value, index, selected, focused) -> {
            JPanel row = new JPanel(new BorderLayout(12, 0));
            row.setBorder(BorderFactory.createEmptyBorder(5, 9, 5, 9));
            row.setBackground(selected ? list.getSelectionBackground() : list.getBackground());
            JLabel name = new JLabel(value);
            name.setFont(list.getFont());
            name.setForeground(selected ? list.getSelectionForeground() : list.getForeground());
            row.add(name, BorderLayout.CENTER);
            String shortcut = commandPaletteShortcut(value);
            if (!shortcut.isEmpty()) {
                JLabel keys = new JLabel(shortcut);
                keys.setFont(list.getFont());
                keys.setForeground(name.getForeground());
                row.add(keys, BorderLayout.EAST);
            }
            return row;
        };
    }

    static String commandPaletteShortcut(String label) {
        boolean mac = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("mac");
        String mod = mac ? "⌘" : "Ctrl+";
        String shift = mac ? "⇧" : "Shift+";
        return switch (label == null ? "" : label) {
            case "Find in Files" -> shift + mod + "F";
            case "Go Back" -> mac ? "Ctrl+-" : "Alt+Left";
            case "Go Forward" -> mac ? "Ctrl+Shift+-" : "Alt+Right";
            case "Open File" -> mod + "O";
            case "Open Folder" -> shift + mod + "O";
            case "File Finder" -> mod + "P";
            case "Buffer Picker" -> mod + "B";
            case "Save Current Buffer" -> mod + "S";
            case "Close Current Buffer" -> mod + "W";
            case "Quit All" -> mod + "Q";
            case "Settings" -> mod + ",";
            case "Show Help" -> "F1";
            default -> "";
        };
    }


    boolean shouldSkipHiddenPath(File file) {
        if (file == null) {
            return true;
        }
        String path = file.getPath();
        if (".".equals(path) || "./".equals(path)) {
            return false;
        }
        return file.getName().startsWith(".");
    }


    public String showRegisters() {
        var registers = editor.registerManager.displayEntries();
        var rows = registers.stream().map(entry -> {
            var content = entry.content();
            String kind = content.isMacro() ? "Macro" : content.isLineWise() ? "Linewise" : "Characterwise";
            return new String[] {Character.toString(entry.key()), kind, content.displayText()};
        }).toList();
        var popup = new WorkbenchTablePopup(editor, "Registers", "", "No registers populated yet", rows,
            new String[] {"Register", "Type", "Contents"}, 85, 125, 515);
        if (!registers.isEmpty()) {
            popup.preview("Register Contents", row -> {
                var content = registers.get(row).content();
                return content.isMacro() ? content.displayText() : FileVersionPreview.bound(content.getText()).display();
            });
        }
        popup.showPopup(null);
        return "Showing registers";
    }


    public String showMarks() {
        FileBuffer buffer = editor.getCurrentBuffer();
        List<Character> marks = buffer == null ? List.of() : buffer.getMarks().keySet().stream().sorted().toList();
        var rows = marks.stream().map(mark -> {
            int offset = Math.min(buffer.getMark(mark), editor.writingArea.getDocument().getLength());
            return new String[] {Character.toString(mark), describeOffset(offset), markLinePreview(offset)};
        }).toList();
        var popup = new WorkbenchTablePopup(editor, "Marks", buffer == null ? "" : buffer.getDisplayName(),
            "No marks set in the current file", rows, new String[] {"Mark", "Line:Column", "Source Line"}, 80, 120, 525);
        int selected = popup.showPopup("Go to Mark");
        if (selected >= 0 && buffer == editor.getCurrentBuffer()) {
            var offset = buffer.getMark(marks.get(selected));
            if (offset != null) {
                editor.recordJumpPosition();
                editor.writingArea.setCaretPosition(Math.min(offset, editor.writingArea.getDocument().getLength()));
                editor.writingArea.requestFocusInWindow();
            }
        }
        return "Showing marks";
    }

    private String markLinePreview(int offset) {
        try {
            var area = editor.writingArea;
            int line = area.getLineOfOffset(offset);
            int start = area.getLineStartOffset(line);
            int length = area.getLineEndOffset(line) - start;
            return area.getDocument().getText(start, Math.min(length, 180)).strip() + (length > 180 ? "…" : "");
        } catch (BadLocationException unavailable) {
            return "";
        }
    }


    String trimForRegisterDisplay(String value) {
        String singleLine = value.replace("\n", "\\n");
        if (singleLine.length() > 80) {
            return singleLine.substring(0, 77) + "...";
        }
        return singleLine;
    }


    String describeOffset(int offset) {
        try {
            int line = editor.writingArea.getLineOfOffset(Math.min(offset, editor.writingArea.getText().length()));
            int col = offset - editor.writingArea.getLineStartOffset(line);
            return (line + 1) + ":" + (col + 1);
        } catch (BadLocationException e) {
            return "1:1";
        }
    }

}
