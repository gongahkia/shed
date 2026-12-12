package shed;

import javax.swing.SwingUtilities;
import java.awt.Desktop;
import java.awt.Dimension;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

final class TerminalController {
    private record ProfileChoice(String id, String displayName, List<String> command) {
        ProfileChoice {
            command = List.copyOf(command == null ? List.of() : command);
        }
    }

    private record DefaultProfile(ProfileChoice profile, String warning) {
    }

    private record TerminalTarget(File directory, RemoteWorkspaceSessionService.Connection remote,
                                  DevContainerSessionService.Connection container) {
        boolean local() { return remote == null && container == null; }
    }

    private record TerminalLaunch(String label, File directory, List<String> command, String message,
                                  TerminalLinkResolver.SourcePathMapper mapper, Map<String, String> environment) { }

    record WorkbenchSession(PtyTerminalPane terminal, String title, TerminalTarget target, String profile) { }

    private final Texteditor editor;
    private final AgentTerminalRequests agentRequests;
    private final WorkbenchTerminal workbench;
    private EditorPane lastAgentTerminal;

    TerminalController(Texteditor editor) {
        this.editor = editor;
        workbench = new WorkbenchTerminal(editor);
        agentRequests=new AgentTerminalRequests(editor);
    }

    public String openTerminal() {
        return openDefaultTerminal(WindowLayoutNode.Orientation.VERTICAL, null);
    }

    String openWorkbenchTerminal(boolean popup) {
        if (editor.toolWindowHost == null || editor.closingDown) return "Terminal is available when the workspace is ready";
        // A launch without an editor split orientation creates the workbench session.
        String result = workbench.session() == null ? openDefaultTerminal(null, null) : "Terminal shown";
        if (popup) workbench.showPopup();
        else workbench.showDock();
        return result;
    }

    WorkbenchTerminal workbench() { return workbench; }

    String newWorkbenchTerminal() {
        if (editor.toolWindowHost == null || editor.closingDown) return "Terminal is available when the workspace is ready";
        var previous = workbench.activeTab();
        String result = openDefaultTerminal(null, null);
        if (previous != workbench.activeTab()) {
            if (workbench.popup() == null) workbench.showDock();
            else workbench.showPopup();
        }
        return result;
    }

    String changeWorkbenchShell(String value, BuiltInTerminalProfiles.Profile selected) {
        var tab = workbench.activeTab();
        if (tab == null || editor.closingDown) return "Terminal is closed";
        var session = tab.session();
        if (value.equalsIgnoreCase(session.profile())) {
            return editor.settingsApplication.update("terminal.default.profile", value);
        }
        if (session.terminal().hasChildProcesses() && !workbench.confirmShellSwitch()) return "Terminal shell switch cancelled";
        if (tab != workbench.activeTab() || editor.closingDown) return "Terminal changed before the shell could be switched";
        ProfileChoice profile = selected == null ? null : new ProfileChoice(value, selected.displayName(), selected.command());
        TerminalTarget target = session.target();
        if (target.local()) {
            target = new TerminalTarget(session.terminal().currentWorkingDirectory().toFile(), null, null);
        } else if (!target.equals(terminalTarget(target.directory()))) {
            return "Terminal shell switch requires its original workspace connection";
        }
        PtyTerminalPane replacement;
        TerminalLaunch launch;
        try {
            launch = terminalLaunch(profile, null, target);
            replacement = startPty(launch.directory(), launch.command(), launch.mapper(), launch.environment());
        } catch (IOException failure) {
            return "Could not switch terminal shell: " + safeMessage(failure);
        }
        String saved = editor.settingsApplication.update("terminal.default.profile", value);
        if (saved.startsWith("Error")) {
            replacement.close();
            return saved;
        }
        if (!workbench.replaceSession(tab, new WorkbenchSession(replacement, workbenchTitle(launch), target, value))) {
            replacement.close();
            return "Terminal changed before the shell could be switched";
        }
        return "Terminal switched to " + (profile == null ? ShellCommand.displayName(launch.command().getFirst()) : profile.displayName());
    }

    String openDirect(String label, File workingDirectory, List<String> command) {
        return openDirect(label, workingDirectory, command, null);
    }

    String openDirect(String label, File workingDirectory, List<String> command, TerminalLinkResolver.SourcePathMapper sourcePathMapper) {
        String normalizedLabel = label == null || label.isBlank() ? "Terminal" : label.trim();
        Map<String, String> environment = workingDirectory == null ? Map.of() : editor.toolchainService.environment(workingDirectory.toPath());
        return openTerminal(normalizedLabel, workingDirectory, command, "Terminal opened with " + normalizedLabel, sourcePathMapper,
            WindowLayoutNode.Orientation.VERTICAL, environment);
    }

    CommandResult runAgentCommand(String agent,AgentCommandPlan.Command command,AsyncJobService.JobToken token)throws Exception{
        if(SwingUtilities.isEventDispatchThread())throw new IllegalStateException("Wait for terminal commands off the EDT");
        var pane=new java.util.concurrent.atomic.AtomicReference<PtyTerminalPane>();
        var begin=new java.util.concurrent.FutureTask<java.util.concurrent.CompletableFuture<CommandResult>>(() -> {
            if(token.isCancelled()||editor.closingDown)throw new java.util.concurrent.CancellationException();
            if(!editor.configManager.getTerminalShellIntegrationEnabled())throw new IllegalArgumentException("Enable terminal.shell.integration before running agent commands");
            var selected=resolveDefaultProfile();
            List<String> shell=selected.profile()==null?ShellCommand.interactiveCommand():selected.profile().command();
            AgentTerminalCommand.quotedLine(shell.getFirst(),command.argv());
            if(!command.directory().toFile().isDirectory())throw new IllegalArgumentException("Approved command directory is unavailable");
            if(lastAgentTerminal!=null&&editor.editorPanes.contains(lastAgentTerminal)&&lastAgentTerminal.getTerminalPane()!=null&&lastAgentTerminal.getTerminalPane().reusableForAgent(command.directory(),shell.getFirst())){
                editor.activateEditorPane(lastAgentTerminal);lastAgentTerminal.getTerminalPane().requestFocusInWindow();
            }else{
                String opened=openTerminal("Terminal",command.directory().toFile(),shell,"Terminal opened",null,WindowLayoutNode.Orientation.VERTICAL,editor.toolchainService.environment(command.directory()));
                if(!opened.equals("Terminal opened"))throw new java.io.IOException(opened);
                lastAgentTerminal=editor.getActivePane();
            }
            var terminal=editor.getActivePane().getTerminalPane();pane.set(terminal);
            editor.agentPresence();return terminal.typeAgentCommand(command.argv(),agent,command.timeoutSeconds());
        });
        SwingUtilities.invokeLater(begin);
        token.onCancel(()->SwingUtilities.invokeLater(()->{var terminal=pane.get();if(terminal!=null)terminal.cancelAgentCommand();}));
        var result=begin.get().get();
        if(result.stderr.equals("Human took terminal control")||result.stderr.equals("Agent terminal command cancelled"))throw new java.util.concurrent.CancellationException(result.stderr);
        return result;
    }

    String handle(String argument) {
        String value = argument == null ? "" : argument.trim();
        if (value.isEmpty()) return openTerminal();
        if ("dock".equalsIgnoreCase(value)) return openWorkbenchTerminal(false);
        if ("popout".equalsIgnoreCase(value)) return openWorkbenchTerminal(true);
        if ("new".equalsIgnoreCase(value)) return newWorkbenchTerminal();
        if ("list".equalsIgnoreCase(value) || "profiles".equalsIgnoreCase(value) || "status".equalsIgnoreCase(value)) return showProfiles();
        if ("commands".equalsIgnoreCase(value) || "history".equalsIgnoreCase(value)) return showShellEvents();
        if ("cwd".equalsIgnoreCase(value)) return showDetectedDirectory();
        if ("split".equalsIgnoreCase(value) || value.regionMatches(true, 0, "split ", 0, 6)) {
            WindowLayoutNode.Orientation orientation = splitOrientation(value.length() == 5 ? "" : value.substring(6));
            if (orientation == null) return "Usage: :terminal split <side|bottom>";
            String placement = orientation == WindowLayoutNode.Orientation.HORIZONTAL ? "side" : "bottom";
            return openDefaultTerminal(orientation, "Terminal opened in " + placement + " split");
        }
        String profile = value.regionMatches(true, 0, "profile ", 0, 8) ? value.substring(8).trim() : value;
        if (profile.isBlank()) return "Usage: :terminal [list|commands|cwd|split <side|bottom>|profile <builtin:id|id>]";
        if ("system".equalsIgnoreCase(profile)) return openSelectedTerminal(null, WindowLayoutNode.Orientation.VERTICAL, null);
        BuiltInTerminalProfiles.Profile builtIn = BuiltInTerminalProfiles.resolve(profile, BuiltInTerminalProfiles.detect());
        if (builtIn != null) return openTerminal(builtIn);
        return "Terminal profile not found: " + profile;
    }

    private String openTerminal(BuiltInTerminalProfiles.Profile profile) {
        return openSelectedTerminal(new ProfileChoice("builtin:" + profile.id(), profile.displayName(), profile.command()),
            WindowLayoutNode.Orientation.VERTICAL, null);
    }

    private String openDefaultTerminal(WindowLayoutNode.Orientation orientation, String defaultMessage) {
        DefaultProfile selected = resolveDefaultProfile();
        String result = openSelectedTerminal(selected.profile(), orientation, defaultMessage);
        return selected.warning().isBlank() ? result : result + "; " + selected.warning();
    }

    String openProjectTerminal(java.nio.file.Path root){var selected=resolveDefaultProfile();return openSelectedTerminal(selected.profile(),WindowLayoutNode.Orientation.VERTICAL,null,root.toFile());}
    private String openSelectedTerminal(ProfileChoice profile, WindowLayoutNode.Orientation orientation, String defaultMessage) {
        return openSelectedTerminal(profile,orientation,defaultMessage,resolveTerminalStartDirectory());
    }
    private String openSelectedTerminal(ProfileChoice profile,WindowLayoutNode.Orientation orientation,String defaultMessage,File startDirectory){
        TerminalTarget target = terminalTarget(startDirectory);
        try {
            TerminalLaunch launch = terminalLaunch(profile, defaultMessage, target);
            if (orientation == null) {
                PtyTerminalPane terminal = startPty(launch.directory(), launch.command(), launch.mapper(), launch.environment());
                workbench.addSession(new WorkbenchSession(terminal, workbenchTitle(launch), target,
                    profile == null ? "system" : profile.id()));
                return launch.message();
            }
            return openTerminal(launch.label(), launch.directory(), launch.command(), launch.message(),
                launch.mapper(), orientation, launch.environment());
        } catch (IOException error) {
            return error.getMessage();
        }
    }

    private TerminalTarget terminalTarget(File directory) {
        var remote = editor.remoteWorkspaceSessions == null ? null : editor.remoteWorkspaceSessions.connectionFor(directory.toPath());
        var container = remote != null || editor.devContainerSessions == null ? null : editor.devContainerSessions.connectionFor(directory.toPath());
        return new TerminalTarget(directory, remote, container);
    }

    private TerminalLaunch terminalLaunch(ProfileChoice profile, String defaultMessage, TerminalTarget target) throws IOException {
        File startDirectory = target.directory();
        String label = profile == null ? "Terminal" : profile.displayName();
        List<String> command = profile == null ? ShellCommand.interactiveCommand() : profile.command();
        String message = profile == null ? (defaultMessage == null ? "Terminal opened" : defaultMessage)
            : "Terminal opened with " + profile.id();
        var remoteConnection = target.remote();
        if (remoteConnection != null) {
            try {
                List<String> invocation = remoteConnection.terminalInvocation(startDirectory.toPath(), profile == null ? List.of() : command);
                String remoteLabel = "Remote " + remoteConnection.id() + " — " + label;
                String remoteMessage = profile == null ? "Remote terminal opened: " + remoteConnection.id()
                    : "Remote terminal opened with " + profile.id();
                return new TerminalLaunch(remoteLabel, remoteConnection.localRoot().toFile(), invocation, remoteMessage,
                    remoteConnection.sourcePathMapper(startDirectory.toPath()), Map.of());
            } catch (Exception error) {
                throw new IOException("Remote terminal unavailable: " + safeMessage(error), error);
            }
        }
        var connection = target.container();
        if (connection == null) {
            return new TerminalLaunch(label, startDirectory, command, message, null,
                editor.toolchainService.environment(startDirectory.toPath()));
        }
        try {
            List<String> invocation = DevContainerRuntime.terminalInvocation(connection.workspace(), profile == null
                ? DevContainerRuntime.defaultTerminalCommand() : command);
            String containerLabel = "Dev Container — " + label;
            String containerMessage = profile == null ? "Dev Container terminal opened" : "Dev Container terminal opened with "
                + profile.id();
            return new TerminalLaunch(containerLabel, connection.workspace().toFile(), invocation, containerMessage,
                connection.sourcePathMapper(), Map.of());
        } catch (IOException error) {
            throw new IOException("Dev Container terminal unavailable: " + error.getMessage(), error);
        }
    }

    private PtyTerminalPane startPty(File directory, List<String> command, TerminalLinkResolver.SourcePathMapper mapper,
                                     Map<String, String> environment) throws IOException {
        return PtyTerminalPane.open(directory, editor.configManager, editor.resolveTerminalFont(), command, this::openTerminalLink,
            mapper, withAgentAccess(environment));
    }

    /** A coding CLI started here can ask to control this window (TerminalAgentAccess); the launch's own environment wins. */
    private Map<String, String> withAgentAccess(Map<String, String> environment) {
        var access = editor.terminalAgentAccess.environment();
        var merged = new java.util.LinkedHashMap<>(access);
        if (environment != null) merged.putAll(environment);
        // Keep `shed` reachable when the launch sets its own PATH (e.g. a toolchain).
        if (access.containsKey("PATH") && environment != null && environment.containsKey("PATH")) {
            String bin = access.get("PATH").split(java.util.regex.Pattern.quote(java.io.File.pathSeparator), 2)[0];
            merged.put("PATH", bin + java.io.File.pathSeparator + environment.get("PATH"));
        }
        return merged;
    }

    private static String workbenchTitle(TerminalLaunch launch) {
        return "Terminal".equals(launch.label()) ? ShellCommand.displayName(launch.command().getFirst()) : launch.label();
    }

    private String openTerminal(String label, File startDirectory, List<String> command, String successMessage) {
        return openTerminal(label, startDirectory, command, successMessage, null);
    }

    private String openTerminal(String label, File startDirectory, List<String> command, String successMessage,
                                TerminalLinkResolver.SourcePathMapper sourcePathMapper) {
        return openTerminal(label, startDirectory, command, successMessage, sourcePathMapper, WindowLayoutNode.Orientation.VERTICAL);
    }

    private String openTerminal(String label, File startDirectory, List<String> command, String successMessage,
                                TerminalLinkResolver.SourcePathMapper sourcePathMapper, WindowLayoutNode.Orientation orientation) {
        return openTerminal(label, startDirectory, command, successMessage, sourcePathMapper, orientation, Map.of());
    }

    private String openTerminal(String label, File startDirectory, List<String> command, String successMessage,
                                TerminalLinkResolver.SourcePathMapper sourcePathMapper, WindowLayoutNode.Orientation orientation,
                                Map<String, String> toolchainEnvironment) {
        List<String> actualCommand = command == null || command.isEmpty() ? ShellCommand.interactiveCommand() : command;
        String title = nextTerminalTitle("Terminal".equals(label) ? ShellCommand.displayName(actualCommand.getFirst()) : label);
        PtyTerminalPane terminalPane;
        try {
            terminalPane = startPty(startDirectory, actualCommand, sourcePathMapper, toolchainEnvironment);
        } catch (IOException e) {
            return "Terminal failed: " + e.getMessage();
        }

        FileBuffer termBuffer = FileBuffer.createScratch(title, "");
        editor.buffers.add(termBuffer);

        EditorPane activePane = editor.getActivePane();
        if (activePane == null) {
            terminalPane.close();
            return "No active window";
        }
        Dimension size = editor.getSize();
        EditorPane terminalEditorPane = editor.createEditorPane(size);
        terminalEditorPane.setBuffer(termBuffer);
        terminalEditorPane.setTerminalPane(terminalPane);
        installTerminalActivationListeners(terminalEditorPane, terminalPane);
        editor.editorPanes.add(terminalEditorPane);
        if (editor.windowLayoutRoot == null) {
            editor.windowLayoutRoot = WindowLayoutNode.leaf(activePane);
        }
        editor.windowLayoutRoot.splitLeaf(activePane, terminalEditorPane, orientation, false, 0.5);
        editor.ptyTerminalPanes.put(termBuffer, terminalPane);
        terminalPane.onExit(() -> SwingUtilities.invokeLater(() -> closeExitedTerminal(termBuffer)));
        editor.renderWindowLayout();
        editor.activateEditorPane(terminalEditorPane);
        editor.setMode(EditorMode.INSERT);
        terminalPane.requestFocusInWindow();
        return successMessage;
    }

    static WindowLayoutNode.Orientation splitOrientation(String placement) {
        if (placement == null) return null;
        return switch (placement.trim().toLowerCase(java.util.Locale.ROOT)) {
            case "side" -> WindowLayoutNode.Orientation.HORIZONTAL;
            case "bottom" -> WindowLayoutNode.Orientation.VERTICAL;
            default -> null;
        };
    }


    File resolveTerminalStartDirectory() {
        FileBuffer buffer = editor.getCurrentBuffer();
        if (buffer != null && buffer.getFile() != null && buffer.getFile().getParentFile() != null) {
            return buffer.getFile().getParentFile();
        }
        return new File(".");
    }


    void closeTerminalSession(FileBuffer buffer) {
        if(lastAgentTerminal!=null&&lastAgentTerminal.getBuffer()==buffer)lastAgentTerminal=null;
        if (buffer == null) {
            return;
        }
        PtyTerminalPane terminalPane = editor.ptyTerminalPanes.remove(buffer);
        if (terminalPane != null) {
            terminalPane.close();
        }
    }


    Map<String,Object> agentRequest(String owner,String action,String id,String agent,String body,java.util.function.BooleanSupplier authorized){return agentRequests.action(owner,action,id,agent,body,authorized);}
    AgentCommandAllowList agentCommandAllowList(){return agentRequests.allowList();}
    void revokeDelegatedRequests(String session){agentRequests.revokeDelegated(session);}
    void revokeAgentRequests(String owner){agentRequests.revoke(owner);}

    void closeAllTerminalSessions() {
        agentRequests.close();lastAgentTerminal=null;
        workbench.close();
        for (PtyTerminalPane terminalPane : new ArrayList<>(editor.ptyTerminalPanes.values())) {
            terminalPane.close();
        }
        editor.ptyTerminalPanes.clear();
        for (EditorPane pane : editor.editorPanes) {
            pane.closeTerminalPane();
        }
    }


    List<Map<String, Object>> serializeSessionMetadata() {
        List<Map<String, Object>> states = new ArrayList<>();
        for (int index = 0; index < editor.editorPanes.size(); index++) {
            EditorPane pane = editor.editorPanes.get(index);
            PtyTerminalPane terminalPane = pane == null ? null : pane.getTerminalPane();
            if (terminalPane == null) {
                continue;
            }
            TerminalSessionState state = new TerminalSessionState(index, terminalPane.getWorkingDirectory().getAbsolutePath());
            states.add(state.toMap());
        }
        return states;
    }


    TerminalRestoreResult restoreSessionMetadata(Object value) {
        TerminalSessionState.ParseResult parsed = TerminalSessionState.parseAll(value);
        int restored = 0;
        int unavailable = 0;
        int ignored = parsed.ignored();
        for (TerminalSessionState state : parsed.states()) {
            if (state.paneIndex() >= editor.editorPanes.size()) {
                ignored++;
                continue;
            }
            EditorPane pane = editor.editorPanes.get(state.paneIndex());
            if (!editor.configManager.getTerminalSessionRestoreEnabled()) {
                installUnavailableTerminal(pane, state, "terminal.session.restore is disabled");
                unavailable++;
                continue;
            }
            File workingDirectory = new File(state.workingDirectory());
            if (!workingDirectory.isDirectory()) {
                installUnavailableTerminal(pane, state, "saved working directory is unavailable");
                unavailable++;
                continue;
            }
            try {
                installRestoredTerminal(pane, workingDirectory);
                restored++;
            } catch (IOException | SecurityException error) {
                installUnavailableTerminal(pane, state, "fresh shell could not start: " + safeMessage(error));
                unavailable++;
            }
        }
        if (restored > 0) {
            editor.renderWindowLayout();
        }
        return new TerminalRestoreResult(restored, unavailable, ignored);
    }


    private void installRestoredTerminal(EditorPane pane, File workingDirectory) throws IOException {
        PtyTerminalPane terminalPane = PtyTerminalPane.open(workingDirectory, editor.configManager, editor.resolveTerminalFont(),
            ShellCommand.interactiveCommand(), this::openTerminalLink, null, withAgentAccess(Map.of()));
        FileBuffer terminalBuffer = FileBuffer.createScratch(nextTerminalTitle("Terminal"), "");
        editor.buffers.add(terminalBuffer);
        pane.setBuffer(terminalBuffer);
        pane.setLargeFileProjection(null);
        pane.setTerminalPane(terminalPane);
        installTerminalActivationListeners(pane, terminalPane);
        editor.ptyTerminalPanes.put(terminalBuffer, terminalPane);
        terminalPane.onExit(() -> SwingUtilities.invokeLater(() -> closeExitedTerminal(terminalBuffer)));
    }


    private void installUnavailableTerminal(EditorPane pane, TerminalSessionState state, String reason) {
        String content = "Terminal session not restored\n\nWorking directory: " + state.workingDirectory()
            + "\nReason: " + reason
            + "\n\nOnly the terminal pane working directory is session metadata. Commands, shell arguments, scrollback, and process state are never saved or replayed.";
        FileBuffer notice = FileBuffer.createScratch("[terminal not restored]", content);
        editor.buffers.add(notice);
        editor.loadBufferIntoPane(pane, notice, 0);
    }


    private String nextTerminalTitle(String label) {
        return "[" + label + " " + (editor.terminalBufferCounter++) + "]";
    }

    private String showProfiles() {
        DefaultProfile defaultProfile = resolveDefaultProfile();
        String configuredDefault = editor.configManager.getTerminalDefaultProfile();
        StringBuilder output = new StringBuilder("Terminal Profiles\n\nConfigured default: ").append(configuredDefault).append("\nResolved default: ")
            .append(defaultProfile.profile() == null ? String.join(" ", ShellCommand.interactiveCommand())
                : defaultProfile.profile().id() + " -> " + String.join(" ", defaultProfile.profile().command())).append("\n");
        if (!defaultProfile.warning().isBlank()) output.append("Warning: ").append(defaultProfile.warning()).append("\n");
        List<BuiltInTerminalProfiles.Profile> builtIns = BuiltInTerminalProfiles.detect();
        if (builtIns.isEmpty()) {
            output.append("\nNo standard shell profiles were detected.\n");
        } else {
            output.append("\nBuilt in:\n");
            for (BuiltInTerminalProfiles.Profile profile : builtIns) {
                output.append("  builtin:").append(profile.id()).append("  ").append(profile.displayName())
                    .append(" -> ").append(String.join(" ", profile.command())).append("\n");
            }
        }
        output.append("\nShell integration: ").append(editor.configManager.getTerminalShellIntegrationEnabled()
            ? "enabled for newly opened Bash, Zsh, Fish, and PowerShell terminals" : "disabled").append(".\n");
        File startDirectory = resolveTerminalStartDirectory();
        RemoteWorkspaceSessionService.Connection remote = editor.remoteWorkspaceSessions == null
            ? null : editor.remoteWorkspaceSessions.connectionFor(startDirectory.toPath());
        DevContainerSessionService.Connection container = editor.devContainerSessions == null
            ? null : editor.devContainerSessions.connectionFor(startDirectory.toPath());
        if (remote != null) {
            output.append("New terminals for this file use remote session: ").append(remote.id()).append(".\n");
        } else if (container != null) {
            output.append("New terminals for this file use its connected Dev Container.\n");
        } else {
            output.append("New terminals for this file use the local host.\n");
        }
        output.append("Use :terminal commands, :terminal cwd, or :terminal profile <builtin:id>.\n");
        editor.showScratchBuffer("[terminal profiles]", output.toString());
        return "Showing terminal profiles";
    }

    private DefaultProfile resolveDefaultProfile() {
        String configured = editor.configManager.getTerminalDefaultProfile();
        if ("system".equalsIgnoreCase(configured)) return new DefaultProfile(null, "");
        BuiltInTerminalProfiles.Profile builtIn = BuiltInTerminalProfiles.resolve(configured, BuiltInTerminalProfiles.detect());
        if (builtIn != null) return new DefaultProfile(new ProfileChoice("builtin:" + builtIn.id(), builtIn.displayName(), builtIn.command()), "");
        return new DefaultProfile(null, "Configured terminal.default.profile '" + configured + "' is unavailable; used system shell");
    }

    private String showShellEvents() {
        PtyTerminalPane pane = currentTerminal();
        if (pane == null) return "The active pane is not a terminal";
        if (!pane.hasShellIntegration()) return "Shell integration is unavailable for this terminal";
        StringBuilder output = new StringBuilder("Terminal Command Events\n\n");
        for (TerminalShellIntegrationTracker.Event event : pane.shellIntegrationEvents()) {
            output.append(event.at()).append("  ").append(event.type()).append("  ").append(event.value()).append("\n");
        }
        if (output.toString().endsWith("\n\n")) output.append("No shell events detected yet.\n");
        editor.showScratchBuffer("[terminal commands]", output.toString());
        return "Showing terminal command events";
    }

    private String showDetectedDirectory() {
        PtyTerminalPane pane = currentTerminal();
        if (pane == null) return "The active pane is not a terminal";
        String directory = pane.detectedWorkingDirectory();
        return directory == null ? "The terminal has not reported a working directory" : "Terminal working directory: " + directory;
    }

    private PtyTerminalPane currentTerminal() {
        FileBuffer buffer = editor.getCurrentBuffer();
        PtyTerminalPane split = buffer == null ? null : editor.ptyTerminalPanes.get(buffer);
        return split != null ? split : workbench.session();
    }

    private void openTerminalLink(TerminalLinkResolver.Link link) {
        if (link instanceof TerminalLinkResolver.SourceLink source) {
            openTerminalSource(source);
        } else if (link instanceof TerminalLinkResolver.BrowserLink browser) {
            openTerminalBrowserLink(browser);
        }
    }

    private void openTerminalSource(TerminalLinkResolver.SourceLink source) {
        if (!Files.isRegularFile(source.path())) {
            editor.showMessage("Terminal source link is no longer available: " + source.path());
            return;
        }
        editor.recordJumpPosition();
        editor.openFileAtAsync(source.path().toFile(), source.line(), source.column(),
            "Opened terminal source link: " + source.path().getFileName());
    }

    private void openTerminalBrowserLink(TerminalLinkResolver.BrowserLink browser) {
        if (!Desktop.isDesktopSupported() || !Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
            editor.showMessage("Browser links are unavailable on this desktop");
            return;
        }
        try {
            Desktop.getDesktop().browse(browser.uri());
            editor.showMessage("Opened terminal URL: " + browser.uri());
        } catch (IOException | SecurityException error) {
            String detail = error.getMessage();
            editor.showMessage("Could not open terminal URL: "
                + (detail == null || detail.isBlank() ? error.getClass().getSimpleName() : detail));
        }
    }


    private String safeMessage(Exception error) {
        String message = error.getMessage();
        return message == null || message.isBlank() ? error.getClass().getSimpleName() : message;
    }


    void closeExitedTerminal(FileBuffer buffer) {
        if (buffer == null || !editor.ptyTerminalPanes.containsKey(buffer)) {
            return;
        }
        List<EditorPane> panes = new ArrayList<>();
        for (EditorPane pane : editor.editorPanes) {
            if (pane.getBuffer() == buffer) {
                panes.add(pane);
            }
        }
        if (panes.isEmpty()) {
            closeTerminalSession(buffer);
            editor.buffers.remove(buffer);
            editor.releaseClosedBufferResources(buffer);
            return;
        }
        for (EditorPane pane : panes) {
            if (!editor.editorPanes.contains(pane)) {
                continue;
            }
            if (editor.editorPanes.size() > 1) {
                editor.closePane(pane);
                continue;
            }
            closeTerminalSession(buffer);
            editor.buffers.remove(buffer);
            editor.releaseClosedBufferResources(buffer);
            FileBuffer replacement = editor.buffers.isEmpty() ? null : editor.buffers.get(0);
            if (replacement == null) {
                editor.openEmptyBuffer();
            } else {
                editor.loadBufferIntoPane(pane, replacement, 0);
            }
        }
        editor.buffers.remove(buffer);
        editor.releaseClosedBufferResources(buffer);
        editor.currentBufferIndex = editor.buffers.isEmpty() ? -1 : Math.min(Math.max(0, editor.currentBufferIndex), editor.buffers.size() - 1);
        editor.showMessage("Terminal exited");
    }


    void installTerminalActivationListeners(EditorPane pane, PtyTerminalPane terminalPane) {
        if (pane == null || terminalPane == null) {
            return;
        }
        terminalPane.getInputComponent().addFocusListener(new java.awt.event.FocusAdapter() {
            @Override
            public void focusGained(java.awt.event.FocusEvent e) {
                editor.activateEditorPane(pane);
            }
        });
        terminalPane.getInputComponent().addMouseListener(new java.awt.event.MouseAdapter() {
            @Override
            public void mousePressed(java.awt.event.MouseEvent e) {
                terminalPane.requestFocusInWindow();
            }
        });
    }


    record TerminalRestoreResult(int restored, int unavailable, int ignored) {
        TerminalRestoreResult {
            if (restored < 0 || unavailable < 0 || ignored < 0) {
                throw new IllegalArgumentException("terminal restore counts must be non-negative");
            }
        }

        String summary() {
            if (restored == 0 && unavailable == 0 && ignored == 0) {
                return "";
            }
            List<String> parts = new ArrayList<>();
            if (restored > 0) {
                parts.add(restored + " fresh terminal " + (restored == 1 ? "shell" : "shells"));
            }
            if (unavailable > 0) {
                parts.add(unavailable + " terminal " + (unavailable == 1 ? "pane was" : "panes were") + " not restored");
            }
            if (ignored > 0) {
                parts.add(ignored + " invalid terminal " + (ignored == 1 ? "entry" : "entries") + " ignored");
            }
            return " (" + String.join("; ", parts) + ")";
        }
    }

}
