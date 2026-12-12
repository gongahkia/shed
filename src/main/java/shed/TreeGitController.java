package shed;

import javax.swing.*;
import java.awt.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class TreeGitController {
    private static final int FILE_FINDER_LIMIT = 200_000;
    private enum InteractiveGitView { BRANCHES, LOG }

    private final Texteditor editor;
    private File treeWorkingDirectory;
    private File cachedGitRoot;
    private File cachedGitWorkingDirectory;
    private boolean cachedGitRootResolved;
    private int gitContextJobId = -1;
    private final ProjectFileScanner projectFileScanner;
    private final Map<Path, WorkspaceIndexService> finderIndexes = new java.util.concurrent.ConcurrentHashMap<>();
    private int finderJobId = -1;
    private long finderRequest;
    private FileBuffer interactiveGitBuffer;
    private File interactiveGitRoot;
    private InteractiveGitView interactiveGitView;
    private int gitGutterJobId = -1;
    private long gitGutterGeneration;

    TreeGitController(Texteditor editor) {
        this.editor = editor;
        this.projectFileScanner = new ProjectFileScanner();
        this.interactiveGitBuffer = null;
        this.interactiveGitRoot = null;
        this.interactiveGitView = null;
    }

    void warmFinderIndex(Path root) {
        if (root == null || !editor.configManager.getWorkspaceIndexEnabled() || editor.asyncJobService == null) return;
        Path normalized = root.toAbsolutePath().normalize();
        editor.asyncJobService.submit("index project files", token -> {
            WorkspaceIndexService index = finderIndexes.computeIfAbsent(normalized,
                ignored -> new WorkspaceIndexService(Path.of(editor.configManager.getShedDirectoryPath(), "workspace-index")));
            return index.recover(true, normalized, token::isCancelled, WorkspaceIndexService.Observer.NO_OP);
        }, (job, result, error) -> {
            if (error != null && !editor.closingDown) editor.showMessage("Project index failed: " + error.getMessage());
        });
    }

    public String showFileFinder() {
        List<Path> roots = editor.workspaceController.roots();
        if (roots.isEmpty()) roots = List.of(inferredProjectRoot());
        roots = roots.stream().map(path -> path.toAbsolutePath().normalize()).distinct().toList();
        if (finderJobId >= 0) editor.asyncJobService.cancel(finderJobId);
        finderJobId = -1;
        long request = ++finderRequest;
        List<Path> scanRoots = roots;
        boolean useIndex = editor.configManager.getWorkspaceIndexEnabled();
        finderJobId = editor.asyncJobService.submit("project files", token -> scanFinderFiles(scanRoots, useIndex, token::isCancelled),
            (snapshot, files, error) -> {
                if (editor.closingDown || request != finderRequest) return;
                finderJobId = -1;
                if (snapshot.getStatus() == AsyncJobService.Status.CANCELLED) return;
                if (error != null || files == null) {
                    editor.showMessage("File finder scan failed: " + (error == null ? "unknown error" : error.getMessage()));
                    return;
                }
                editor.showMessage(openFinder(files));
            });
        return "Scanning project files…";
    }

    /** Project-relative files an agent may read, as the agent file finder lists them; at most limit. */
    List<String> agentProjectFiles(Path root,int limit,ProjectFileScanner.Cancellation cancelled){
        var result=new ArrayList<String>();var scan=projectFileScanner.scan(root,root,Math.max(limit,1),cancelled);
        for(String name:scan.files()){if(cancelled.isCancelled()||result.size()>=limit)break;try{Path path=WorkspacePaths.resolve(root,name);AgentWorkbenchUi.projectPolicy().checkPath(root.relativize(path),AgentPolicy.Capability.READ);result.add(name.replace('\\','/'));}catch(RuntimeException hidden){}}
        return result;
    }

    String showAgentFileFinder(Path root,java.util.function.BooleanSupplier current) {
        long request=++finderRequest;
        if(finderJobId>=0)editor.asyncJobService.cancel(finderJobId);
        finderJobId=editor.asyncJobService.submit("authorized project files",token->{
            var files=new LinkedHashMap<String,File>();var scan=projectFileScanner.scan(root,root,10000,token::isCancelled);
            for(String name:scan.files()) {if(token.isCancelled())break;try{Path path=WorkspacePaths.resolve(root,name);AgentWorkbenchUi.projectPolicy().checkPath(root.relativize(path),AgentPolicy.Capability.READ);files.put(name,path.toFile());}catch(WorkspaceApiException excluded){ }}
            return files;
        },(job,files,error)->{if(request!=finderRequest||editor.closingDown||!current.getAsBoolean())return;finderJobId=-1;if(error!=null){editor.showMessage("Project file picker unavailable");return;}editor.showMessage(openFinder(files));});
        return "Scanning authorized project files…";
    }

    private Path inferredProjectRoot() {
        FileBuffer buf = editor.getCurrentBuffer();
        File baseDir = buf != null && buf.getFile() != null ? buf.getFile().getParentFile() : new File(".");
        if (baseDir == null) baseDir = new File(".");
        for (File probe = baseDir; probe != null; probe = probe.getParentFile()) {
            if (new File(probe, ".git").exists()) return probe.toPath();
        }
        return baseDir.toPath();
    }

    private Map<String, File> scanFinderFiles(List<Path> roots, boolean useIndex, ProjectFileScanner.Cancellation cancellation) {
        Map<String, File> files = new LinkedHashMap<>();
        for (Path root : roots) {
            List<String> relativeFiles = null;
            if (useIndex) {
                WorkspaceIndexService index = finderIndexes.computeIfAbsent(root,
                    ignored -> new WorkspaceIndexService(Path.of(editor.configManager.getShedDirectoryPath(), "workspace-index")));
                WorkspaceIndexService.BuildResult result = index.recover(true, root, cancellation::isCancelled,
                    WorkspaceIndexService.Observer.NO_OP);
                if (result.index() != null && result.status().state() == WorkspaceIndexService.State.READY) {
                    relativeFiles = result.index().entries().stream().limit(FILE_FINDER_LIMIT - files.size())
                        .map(WorkspaceIndexService.Entry::relativePath).toList();
                }
            }
            if (relativeFiles == null) relativeFiles = GitProjectFileListing.list(root, FILE_FINDER_LIMIT - files.size(), cancellation);
            if (relativeFiles == null) {
                ProjectFileScanner.ScanResult scan = projectFileScanner.scan(root, root, FILE_FINDER_LIMIT - files.size(), cancellation);
                if (scan.cancelled()) return Map.of();
                relativeFiles = scan.files();
            }
            if (cancellation.isCancelled()) return Map.of();
            for (String relative : relativeFiles) {
                String label = roots.size() == 1 ? relative : root.getFileName() + File.separator + relative;
                if (files.containsKey(label)) label = root + File.separator + relative;
                files.put(label, root.resolve(relative).toFile());
            }
            if (files.size() >= FILE_FINDER_LIMIT) break;
        }
        return files;
    }

    void closeFinderIndexes() {
        finderIndexes.values().forEach(WorkspaceIndexService::close);
        finderIndexes.clear();
    }

    private String openFinder(Map<String, File> files) {
        return editor.paletteController.showFilePicker("Find File", files);
    }


    void collectProjectFiles(File dir, String rootPath, List<String> result, int limit) {
        if (dir == null || rootPath == null || result.size() >= limit) {
            return;
        }
        int remaining = limit - result.size();
        ProjectFileScanner.ScanResult scan = projectFileScanner.scan(dir.toPath(), Path.of(rootPath), remaining, ProjectFileScanner.Cancellation.NONE);
        result.addAll(scan.files());
    }


    public String showFolderFinder() {
        File selection = chooseWithNavigator(JFileChooser.DIRECTORIES_ONLY, null, "Select Folder");
        if (selection == null) {
            return "Folder finder cancelled";
        }
        if (!selection.isDirectory()) {
            return "Not a folder: " + selection.getPath();
        }
        return showFileFinderFromFolder(selection);
    }

    String openFolder() {
        File selection = chooseWithNavigator(JFileChooser.DIRECTORIES_ONLY, null, "Open Folder");
        if (selection == null) {
            return "Open folder cancelled";
        }
        if (!selection.isDirectory()) {
            return "Not a folder: " + selection.getPath();
        }
        return editor.workspaceController.addDirectory(selection, true);
    }


    String showFileFinderFromFolder(File folder) {
        File selection = chooseWithNavigator(JFileChooser.FILES_ONLY, folder, "Open File in " + folder.getPath());
        if (selection == null) {
            return "Folder selected: " + folder.getPath();
        }
        if (!selection.isFile()) {
            return "Not a file: " + selection.getPath();
        }

        editor.openFileAsync(selection);
        return "Opening: " + selection.getAbsolutePath();
    }


    File chooseWithNavigator(int selectionMode, File startDirectory, String title) {
        JFileChooser chooser = new JFileChooser();
        chooser.setFileSelectionMode(selectionMode);
        chooser.setDialogTitle(title);
        chooser.setCurrentDirectory(resolveNavigatorStartDirectory(startDirectory));
        editor.editorUiController.applyUiTheme(chooser);
        int result = chooser.showOpenDialog(editor);
        if (result != JFileChooser.APPROVE_OPTION) {
            return null;
        }
        return chooser.getSelectedFile();
    }


    File resolveNavigatorStartDirectory(File preferred) {
        if (preferred != null && preferred.exists()) {
            return preferred;
        }
        FileBuffer buffer = editor.getCurrentBuffer();
        if (buffer != null && buffer.hasFilePath()) {
            File parent = new File(buffer.getFilePath()).getParentFile();
            if (parent != null && parent.exists()) {
                return parent;
            }
        }
        return new File(System.getProperty("user.home"));
    }


    public String handleTreeCommand(String argument) {
        String trimmed = argument == null ? "" : argument.trim();
        if (trimmed.isEmpty() || "toggle".equalsIgnoreCase(trimmed)) {
            return showFileTree("");
        }

        int split = trimmed.indexOf(' ');
        String subcommand = split < 0 ? trimmed.toLowerCase() : trimmed.substring(0, split).toLowerCase();
        String args = split < 0 ? "" : trimmed.substring(split + 1).trim();
        switch (subcommand) {
            case "refresh":
                if (editor.treeRoot == null) {
                    return showFileTree("");
                }
                return showFileTree(editor.treeRoot.getAbsolutePath());
            case "reveal":
                return revealCurrentInTree();
            case "new":
                return treeCreateFile(args);
            case "mkdir":
                return treeCreateDirectory(args);
            case "rename":
                return treeRename(args);
            case "rm":
            case "delete":
                return treeDelete(args, false);
            case "rm!":
            case "delete!":
                return treeDelete(args, true);
            default:
                return showFileTree(trimmed);
        }
    }


    String revealCurrentInTree() {
        FileBuffer buffer = editor.getCurrentBuffer();
        if (buffer == null || !buffer.hasFilePath()) {
            return "Current buffer is not file-backed";
        }
        File root = editor.treeService.revealRootForPath(new File(buffer.getFilePath()));
        if (root == null || !root.exists()) {
            return "Cannot reveal current buffer";
        }
        return showFileTree(root.getAbsolutePath());
    }


    String treeCreateFile(String pathArgument) {
        File target = editor.treeService.resolveActionPath(pathArgument, editor.treeRoot);
        if (target == null) {
            return "Usage: :tree new <path>";
        }
        try {
            boolean existed = target.exists();
            editor.treeService.createFile(target);
            if (editor.treeRoot == null) {
                editor.treeRoot = editor.treeService.revealRootForPath(target);
            }
            if (editor.fileExplorer != null && editor.treeRoot != null) {
                showFileTree(editor.treeRoot.getAbsolutePath());
            }
            return existed ? "File exists: " + target.getAbsolutePath() : "Created file: " + target.getAbsolutePath();
        } catch (IOException e) {
            return "Tree new failed: " + e.getMessage();
        }
    }


    String treeCreateDirectory(String pathArgument) {
        File target = editor.treeService.resolveActionPath(pathArgument, editor.treeRoot);
        if (target == null) {
            return "Usage: :tree mkdir <path>";
        }
        try {
            editor.treeService.createDirectory(target);
            if (editor.treeRoot == null) {
                editor.treeRoot = target;
            }
            if (editor.fileExplorer != null && editor.treeRoot != null) {
                showFileTree(editor.treeRoot.getAbsolutePath());
            }
            return "Created directory: " + target.getAbsolutePath();
        } catch (IOException e) {
            return "Tree mkdir failed: " + e.getMessage();
        }
    }


    String treeRename(String argument) {
        if (argument == null || argument.isBlank()) {
            return "Usage: :tree rename <from> <to>";
        }
        List<String> parts = parseQuotedArguments(argument);
        if (parts.size() < 2) {
            return "Usage: :tree rename <from> <to>";
        }
        File from = editor.treeService.resolveActionPath(parts.get(0), editor.treeRoot);
        File to = editor.treeService.resolveActionPath(parts.get(1), editor.treeRoot);
        if (from == null || to == null) {
            return "Usage: :tree rename <from> <to>";
        }
        if (!from.exists()) {
            return "Path not found: " + from.getAbsolutePath();
        }
        try {
            editor.treeService.rename(from, to);
            if (editor.treeRoot != null && editor.fileExplorer != null) {
                showFileTree(editor.treeRoot.getAbsolutePath());
            }
            return "Renamed: " + from.getAbsolutePath() + " -> " + to.getAbsolutePath();
        } catch (IOException e) {
            return "Tree rename failed: " + e.getMessage();
        }
    }


    String treeDelete(String argument, boolean force) {
        File target = editor.treeService.resolveActionPath(argument, editor.treeRoot);
        if (target == null) {
            return "Usage: :tree rm <path>";
        }
        if (!target.exists()) {
            return "Path not found: " + target.getAbsolutePath();
        }
        String guardError = validateTreeDeleteTarget(target);
        if (guardError != null) {
            return guardError;
        }
        if (!force && target.isDirectory()) {
            File[] children = target.listFiles();
            if (children != null && children.length > 0) {
                return "Directory not empty (use :tree rm! <path>)";
            }
        }
        try {
            int removed = editor.treeService.deleteRecursively(target);
            if (editor.treeRoot != null && editor.fileExplorer != null) {
                showFileTree(editor.treeRoot.getAbsolutePath());
            }
            return "Deleted " + removed + " path(s)";
        } catch (IOException e) {
            return "Tree delete failed: " + e.getMessage();
        }
    }


    String validateTreeDeleteTarget(File target) {
        if (target == null || !editor.configManager.getTreeDeleteProtectCritical()) {
            return null;
        }
        try {
            File canonicalTarget = target.getCanonicalFile();
            java.nio.file.Path targetPath = canonicalTarget.toPath();
            java.nio.file.Path root = targetPath.getRoot();
            if (root != null && root.equals(targetPath)) {
                return "Refusing to delete filesystem root: " + canonicalTarget.getAbsolutePath()
                    + " (set tree.delete.protect.critical=false to override)";
            }

            String home = System.getProperty("user.home");
            if (home != null && !home.isBlank()) {
                File homeDir = new File(home).getCanonicalFile();
                if (homeDir.toPath().equals(targetPath)) {
                    return "Refusing to delete home directory: " + canonicalTarget.getAbsolutePath()
                        + " (set tree.delete.protect.critical=false to override)";
                }
            }

            File cwd = new File(".").getCanonicalFile();
            if (cwd.toPath().equals(targetPath)) {
                return "Refusing to delete current working directory: " + canonicalTarget.getAbsolutePath()
                    + " (set tree.delete.protect.critical=false to override)";
            }
        } catch (IOException ignored) {
            return null;
        }
        return null;
    }


    public String showFileTree(String pathArgument) {
        if (editor.goyoModeEnabled) return "Tree hidden in Goyo mode";
        String trimmed = pathArgument == null ? "" : pathArgument.trim();
        if (trimmed.isEmpty() && editor.explorerSidebar.isOpen()) return closeTreePane();
        File root = trimmed.isEmpty()
            ? editor.treeRoot != null ? editor.treeRoot : editor.treeService.resolveRoot("")
            : editor.treeService.resolveRoot(trimmed);
        if (!root.exists()) return "Path not found: " + root.getPath();
        root = WorkspaceRootResolver.normalizedIdentity(root.toPath()).toFile();
        setWorkspaceTreeRoot(root, false);
        mountExplorer(root);
        editor.explorerSidebar.open(true, true);
        editor.fileExplorer.focusTree();
        return "File sidebar opened";
    }

    private File explorerRoot;
    private void mountExplorer(File root) {
        if (editor.fileExplorer != null && root.equals(explorerRoot)) return;
        explorerRoot = root;
        editor.fileExplorer = new FileTreePanel(editor, root, this::unsortedTreeChildren,
            file -> editor.showMessage(openTreeFile(file)), () -> { });
        editor.explorerSidebar.explorer(editor.fileExplorer);
    }

    void setWorkspaceTreeRoot(File root, boolean showTree) {
        editor.treeRoot = root == null ? null : WorkspaceRootResolver.normalizedIdentity(root.toPath()).toFile();
        File tree = editor.treeRoot;
        treeWorkingDirectory = tree == null || tree.isDirectory() ? tree : tree.getParentFile();
        if (tree != null) editor.workspaceController.observeTreeRoot(tree);
        if (gitContextJobId < 0) cachedGitRootResolved = false;
        refreshGitGutter();
        if (editor.treeRoot == null) {
            editor.fileExplorer = null; explorerRoot = null;
            if (editor.explorerSidebar != null) editor.explorerSidebar.explorer(null);
        } else if (editor.fileExplorer != null || showTree) {
            mountExplorer(editor.treeRoot);
            if (showTree) editor.explorerSidebar.open(true);
        }
    }


    String closeTreePane() {
        if (!editor.explorerSidebar.isOpen()) return "File sidebar already hidden";
        editor.explorerSidebar.open(false, true);
        editor.requestActivePaneFocus();
        return "File sidebar hidden";
    }


    void appendTreeEntry(StringBuilder builder, List<String> lineTargets, File entry, String prefix, boolean last, int[] rendered, int maxEntries) {
        if (rendered[0] >= maxEntries) {
            return;
        }
        StringBuilder lineBuilder = new StringBuilder();
        lineBuilder.append(prefix).append(last ? "\\-- " : "|-- ");
        lineBuilder.append(entry.getName());
        if (entry.isDirectory()) {
            lineBuilder.append("/");
        }
        appendTreeLine(builder, lineTargets, lineBuilder.toString(), entry.isFile() ? entry.getAbsolutePath() : null);
        rendered[0]++;

        if (!entry.isDirectory()) {
            return;
        }

        File[] children = listTreeChildren(entry);
        String childPrefix = prefix + (last ? "    " : "|   ");
        for (int i = 0; i < children.length; i++) {
            appendTreeEntry(builder, lineTargets, children[i], childPrefix, i == children.length - 1, rendered, maxEntries);
            if (rendered[0] >= maxEntries) {
                return;
            }
        }
    }


    void appendTreeLine(StringBuilder builder, List<String> lineTargets, String text, String targetPath) {
        builder.append(text).append("\n");
        lineTargets.add(targetPath);
    }


    private File[] unsortedTreeChildren(File directory) {
        return directory.listFiles(file -> (!editor.shouldSkipHiddenPath(file) || ExternalChangeSnapshot.safeHiddenName(file.getName()))
            && (editor.workspaceController == null || !editor.workspaceController.isExplorerExcluded(file)));
    }

    File[] listTreeChildren(File directory) {
        File[] children = unsortedTreeChildren(directory);
        if (children == null || children.length == 0) {
            return new File[0];
        }
        java.util.Arrays.sort(children, (left, right) -> {
            if (left.isDirectory() != right.isDirectory()) {
                return left.isDirectory() ? -1 : 1;
            }
            return left.getName().compareToIgnoreCase(right.getName());
        });
        return children;
    }


    String treeTitleSuffix(File root) {
        return editor.treeService.titleSuffix(root);
    }


    boolean isTreePaneActive() {
        var focus = java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
        return focus != null && editor.fileExplorer != null
            && javax.swing.SwingUtilities.isDescendingFrom(focus, editor.fileExplorer);
    }

    boolean isTreeBuffer(FileBuffer buffer) {
        return buffer != null && editor.treeLineTargets.containsKey(buffer);
    }

    String openTreeSelection() {
        return editor.fileExplorer == null ? "File sidebar is unavailable" : openTreeFile(editor.fileExplorer.selectedFile());
    }


    private String openTreeFile(File file) {
        if (file == null || !file.exists() || !file.isFile()) {
            return "Select a file to open";
        }

        EditorPane contentPane = resolveTreeContentPaneForOpen();
        if (contentPane == null) {
            return "No content pane available";
        }

        try {
            FileBuffer existing = editor.findBufferByPath(file);
            FileBuffer targetBuffer = existing != null ? existing : new FileBuffer(file, editor.configManager);
            if (existing == null) {
                if (editor.shouldReplaceSingleUntitledBuffer()) {
                    editor.releaseClosedBufferResources(editor.buffers.set(0, targetBuffer));
                } else {
                    editor.buffers.add(targetBuffer);
                }
            }

            editor.loadBufferIntoPane(contentPane, targetBuffer, 0);
            editor.activateEditorPane(contentPane);
            editor.showAlternateSurfaceIfAvailable(contentPane, targetBuffer);
            contentPane.getTextArea().requestFocusInWindow();
            editor.addToRecentFiles(file.getAbsolutePath());
            return "Opened: " + file.getAbsolutePath();
        } catch (IOException e) {
            return "Error opening file: " + e.getMessage();
        }
    }


    EditorPane resolveTreeContentPaneForOpen() {
        return editor.getActivePane();
    }


    public String handleGitCommand(String argument) {
        String trimmed = argument == null ? "" : argument.trim();
        if(trimmed.isEmpty()||"status".equalsIgnoreCase(trimmed)){SourceControlPanel.open(editor, SourceControlPanel.Section.WORKING_COPY, null);return "Source Control opened";}
        if ("conflict".equalsIgnoreCase(trimmed) || "conflicts".equalsIgnoreCase(trimmed)) {
            return showGitConflictResolutionDocument();
        }
        if ("reflog".equalsIgnoreCase(trimmed)) {
            File root = resolveGitRoot();
            if (root == null) return "Not inside a Git repository";
            GitComparisonPanel.showPatch(editor, SourceControlPanel.Section.REFLOG, "Git Reflog", root.getAbsolutePath(),
                token -> requireGitDiffOutput(runCommand(root, List.of("git", "reflog", "-n", "300", "--date=local"), token)));
            return "Git reflog opened";
        }
        if ("history".equalsIgnoreCase(trimmed)) return showGitHistoryRemoteDocument();
        if ("hunks".equalsIgnoreCase(trimmed)) return showGitChangesWorkbench();
        if ("remote".equalsIgnoreCase(trimmed)) return showGitRemoteActionsDialog();
        if ("worktree".equalsIgnoreCase(trimmed) || "worktrees".equalsIgnoreCase(trimmed)
            || "stash".equalsIgnoreCase(trimmed) || "stashes".equalsIgnoreCase(trimmed)) {
            return showGitRepositoryToolsDocument();
        }
        if ("workbench".equalsIgnoreCase(trimmed) || "changes".equalsIgnoreCase(trimmed) || "ui".equalsIgnoreCase(trimmed)) {
            SourceControlPanel.open(editor, SourceControlPanel.Section.WORKING_COPY, null);
            return "Working Copy opened";
        }
        if (trimmed.equalsIgnoreCase("text")) {
            File root = resolveGitRoot();
            return root == null ? "Not inside a git repository" : showGitStatus(root);
        }
        if (trimmed.regionMatches(true, 0, "text ", 0, 5)) {
            argument = trimmed.substring(5).trim();
            trimmed = argument;
        }
        File gitRoot = resolveGitRoot();
        if (gitRoot != null && trimmed.toLowerCase(Locale.ROOT).startsWith("hunk")) {
            String rest = trimmed.length() <= 4 ? "" : trimmed.substring(4).trim();
            return runGitHunkCommand(gitRoot, rest);
        }
        return editor.gitService.handle(argument, gitRoot, new GitService.Handler() {
            @Override
            public String status(File root) {
                return showGitStatus(root);
            }

            @Override
            public String diff(File root, String args) {
                return showGitDiff(root, args);
            }

            @Override
            public String log(File root, String args) {
                return showGitLog(root, args);
            }

            @Override
            public String branches(File root) {
                return showGitBranches(root);
            }

            @Override
            public String add(File root, String args) {
                return runGitAdd(root, args);
            }

            @Override
            public String stage(File root, String args) {
                return runGitAdd(root, args);
            }

            @Override
            public String restore(File root, String args) {
                return runGitRestoreStaged(root, args);
            }

            @Override
            public String unstage(File root, String args) {
                return runGitRestoreStaged(root, args);
            }

            @Override
            public String commit(File root, String args) {
                return runGitCommit(root, args);
            }

            @Override
            public String amend(File root, String args) {
                return runGitAmend(root, args);
            }

            @Override
            public String checkout(File root, String args) {
                return runGitCheckout(root, args);
            }

            @Override
            public String switchBranch(File root, String args) {
                return runGitSwitch(root, args);
            }

            @Override
            public String permalink(File root, String args) {
                return showGitPermalink(root, args);
            }

            @Override
            public String help() {
                return showGitHelp();
            }
        });
    }

    String showGitChangesWorkbench() {
        if (!editor.configManager.getGitWorkbenchEnabled()) {
            return "Git workbench disabled by git.workbench.enabled=false";
        }
        if (!editor.configManager.getGitChangesEnabled()) {
            return "Git changes disabled by git.changes.enabled=false";
        }
        if (!editor.configManager.getGitPanelPresentationEnabled()) {
            return "Git documents disabled by git.panel.presentation.enabled=false";
        }
        GitHunksPanel.showFor(editor, new GitHunksPanel.Loader() {
            @Override
            public GitChangesWorkbenchModel.Snapshot status() {
                return loadGitChangesWorkbench();
            }

            @Override
            public GitChangesWorkbenchModel.Diff diff(GitChangesWorkbenchModel.Snapshot snapshot, GitChangesWorkbenchModel.Change change) {
                return loadGitChangesWorkbenchDiff(snapshot, change);
            }

            @Override
            public String open(GitChangesWorkbenchModel.Snapshot snapshot, GitChangesWorkbenchModel.Change change,
                GitChangesWorkbenchModel.Diff diff, GitHunkNavigation.Hunk hunk) {
                return openGitChangesWorkbenchTarget(snapshot, change, diff, hunk);
            }
        });
        return "Git workbench opened";
    }

    String showGitConflictResolutionDocument() {
        if (!editor.configManager.getGitConflictResolutionEnabled()) {
            return "Git conflict resolution disabled by git.conflict.resolution.enabled=false";
        }
        if (!editor.configManager.getGitPanelPresentationEnabled()) {
            return "Git documents disabled by git.panel.presentation.enabled=false";
        }
        File root = resolveGitRoot();
        GitConflictsPanel.showFor(editor, new GitConflictsPanel.Loader() {
            @Override
            public GitConflictsPanel.Load load() {
                return loadGitConflicts(root);
            }

            @Override
            public String apply(GitConflictResolutionModel.Conflict conflict, String result) {
                return applyGitConflictResolution(root, conflict, result);
            }

            @Override public String finish(GitConflictsPanel.Operation operation, boolean abort, boolean byAgent, AsyncJobService.JobToken token) {
                return finishGitOperation(root, operation, abort, byAgent, token);
            }
        });
        return "Git conflict resolution opened";
    }

    String showGitHistoryRemoteDocument() {
        if(!editor.configManager.getGitHistoryEnabled()||!editor.configManager.getGitPanelPresentationEnabled())return "Git history presentation disabled";
        SourceControlPanel.open(editor, SourceControlPanel.Section.HISTORY, null);return "Git history opened";
    }

    String showGitRemoteActionsDialog() {
        if (!editor.configManager.getGitHistoryEnabled()) {
            return "Git history disabled by git.history.enabled=false";
        }
        if (!editor.configManager.getGitPanelPresentationEnabled()) {
            return "Git documents disabled by git.panel.presentation.enabled=false";
        }
        File root = resolveGitRoot();
        GitRemotesPanel.showFor(editor, new GitRemotesPanel.Loader() {
            @Override
            public GitHistoryModel.Snapshot load(AsyncJobService.JobToken token) {
                return loadGitRemotes(root, token);
            }

            @Override
            public GitHistoryModel.RemoteResult run(GitHistoryModel.RemoteAction action, AsyncJobService.JobToken token) {
                return runGitRemoteOperation(root, action, token);
            }
        });
        return "Git history opened";
    }

    String showGitRepositoryToolsDocument() {
        File root = resolveGitRoot();
        GitWorktreesPanel.showFor(editor, new GitWorktreesPanel.Loader() {
            @Override public GitRepositoryModel.Snapshot load(AsyncJobService.JobToken token) { return loadGitRepositoryTools(root, token); }
            @Override public String createWorktree(String path, String branch, boolean createBranch, AsyncJobService.JobToken token) {
                return createGitWorktree(root, path, branch, createBranch, token);
            }
            @Override public String removeWorktree(GitRepositoryModel.Worktree worktree, AsyncJobService.JobToken token) {
                return removeGitWorktree(root, worktree, token);
            }
            @Override public String stashPush(String message, AsyncJobService.JobToken token) { return pushGitStash(root, message, token); }
            @Override public String stashApply(GitRepositoryModel.Stash stash, boolean pop, AsyncJobService.JobToken token) {
                return applyGitStash(root, stash, pop, token);
            }
            @Override public String stashDrop(GitRepositoryModel.Stash stash, AsyncJobService.JobToken token) { return dropGitStash(root, stash, token); }
            @Override public String openWorktree(GitRepositoryModel.Worktree worktree) { return openGitWorktree(worktree); }
        });
        return "Git Worktrees and Stashes opened";
    }

    private GitRepositoryModel.Snapshot loadGitRepositoryTools(File root, AsyncJobService.JobToken token) {
        if (root == null) return GitRepositoryModel.unavailable("Not inside a Git repository.");
        CommandResult worktrees = runCommand(root, List.of("git", "worktree", "list", "--porcelain", "-z"), token);
        if (token != null && token.isCancelled()) return GitRepositoryModel.unavailable("Git worktree refresh cancelled.");
        CommandResult stashes = runCommand(root, List.of("git", "stash", "list", "-z", "--format=%gd%x1f%H%x1f%gs%x1f%ci"), token);
        return GitRepositoryModel.fromCommands(root, worktrees, stashes);
    }

    private String createGitWorktree(File root, String pathArgument, String branchArgument, boolean createBranch, AsyncJobService.JobToken token) {
        if (root == null) return "Not inside a Git repository";
        if (pathArgument == null || pathArgument.isBlank() || branchArgument == null || branchArgument.isBlank()) {
            return "Worktree path and branch are required";
        }
        Path target;
        try {
            target = Path.of(pathArgument).toAbsolutePath().normalize();
        } catch (RuntimeException error) {
            return "Invalid worktree path";
        }
        if (Files.exists(target)) return "Worktree destination already exists: " + target;
        Path parent = target.getParent();
        if (parent == null || !Files.isDirectory(parent)) return "Worktree destination parent does not exist: " + target;
        List<String> command = new ArrayList<>(List.of("git", "worktree", "add"));
        if (createBranch) command.addAll(List.of("-b", branchArgument.trim()));
        command.add(target.toString());
        if (!createBranch) command.add(branchArgument.trim());
        CommandResult result = runCommand(root, command, token);
        if (result.exitCode != 0) return gitError(result);
        return "Created worktree: " + target;
    }

    private String removeGitWorktree(File root, GitRepositoryModel.Worktree worktree, AsyncJobService.JobToken token) {
        if (root == null) return "Not inside a Git repository";
        if (worktree == null || worktree.path().isBlank()) return "Select a worktree";
        if (worktree.main()) return "The main worktree cannot be removed";
        CommandResult result = runCommand(root, List.of("git", "worktree", "remove", worktree.path()), token);
        return result.exitCode == 0 ? "Removed worktree: " + worktree.path() : gitError(result);
    }

    private String openGitWorktree(GitRepositoryModel.Worktree worktree) {
        if (worktree == null || worktree.path().isBlank()) return "Select a worktree";
        File root = new File(worktree.path());
        return root.isDirectory() ? editor.workspaceController.addDirectory(root, true) : "Worktree directory is unavailable: " + worktree.path();
    }

    private String pushGitStash(File root, String message, AsyncJobService.JobToken token) {
        if (root == null) return "Not inside a Git repository";
        List<String> command = new ArrayList<>(List.of("git", "stash", "push", "--include-untracked"));
        if (message != null && !message.isBlank()) command.addAll(List.of("--message", message.strip()));
        CommandResult result = runCommand(root, command, token);
        return result.exitCode == 0 ? outputOr(result, "Stash created") : gitError(result);
    }

    private String applyGitStash(File root, GitRepositoryModel.Stash stash, boolean pop, AsyncJobService.JobToken token) {
        if (root == null) return "Not inside a Git repository";
        if (stash == null || !stash.reference().matches("stash@\\{\\d+}")) return "Select a valid stash";
        CommandResult result = runCommand(root, List.of("git", "stash", pop ? "pop" : "apply", "--index", stash.reference()), token);
        return result.exitCode == 0 ? outputOr(result, pop ? "Stash applied and removed" : "Stash applied") : gitError(result);
    }

    private String dropGitStash(File root, GitRepositoryModel.Stash stash, AsyncJobService.JobToken token) {
        if (root == null) return "Not inside a Git repository";
        if (stash == null || !stash.reference().matches("stash@\\{\\d+}")) return "Select a valid stash";
        CommandResult result = runCommand(root, List.of("git", "stash", "drop", stash.reference()), token);
        return result.exitCode == 0 ? outputOr(result, "Stash dropped") : gitError(result);
    }

    private static String outputOr(CommandResult result, String fallback) {
        String output = result.stdout.strip();
        return output.isBlank() ? fallback : output;
    }

    GitHistoryModel.Snapshot loadGitHistory(AsyncJobService.JobToken token) {return loadGitHistory(token,100);}
    GitGraphModel.Snapshot loadSourceControlGraph(int count, AsyncJobService.JobToken token) {
        if (!editor.configManager.getGitHistoryEnabled() || !editor.configManager.getGitPanelPresentationEnabled()) {
            return GitGraphModel.unavailable("Git history disabled by current settings.");
        }
        return loadGitGraph(resolveGitRoot(), count, token);
    }
    GitHistoryModel.Snapshot loadGitHistory(AsyncJobService.JobToken token,int count) {
        return loadGitHistory(resolveGitRoot(), token, count);
    }
    private GitHistoryModel.Snapshot loadGitHistory(File root, AsyncJobService.JobToken token, int count) {
        if(!editor.configManager.getGitHistoryEnabled()||!editor.configManager.getGitPanelPresentationEnabled())return GitHistoryModel.unavailable("Git history disabled by current settings.");
        if (root == null) return GitHistoryModel.unavailable("Not inside a Git repository.");
        CommandResult history = runCommand(root,
            List.of("git", "log", "-z", "--format=%H%x00%D%x00%s%x00%an%x00%aI", "-n", Integer.toString(Math.max(1,count))), token);
        if (token.isCancelled()) return GitHistoryModel.unavailable("Git history refresh cancelled.");
        CommandResult remotes = runCommand(root, List.of("git", "remote"), token);
        return GitHistoryModel.fromCommands(root, history, remotes);
    }

    private GitHistoryModel.Snapshot loadGitRemotes(File root, AsyncJobService.JobToken token) {
        if (root == null) return GitHistoryModel.unavailable("Open a Git repository to work with remotes.");
        var result = runCommand(root, List.of("git", "remote"), token);
        return GitHistoryModel.fromCommands(root, new CommandResult(0, "", ""), result);
    }

    private GitHistoryModel.RemoteResult runGitRemoteOperation(File root, GitHistoryModel.RemoteAction action, AsyncJobService.JobToken token) {
        if (action == null) return new GitHistoryModel.RemoteResult(null, false, "No Git remote action was selected.");
        if (root == null) return new GitHistoryModel.RemoteResult(action, false, "Not inside a Git repository.");
        CommandResult result = runCommand(root, action.command(), token);
        if (token.isCancelled()) return new GitHistoryModel.RemoteResult(action, false, action.label() + " cancelled.");
        if (result.exitCode != 0) return new GitHistoryModel.RemoteResult(action, false, gitError(result));
        String output = result.stdout.strip();
        return new GitHistoryModel.RemoteResult(action, true, output.isEmpty() ? action.label() + " completed." : output);
    }

    private GitConflictsPanel.Load loadGitConflicts(File root) {
        if (root == null) return new GitConflictsPanel.Load(List.of(), "Not inside a Git repository.");
        CommandResult status = runCommand(root, List.of("git", "diff", "--name-only", "--diff-filter=U", "-z"));
        if (status.exitCode != 0) return new GitConflictsPanel.Load(List.of(), gitError(status));
        if (outputTruncated(status)) {
            return new GitConflictsPanel.Load(List.of(), "Git conflict list was truncated; increase process.output.max.bytes before resolving.");
        }
        List<GitConflictResolutionModel.Conflict> conflicts = new ArrayList<>();
        for (String path : nulSeparated(status.stdout)) {
            if (path.isEmpty()) continue;
            Path target = conflictPath(root, path);
            if (target == null || !Files.isRegularFile(target)) {
                return new GitConflictsPanel.Load(List.of(), "Conflict file is missing or escapes the repository: " + path);
            }
            try {
                String content = Files.readString(target, StandardCharsets.UTF_8);
                GitConflictResolutionModel.Side base = readConflictSide(root, path, 1);
                GitConflictResolutionModel.Side ours = readConflictSide(root, path, 2);
                GitConflictResolutionModel.Side theirs = readConflictSide(root, path, 3);
                if (base == null || ours == null || theirs == null) {
                    return new GitConflictsPanel.Load(List.of(), "Git conflict stage output was truncated; increase process.output.max.bytes before resolving.");
                }
                conflicts.add(new GitConflictResolutionModel.Conflict(path, workbenchDigest(target), content, base, ours, theirs));
            } catch (IOException e) {
                return new GitConflictsPanel.Load(List.of(), "Could not load conflict file " + path + ": " + e.getMessage());
            }
        }
        String detail = conflicts.isEmpty() ? "No unresolved Git conflicts." : conflicts.size() + " unresolved conflict" + (conflicts.size() == 1 ? "" : "s") + ".";
        return new GitConflictsPanel.Load(conflicts, detail, activeGitOperation(root));
    }

    private GitConflictResolutionModel.Side readConflictSide(File root, String path, int stage) {
        CommandResult result = runCommand(root, List.of("git", "show", ":" + stage + ":" + path));
        if (outputTruncated(result)) return null;
        return result.exitCode == 0 ? new GitConflictResolutionModel.Side(true, result.stdout) : new GitConflictResolutionModel.Side(false, "");
    }

    private GitConflictsPanel.Operation activeGitOperation(File root) {
        if (root == null) return null;
        var result = runCommand(root, List.of("git", "rev-parse", "--absolute-git-dir"));
        if (result.exitCode != 0 || result.stdout.isBlank()) return null;
        Path directory = Path.of(result.stdout.strip());
        if (Files.isDirectory(directory.resolve("rebase-merge")) || Files.isDirectory(directory.resolve("rebase-apply"))) {
            return GitConflictsPanel.Operation.REBASE;
        }
        return Files.isRegularFile(directory.resolve("MERGE_HEAD")) ? GitConflictsPanel.Operation.MERGE : null;
    }

    private String finishGitOperation(File root, GitConflictsPanel.Operation operation, boolean abort, boolean byAgent, AsyncJobService.JobToken token) {
        if (activeGitOperation(root) != operation) return "Git operation changed. Refresh Conflicts.";
        // An agent may continue (it can already commit); aborting throws work away, so that stays with the person.
        if (editor.agentOwnsEditor() && (abort || !byAgent)) return "Take back editor control before " + (abort ? "aborting." : "continuing.");
        if (editor.buffers.stream().anyMatch(buffer -> buffer.isModified()
                && buffer.hasFilePath() && buffer.getFile().toPath().toAbsolutePath().normalize().startsWith(root.toPath()))) {
            return "Save your repository buffers before " + (abort ? "aborting." : "continuing.");
        }
        var command = switch (operation) {
            case MERGE -> abort ? List.of("git", "merge", "--abort") : List.of("git", "commit", "--no-edit");
            case REBASE -> List.of("git", "-c", "core.editor=true", "rebase", abort ? "--abort" : "--continue");
        };
        var result = runCommand(root, command, token);
        return result.exitCode == 0 ? operation.label + (abort ? " aborted." : " continued.") : gitError(result);
    }

    private boolean outputTruncated(CommandResult result) {
        return result != null && result.stdout.endsWith("\n[shed: output truncated]");
    }

    private String applyGitConflictResolution(File root, GitConflictResolutionModel.Conflict conflict, String resolution) {
        String validation = GitConflictResolutionModel.validateResult(resolution);
        if (validation != null) return validation;
        if (root == null || conflict == null) return "Git conflict resolution unavailable: repository or conflict is missing.";
        Path target = conflictPath(root, conflict.path());
        if (target == null || !Files.isRegularFile(target)) return "Git conflict resolution unavailable: conflict file is missing or unsafe.";
        if (!Objects.equals(conflict.sourceDigest(), workbenchDigest(target))) return "Conflict source changed; refresh before applying a resolution.";
        FileBuffer buffer = editor.findBufferByPath(target.toFile());
        if (buffer != null && buffer.isModified()) return "Conflict source has unsaved editor changes; save or discard them before applying a resolution.";
        try {
            AtomicFileWriter.write(target, resolution.getBytes(StandardCharsets.UTF_8));
            // This runs in a background job; open editors are only touched on the event thread.
            Runnable reload = () -> {
                if (buffer != null) {
                    try { buffer.load(editor.configManager); } catch (IOException reloadFailed) { throw new java.io.UncheckedIOException(reloadFailed); }
                    if (buffer == editor.getCurrentBuffer()) editor.loadBufferIntoEditor(buffer);
                }
                editor.refreshGitGutter();
            };
            if (javax.swing.SwingUtilities.isEventDispatchThread()) reload.run();
            else {
                try { javax.swing.SwingUtilities.invokeAndWait(reload); }
                catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); }
                catch (java.lang.reflect.InvocationTargetException failed) {
                    return "Resolution written to working tree, but reopening it failed: " + failed.getCause().getMessage();
                }
            }
            return editor.configManager.getGitStagingEnabled()
                ? "Resolution written to working tree; explicitly stage it with :git add " + conflict.path()
                : "Resolution written to working tree; staging is disabled by git.staging.enabled=false";
        } catch (IOException e) {
            return "Conflict resolution apply failed; working file was retained: " + e.getMessage();
        }
    }

    private Path conflictPath(File root, String path) {
        try {
            Path rootPath = root.toPath().toRealPath();
            Path target = rootPath.resolve(path).normalize();
            return target.startsWith(rootPath) ? target : null;
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    private List<String> nulSeparated(String value) {
        List<String> paths = new ArrayList<>();
        String source = value == null ? "" : value;
        int start = 0;
        for (int index = 0; index < source.length(); index++) {
            if (source.charAt(index) == '\u0000') {
                paths.add(source.substring(start, index));
                start = index + 1;
            }
        }
        paths.add(source.substring(start));
        return paths;
    }

    GitChangesWorkbenchModel.Snapshot loadGitChangesWorkbench() {
        File root = resolveGitRoot();
        if (root == null) return GitChangesWorkbenchModel.unavailable("Not inside a Git repository.");
        CommandResult result = runCommand(root, List.of("git", "status", "--porcelain=v1", "-z", "--branch"));
        return GitChangesWorkbenchModel.fromStatus(root, result);
    }

    GitChangesWorkbenchModel.Diff loadGitChangesWorkbenchDiff(GitChangesWorkbenchModel.Snapshot snapshot,
        GitChangesWorkbenchModel.Change change) {
        if (!editor.configManager.getGitDiffsEnabled()) {
            return workbenchDiffFailure("Git diff navigation disabled by git.diffs.enabled=false");
        }
        if (snapshot == null || !snapshot.available() || change == null) {
            return workbenchDiffFailure("Git status is unavailable; refresh the workbench.");
        }
        Path target = workbenchPath(snapshot, change);
        if (target == null) return workbenchDiffFailure("Changed path escapes the current repository.");
        File root = new File(snapshot.root());
        if (gitHeadExists(root)) {
            CommandResult result = runCommand(root, visualGitCommand("diff", "HEAD", "--no-ext-diff", "--unified=3", "--", change.path()));
            if (result.exitCode != 0) return workbenchDiffFailure(gitError(result));
            if (result.stdout.isBlank()) {
                return new GitChangesWorkbenchModel.Diff(GitChangesWorkbenchModel.State.UNAVAILABLE, "", List.of(),
                    "No textual Git diff is available for this file; untracked files can be opened directly.", workbenchDigest(target));
            }
            String content = "# Current changes from HEAD\n\n" + result.stdout.strip() + "\n";
            List<GitHunkNavigation.Hunk> hunks = GitHunkNavigation.parse(content);
            String detail = hunks.isEmpty() ? "Diff loaded; no navigable text hunks." : hunks.size() + " hunk" + (hunks.size() == 1 ? "" : "s") + " loaded.";
            return new GitChangesWorkbenchModel.Diff(GitChangesWorkbenchModel.State.READY, content, hunks, detail, workbenchDigest(target));
        }
        StringBuilder content = new StringBuilder();
        String failure = appendGitDiff(content, root, change.path(), change.indexStatus(), true);
        if (failure != null) return workbenchDiffFailure(failure);
        failure = appendGitDiff(content, root, change.path(), change.worktreeStatus(), false);
        if (failure != null) return workbenchDiffFailure(failure);
        if (content.isEmpty()) {
            return new GitChangesWorkbenchModel.Diff(GitChangesWorkbenchModel.State.UNAVAILABLE, "", List.of(),
                "No textual Git diff is available for this file; untracked files can be opened directly.", workbenchDigest(target));
        }
        List<GitHunkNavigation.Hunk> hunks = GitHunkNavigation.parse(content.toString());
        String detail = hunks.isEmpty() ? "Diff loaded; no navigable text hunks." : hunks.size() + " hunk" + (hunks.size() == 1 ? "" : "s") + " loaded.";
        boolean precise = change.indexStatus().isBlank() || change.worktreeStatus().isBlank();
        String digest = precise ? workbenchDigest(target) : null;
        if (!precise) detail += " Save/commit the initial repository state before hunk navigation.";
        return new GitChangesWorkbenchModel.Diff(GitChangesWorkbenchModel.State.READY, content.toString(), hunks, detail, digest);
    }

    GitChangesWorkbenchModel.Diff loadWorkingCopyDiff(GitChangesWorkbenchModel.Snapshot snapshot,
            GitChangesWorkbenchModel.Change change, boolean staged, AsyncJobService.JobToken token) {
        if (!editor.configManager.getGitDiffsEnabled()) return workbenchDiffFailure("Git diffs are disabled.");
        Path path = workbenchPath(snapshot, change);
        if (path == null) return workbenchDiffFailure("Changed path escapes the repository.");
        var root = new File(snapshot.root());
        if ("Untracked".equals(change.worktreeStatus()) && !staged) {
            try {
                if (!Files.isRegularFile(path, java.nio.file.LinkOption.NOFOLLOW_LINKS) || Files.size(path) > 100_000) {
                    return workbenchDiffFailure("Open this untracked file to inspect its contents.");
                }
                String text = Files.readString(path);
                if (text.indexOf(0) >= 0) return workbenchDiffFailure("Binary file");
                return new GitChangesWorkbenchModel.Diff(GitChangesWorkbenchModel.State.READY,
                    editor.configManager.getDiffStyle().format("", text), List.of(), "Untracked file", null);
            } catch (IOException error) {
                return workbenchDiffFailure("Unable to preview untracked file: " + error.getMessage());
            }
        }
        var command = visualGitCommand("diff", "--no-ext-diff", "--no-textconv", "--no-color", "--no-renames", "--unified=3");
        if (staged) command.add("--cached");
        command.addAll(List.of("--", ":(literal)" + change.path()));
        var result = runCommand(root, command, token);
        if (result.exitCode != 0) return workbenchDiffFailure(gitError(result));
        if (outputTruncated(result)) return workbenchDiffFailure("Diff exceeds the configured output limit.");
        var hunks = GitHunkNavigation.parse(result.stdout);
        return new GitChangesWorkbenchModel.Diff(GitChangesWorkbenchModel.State.READY, result.stdout, hunks,
            hunks.isEmpty() ? "No text hunks." : hunks.size() + (hunks.size() == 1 ? " hunk" : " hunks"), null);
    }

    String stageWorkingCopyHunk(GitChangesWorkbenchModel.Snapshot snapshot, GitChangesWorkbenchModel.Change change,
            boolean staged, String displayedPatch, int hunk, AsyncJobService.JobToken token) {
        if (!editor.configManager.getGitStagingEnabled()) return "Git staging is disabled.";
        var latest = loadWorkingCopyDiff(snapshot, change, staged, token);
        if (!latest.available() || !latest.content().equals(displayedPatch)) return "Diff changed. Review the refreshed patch before staging.";
        String patch = GitHunkNavigation.patchAt(displayedPatch, hunk);
        if (patch == null || token.isCancelled()) return "Selected hunk is unavailable.";
        var command = new ArrayList<>(List.of("git", "apply", "--cached"));
        if (staged) command.add("--reverse");
        command.add("-");
        var result = editor.runExternalCommand(command, new File(snapshot.root()), patch, token,
            editor.configManager.getProcessTimeoutMs(), editor.configManager.getProcessOutputMaxBytes(), true);
        return result.exitCode == 0 ? (staged ? "Hunk unstaged." : "Hunk staged.") : gitError(result);
    }

    String changeWorkingCopyFile(File root, String path, boolean staged, boolean revert) {
        if (!revert && !editor.configManager.getGitStagingEnabled()) return "Git staging is disabled.";
        var command = new ArrayList<String>(List.of("git"));
        if (revert) command.addAll(List.of("restore", "--worktree"));
        else if (!staged) command.add("add");
        else if (gitHeadExists(root)) command.addAll(List.of("restore", "--staged"));
        else command.addAll(List.of("rm", "--force", "--cached"));
        command.addAll(List.of("--", ":(literal)" + path));
        var result = runCommand(root, command);
        if (result.exitCode != 0) return gitError(result);
        if (revert) refreshGitGutter();
        return revert ? "Changes reverted." : staged ? "File unstaged." : "File staged.";
    }

    private String appendGitDiff(StringBuilder content, File root, String path, String status, boolean cached) {
        if (status == null || status.isBlank() || "Untracked".equals(status)) return null;
        List<String> command = cached
            ? visualGitCommand("diff", "--cached", "--no-ext-diff", "--unified=3", "--", path)
            : visualGitCommand("diff", "--no-ext-diff", "--unified=3", "--", path);
        CommandResult result = runCommand(root, command);
        if (result.exitCode != 0) return gitError(result);
        if (!result.stdout.isBlank()) {
            if (!content.isEmpty()) content.append("\n\n");
            content.append(cached ? "# Staged changes\n\n" : "# Working tree changes\n\n");
            content.append(result.stdout.strip()).append("\n");
        }
        return null;
    }

    private String openGitChangesWorkbenchTarget(GitChangesWorkbenchModel.Snapshot snapshot, GitChangesWorkbenchModel.Change change,
        GitChangesWorkbenchModel.Diff diff, GitHunkNavigation.Hunk hunk) {
        if (snapshot == null || change == null) return "Select a changed file first.";
        Path target = workbenchPath(snapshot, change);
        if (target == null) return "Changed path escapes the current repository.";
        if (!Files.isRegularFile(target)) return "Diff navigation unavailable: file is missing or no longer regular; refresh Git status.";
        try {
            Path root = Path.of(snapshot.root()).toRealPath();
            if (!target.toRealPath().startsWith(root)) return "Diff navigation unavailable: file resolves outside the repository.";
        } catch (IOException e) {
            return "Diff navigation unavailable: " + e.getMessage();
        }
        if (hunk != null) {
            if (!editor.configManager.getGitDiffsEnabled()) {
                return "Diff navigation disabled by git.diffs.enabled=false";
            }
            if (diff == null || !diff.available() || diff.sourceDigest() == null) {
                return "Diff navigation unavailable: load a current text diff first.";
            }
            FileBuffer buffer = editor.findBufferByPath(target.toFile());
            if (buffer != null && buffer.isModified()) return "Diff navigation unavailable: file has unsaved edits; save and refresh the diff.";
            String currentDigest = workbenchDigest(target);
            if (!Objects.equals(diff.sourceDigest(), currentDigest)) return "Diff navigation stale: file changed; refresh the diff.";
        }
        if (hunk == null) {
            editor.openFileAsync(target.toFile());
            return "Opening " + target;
        }
        return editor.openFileAtAsync(target.toFile(), hunk.targetLine(), 1, "Opened Git diff hunk");
    }

    private Path workbenchPath(GitChangesWorkbenchModel.Snapshot snapshot, GitChangesWorkbenchModel.Change change) {
        try {
            Path root = Path.of(snapshot.root()).toAbsolutePath().normalize();
            Path target = root.resolve(change.path()).normalize();
            return target.startsWith(root) ? target : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    private GitChangesWorkbenchModel.Diff workbenchDiffFailure(String detail) {
        return new GitChangesWorkbenchModel.Diff(GitChangesWorkbenchModel.State.ERROR, "", List.of(), detail, null);
    }

    private String workbenchDigest(Path target) {
        if (target == null || !Files.isRegularFile(target)) return null;
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            try (InputStream input = Files.newInputStream(target)) {
                byte[] bytes = new byte[8192];
                int read;
                while ((read = input.read(bytes)) >= 0) digest.update(bytes, 0, read);
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (IOException | NoSuchAlgorithmException e) {
            return null;
        }
    }


    File resolveGitRoot() {
        return resolveGitRoot(gitWorkingDirectory(), null);
    }

    private File resolveGitRoot(File directory, AsyncJobService.JobToken token) {
        CommandResult result = runCommand(directory, List.of("git", "rev-parse", "--show-toplevel"), token);
        if (result.exitCode != 0) {
            return null;
        }
        String path = result.stdout.strip();
        if (path.isEmpty()) {
            return null;
        }
        File root = new File(path);
        return root.exists() ? root : null;
    }

    private File gitWorkingDirectory() {
        FileBuffer buffer = editor.getCurrentBuffer();
        if (buffer != null && buffer.hasFilePath()) {
            File parent = new File(buffer.getFilePath()).getParentFile();
            if (parent != null) return parent;
        }
        return treeWorkingDirectory == null ? new File(".") : treeWorkingDirectory;
    }


    String showGitStatus(File gitRoot) {
        CommandResult result = runCommand(gitRoot, List.of("git", "status", "--short", "--branch"));
        if (result.exitCode != 0) {
            return gitError(result);
        }
        String body = result.stdout.strip();
        if (body.isEmpty()) {
            body = "(clean working tree)";
        }
        ShedInformationDialog.showFor(editor, "Git Status", "repo: " + gitRoot.getAbsolutePath() + "\n\n" + body + "\n");
        return "Showing git status";
    }


    private List<String> visualGitCommand(String subcommand, String... args) {
        List<String> command = new ArrayList<>(List.of("git", subcommand));
        editor.configManager.getDiffStyle().addGitOptions(command);
        command.addAll(List.of(args));
        return command;
    }

    String showGitDiff(File gitRoot, String args) {
        if (!editor.configManager.getGitDiffsEnabled()) return "Git diffs disabled by git.diffs.enabled=false";
        var options = splitWhitespaceArgs(args);
        if (options.isEmpty()) GitComparisonPanel.browse(editor, gitRoot, null);
        else GitComparisonPanel.showPatch(editor, "Git Diff", gitRoot.getAbsolutePath(), token -> {
            List<String> command = visualGitCommand("diff");
            command.addAll(options);
            return requireGitDiffOutput(runCommand(gitRoot, command, token));
        });
        return "Git Diff opened";
    }

    List<GitHistoryModel.Commit> gitDiffRevisions(File root, int skip, int limit, AsyncJobService.JobToken token) {
        var result = runCommand(root, List.of("git", "log", "-z", "--format=%H%x00%D%x00%s%x00%an%x00%aI",
            "--skip=" + skip, "-n", Integer.toString(limit)), token);
        if (result.exitCode != 0 && !token.isCancelled()) {
            var head = runCommand(root, List.of("git", "rev-parse", "--verify", "--quiet", "HEAD"), token);
            if (head.exitCode == 1) return List.of();
        }
        return GitHistoryModel.parseHistory(requireGitDiffListing(result));
    }

    List<String> gitDiffFiles(File root, String commit, boolean staged, AsyncJobService.JobToken token) {
        return gitDiffFiles(root, null, commit, staged, token);
    }

    List<String> gitDiffFiles(File root, String base, String commit, boolean staged, AsyncJobService.JobToken token) {
        var command = gitDiffPreviewCommand(root, base, commit, staged, token);
        command.addAll(List.of("--name-only", "--no-renames", "-z", "--"));
        return nulSeparated(requireGitDiffListing(runCommand(root, command, token))).stream()
            .filter(path -> !path.isEmpty())
            .toList();
    }

    String gitDiffPatch(File root, String commit, boolean staged, String path, AsyncJobService.JobToken token) {
        return gitDiffPatch(root, null, commit, staged, path, token);
    }

    String gitDiffPatch(File root, String base, String commit, boolean staged, String path, AsyncJobService.JobToken token) {
        var command = gitDiffPreviewCommand(root, base, commit, staged, token);
        command.addAll(List.of("--patch", "--color=never", "--no-ext-diff", "--no-textconv", "--"));
        if (path != null) command.add(":(literal)" + path);
        return requireGitDiffOutput(runCommand(root, command, token));
    }

    private List<String> gitDiffPreviewCommand(File root, String base, String commit, boolean staged, AsyncJobService.JobToken token) {
        if (!editor.configManager.getGitDiffsEnabled()) throw new IllegalStateException("Git diffs disabled by git.diffs.enabled=false");
        if (base != null) return visualGitCommand("diff", resolveCommit(root, base, token), resolveCommit(root, commit, token));
        if (commit == null) return staged ? visualGitCommand("diff", "--cached") : visualGitCommand("diff");
        if (!commit.matches("[0-9a-fA-F]{7,64}")) throw new IllegalArgumentException("Commit unavailable");
        return visualGitCommand("show", "--format=", "--root", "--diff-merges=first-parent", commit);
    }

    private String resolveCommit(File root, String reference, AsyncJobService.JobToken token) {
        var result = runCommand(root, List.of("git", "rev-parse", "--verify", "--end-of-options", reference + "^{commit}"), token);
        String hash = result.stdout.strip();
        if (result.exitCode != 0 || !hash.matches("[0-9a-fA-F]{40,64}")) {
            throw new IllegalArgumentException("Unknown Git revision: " + reference);
        }
        return hash;
    }

    private String requireGitDiffListing(CommandResult result) {
        String output = requireGitDiffOutput(result);
        if (output.endsWith("\n[shed: output truncated]")) throw new IllegalStateException("Git listing exceeds the output limit.");
        return output;
    }

    private String requireGitDiffOutput(CommandResult result) {
        if (result.exitCode != 0) throw new IllegalStateException(gitError(result));
        return result.stdout;
    }


    void refreshGitContext() {
        File directory = gitWorkingDirectory().toPath().toAbsolutePath().normalize().toFile();
        if (!directory.equals(cachedGitWorkingDirectory)) {
            if (gitContextJobId >= 0) editor.asyncJobService.cancel(gitContextJobId);
            gitContextJobId = -1;
            cachedGitWorkingDirectory = directory;
            cachedGitRoot = null;
            cachedGitRootResolved = false;
            editor.gitBranch = "";
            editor.requestStatusBarRefresh();
        }
        if (cachedGitRootResolved || gitContextJobId >= 0) return;
        gitContextJobId = editor.asyncJobService.submit("Git workspace context", token -> {
            File root = resolveGitRoot(directory, token);
            String branch = root == null || token.isCancelled() ? "" : resolveBranchName(root, token);
            if ("HEAD".equals(branch) && !token.isCancelled()) {
                CommandResult detached = runCommand(root, List.of("git", "rev-parse", "--short", "HEAD"), token);
                if (detached.exitCode == 0) branch = detached.stdout.strip();
            }
            return new GitContext(root, branch);
        }, (job, context, error) -> {
            if (job.getId() != gitContextJobId) return;
            gitContextJobId = -1;
            if (editor.closingDown || !directory.equals(gitWorkingDirectory().toPath().toAbsolutePath().normalize().toFile())
                || error != null || context == null) return;
            cachedGitRoot = context.root();
            cachedGitRootResolved = true;
            editor.gitBranch = context.branch();
            editor.requestStatusBarRefresh();
            refreshGitGutter();
        });
    }

    private record GitContext(File root, String branch) { }

    void refreshGitGutter() {
        refreshGitContext();
        FileBuffer buffer = editor.getCurrentBuffer();
        if (buffer == null || !buffer.hasFilePath()) return;
        editor.clearGitBlameCache();
        String filePath = buffer.getFilePath();
        File gitRoot = cachedGitRoot;
        if (gitRoot == null) return;
        if (gitGutterJobId >= 0) {
            editor.asyncJobService.cancel(gitGutterJobId);
        }
        long generation = ++gitGutterGeneration;
        gitGutterJobId = editor.asyncJobService.submit("Git gutter", token -> {
            long started = System.nanoTime();
            CommandResult result = runCommand(gitRoot, List.of("git", "diff", "HEAD", "--unified=0", "--", filePath));
            Set<Integer> added = new HashSet<>();
            Set<Integer> modified = new HashSet<>();
            Set<Integer> deletedAfter = new HashSet<>();
            if (result.exitCode == 0 && result.stdout != null) {
                parseUnifiedDiffForGutter(result.stdout, added, modified, deletedAfter);
            }
            if (editor.perfService != null) {
                editor.perfService.recordDuration("git.gutter", started, filePath);
            }
            return new GitGutterUpdate(filePath, added, modified, deletedAfter);
        }, (snapshot, update, error) -> {
            if (generation != gitGutterGeneration || error != null || update == null) {
                return;
            }
            gitGutterJobId = -1;
            FileBuffer current = editor.getCurrentBuffer();
            EditorPane pane = editor.getActivePane();
            if (current != null && update.filePath().equals(current.getFilePath()) && pane != null) {
                pane.getLineNumberPanel().updateGitDiffMarkers(update.added(), update.modified(), update.deletedAfter());
            }
        });
    }

    private record GitGutterUpdate(String filePath, Set<Integer> added, Set<Integer> modified, Set<Integer> deletedAfter) {
    }


    void parseUnifiedDiffForGutter(String diff, Set<Integer> added, Set<Integer> modified, Set<Integer> deletedAfter) {
        // parse @@ -oldStart[,oldCount] +newStart[,newCount] @@ lines
        for (String line : diff.split("\n")) {
            if (!line.startsWith("@@")) continue;
            int plusIdx = line.indexOf('+', 3);
            if (plusIdx < 0) continue;
            int spaceAfter = line.indexOf(' ', plusIdx);
            if (spaceAfter < 0) spaceAfter = line.indexOf('@', plusIdx + 1);
            if (spaceAfter < 0) continue;
            String newRange = line.substring(plusIdx + 1, spaceAfter);
            String[] parts = newRange.split(",");
            int newStart, newCount;
            try {
                newStart = Integer.parseInt(parts[0]);
                newCount = parts.length > 1 ? Integer.parseInt(parts[1]) : 1;
            } catch (NumberFormatException e) { continue; }
            // determine old count
            int minusIdx = line.indexOf('-', 3);
            int oldCount = 0;
            if (minusIdx >= 0) {
                int minusEnd = line.indexOf(' ', minusIdx);
                if (minusEnd < 0) minusEnd = plusIdx;
                String oldRange = line.substring(minusIdx + 1, minusEnd);
                String[] oldParts = oldRange.split(",");
                try { oldCount = oldParts.length > 1 ? Integer.parseInt(oldParts[1]) : 1; } catch (NumberFormatException e) { continue; }
            }
            if (newCount == 0 && oldCount > 0) {
                // pure deletion
                deletedAfter.add(Math.max(0, newStart - 1));
            } else if (oldCount == 0 && newCount > 0) {
                // pure addition
                for (int i = 0; i < newCount; i++) added.add(newStart - 1 + i);
            } else {
                // modification
                for (int i = 0; i < newCount; i++) modified.add(newStart - 1 + i);
            }
        }
    }


    String showGitLog(File gitRoot,String args){
        int count=20;try{if(args!=null&&!args.isBlank())count=Math.max(1,Math.min(200,Integer.parseInt(args.trim())));}catch(NumberFormatException invalid){return "Usage: :git log [count]";}
        if(!editor.configManager.getGitHistoryEnabled()||!editor.configManager.getGitPanelPresentationEnabled())return showAsciiGitLog(gitRoot,count);
        if (editor.toolWindowHost != null) editor.toolWindowHost.gitPanel().setHistoryLimit(count);
        SourceControlPanel.open(editor, SourceControlPanel.Section.HISTORY, null);return "Git history opened";
    }

    String showGitGraph(File gitRoot, String args) {
        int count = 20;
        if (args != null && !args.isBlank()) {
            try {
                count = Math.max(1, Math.min(200, Integer.parseInt(args.trim())));
            } catch (NumberFormatException e) {
                return "Usage: :git log [count]";
            }
        }
        if (editor.configManager.getGitHistoryEnabled() && editor.configManager.getGitPanelPresentationEnabled()) {
            if (editor.toolWindowHost != null) editor.toolWindowHost.gitPanel().setHistoryLimit(count);
            SourceControlPanel.open(editor, SourceControlPanel.Section.HISTORY, null);
            return "Git graph opened";
        }
        return showAsciiGitLog(gitRoot, count);
    }

    private GitGraphModel.Snapshot loadGitGraph(File root, int count, AsyncJobService.JobToken token) {
        if (root == null) return GitGraphModel.unavailable("Not inside a Git repository.");
        CommandResult result = runCommand(root, List.of("git", "log", "--all", "--topo-order", "--date=relative", "-z",
            "--format=%H%x00%P%x00%D%x00%s%x00%an%x00%ad", "-n", String.valueOf(count)), token);
        if (token.isCancelled()) return GitGraphModel.unavailable("Git graph refresh cancelled.");
        return GitGraphModel.fromCommand(root, result);
    }

    private String showAsciiGitLog(File gitRoot, int count) {
        List<String> command = new ArrayList<>();
        command.add("git");
        command.add("log");
        command.add("--oneline");
        command.add("--decorate");
        command.add("--graph");
        command.add("-n");
        command.add(String.valueOf(count));
        CommandResult result = runCommand(gitRoot, command);
        if (result.exitCode != 0) {
            return gitError(result);
        }
        String body = result.stdout.strip();
        if (body.isEmpty()) {
            body = "(no commits)";
        }
        ShedInformationDialog.showFor(editor, "Git Graph", "repo: " + gitRoot.getAbsolutePath() + "\n\n" + body + "\n");
        return "Showing git log";
    }


    /** Why name cannot be a new branch name, or null. Kept strict: it is passed to git as an argument. */
    static String branchNameProblem(String name) {
        if (name == null || name.isBlank()) return "Enter a branch name";
        if (name.length() > 200) return "Branch name is too long";
        if (!name.matches("[A-Za-z0-9._/-]+") || name.startsWith("-") || name.startsWith("/") || name.endsWith("/") || name.endsWith(".")
            || name.endsWith(".lock") || name.contains("..") || name.contains("//") || name.contains("/.") || name.startsWith(".") || name.equals("HEAD"))
            return "Use letters, digits, '.', '_', '-' and '/' only, for example feature/login";
        return null;
    }

    String showGitBranches(File gitRoot) {
        CommandResult result = runCommand(gitRoot, List.of("git", "branch", "--all", "--verbose"));
        if (result.exitCode != 0) {
            return gitError(result);
        }
        String body = result.stdout.strip();
        if (body.isEmpty()) {
            body = "(no branches)";
        }
        GitBranchesPanel.showFor(editor, gitRoot.getAbsolutePath(), body,
            branch -> {
                String switched = runGitSwitch(gitRoot, branch);
                if ("Switch complete".equals(switched)) {
                    editor.gitBranch = resolveBranchName(gitRoot);
                    refreshGitGutter();
                }
                return switched;
            }, name -> {
                String problem = branchNameProblem(name);
                if (problem != null) return problem;
                String switched = runGitSwitch(gitRoot, "-c " + name);
                if (!"Switch complete".equals(switched)) return switched;
                editor.gitBranch = resolveBranchName(gitRoot);
                refreshGitGutter();
                return "Created and switched to " + name;
            }, () -> showGitBranches(gitRoot));
        return "Showing git branches";
    }

    private void showInteractiveGitBuffer(String title, String content, File gitRoot, InteractiveGitView view) {
        interactiveGitBuffer = null;
        interactiveGitRoot = null;
        interactiveGitView = null;
        editor.showToolReport(ToolWindowHost.Tab.GIT, title, content);

    }

    boolean isInteractiveGitBufferActive() {
        return interactiveGitBuffer != null && interactiveGitBuffer == editor.getCurrentBuffer()
            && interactiveGitRoot != null && interactiveGitView != null;
    }

    String openInteractiveGitSelection() {
        if (!isInteractiveGitBufferActive()) {
            return "No interactive Git selection";
        }
        String line = lineAtCaret();
        if (interactiveGitView == InteractiveGitView.BRANCHES) {
            String branch = localBranchName(line);
            if (branch == null) {
                return "Select a local branch";
            }
            String result = runGitSwitch(interactiveGitRoot, branch);
            if (!"Switch complete".equals(result)) {
                return result;
            }
            editor.gitBranch = resolveBranchName(interactiveGitRoot);
            refreshGitGutter();
            return showGitBranches(interactiveGitRoot);
        }
        String hash = commitHash(line);
        if (hash == null) {
            return "Select a commit";
        }
        return showGitCommitDetails(interactiveGitRoot, hash);
    }

    String openGitLogSelectionAtCaret() {
        return isInteractiveGitBufferActive() && interactiveGitView == InteractiveGitView.LOG
            ? openInteractiveGitSelection() : "";
    }

    private String lineAtCaret() {
        try {
            int line = editor.writingArea.getLineOfOffset(editor.writingArea.getCaretPosition());
            int start = editor.writingArea.getLineStartOffset(line);
            int end = editor.writingArea.getLineEndOffset(line);
            return editor.writingArea.getText(start, end - start);
        } catch (javax.swing.text.BadLocationException ignored) {
            return "";
        }
    }

    static String localBranchName(String line) {
        String value = line == null ? "" : line.strip();
        if (value.startsWith("* ")) {
            value = value.substring(2).stripLeading();
        }
        if (value.isEmpty() || value.startsWith("remotes/")) {
            return null;
        }
        int separator = value.indexOf(' ');
        if (separator <= 0) {
            return null;
        }
        String branch = value.substring(0, separator);
        return branch.startsWith("(") ? null : branch;
    }

    static String commitHash(String line) {
        Matcher matcher = Pattern.compile("\\b[0-9a-f]{7,64}\\b").matcher(line == null ? "" : line);
        return matcher.find() ? matcher.group() : null;
    }

    private String showGitCommitDetails(File gitRoot, String hash) {
        CommandResult result = runCommand(gitRoot, List.of("git", "show", "--decorate", "--format=fuller", "--stat", hash));
        if (result.exitCode != 0) {
            return gitError(result);
        }
        String body = result.stdout.strip();
        GitComparisonPanel.showText(editor, "Commit " + hash, gitRoot.getAbsolutePath(), body);
        interactiveGitBuffer = null;
        interactiveGitRoot = null;
        interactiveGitView = null;
        return "Showing commit " + hash;
    }

    private String resolveBranchName(File gitRoot) {
        return resolveBranchName(gitRoot, null);
    }

    private String resolveBranchName(File gitRoot, AsyncJobService.JobToken token) {
        CommandResult result = runCommand(gitRoot, List.of("git", "rev-parse", "--abbrev-ref", "HEAD"), token);
        return result.exitCode == 0 ? result.stdout.strip() : "";
    }


    String runGitAdd(File gitRoot, String args) {
        if (!editor.configManager.getGitStagingEnabled()) {
            return "Git staging disabled by git.staging.enabled=false";
        }
        List<String> pathSpecs = splitWhitespaceArgs(args);
        if (pathSpecs.isEmpty()) {
            return "Usage: :git add <pathspec...>";
        }
        List<String> command = new ArrayList<>();
        command.add("git");
        command.add("add");
        command.add("--");
        command.addAll(pathSpecs);
        CommandResult result = runCommand(gitRoot, command);
        if (result.exitCode != 0) {
            return gitError(result);
        }
        return "git add complete";
    }


    String runGitRestoreStaged(File gitRoot, String args) {
        if (!editor.configManager.getGitStagingEnabled()) {
            return "Git staging disabled by git.staging.enabled=false";
        }
        List<String> pathSpecs = splitWhitespaceArgs(args);
        if (pathSpecs.isEmpty()) {
            return "Usage: :git restore <pathspec...>";
        }
        List<String> command = new ArrayList<>();
        command.add("git");
        command.add("restore");
        command.add("--staged");
        command.add("--");
        command.addAll(pathSpecs);
        CommandResult result = runCommand(gitRoot, command);
        if (result.exitCode != 0) {
            return gitError(result);
        }
        return "git restore --staged complete";
    }

    String runGitRestoreWorktree(File gitRoot, String args) {
        List<String> pathSpecs = splitWhitespaceArgs(args);
        if (pathSpecs.isEmpty()) return "Usage: Git restore requires a path";
        List<String> command = new ArrayList<>();
        command.add("git");
        command.add("restore");
        command.add("--worktree");
        command.add("--");
        command.addAll(pathSpecs);
        CommandResult result = runCommand(gitRoot, command);
        if (result.exitCode != 0) return gitError(result);
        editor.refreshGitGutter();
        return "git restore complete";
    }

    List<String> localBranchesForPanel(File gitRoot) {
        if (gitRoot == null) return List.of();
        CommandResult result = runCommand(gitRoot, List.of("git", "for-each-ref", "--format=%(refname:short)", "refs/heads"));
        if (result.exitCode != 0) return List.of();
        return result.stdout.lines().map(String::strip).filter(value -> !value.isEmpty()).sorted().toList();
    }


    String runGitCommit(File gitRoot, String message) {
        return runGitCommit(gitRoot, message, true);
    }

    String runGitCommit(File gitRoot, String message, boolean report) {
        if (message == null || message.isBlank()) {
            return "Usage: :git commit <message>";
        }
        List<String> command = new ArrayList<>();
        command.add("git");
        command.add("commit");
        command.add("-m");
        command.add(message.trim());
        CommandResult result = runCommand(gitRoot, command);
        if (result.exitCode != 0) {
            return gitError(result);
        }
        String body = result.stdout.strip();
        if (body.isEmpty()) {
            body = "commit created";
        }
        if (editor.toolWindowHost == null || !editor.toolWindowHost.isSelected(ToolWindowHost.Tab.GIT)) {
            if (report) editor.showToolReport(ToolWindowHost.Tab.GIT, "[git commit]", body + "\n");
        }
        return "Commit complete";
    }


    String runGitAmend(File gitRoot, String argument) {
        if (!gitHeadExists(gitRoot)) {
            return "Git error: cannot amend before first commit";
        }
        String trimmed = argument == null ? "" : argument.trim();
        List<String> command = new ArrayList<>();
        command.add("git");
        command.add("commit");
        command.add("--amend");
        if (trimmed.isEmpty()) {
            return "Usage: :git amend <message> or :git amend --no-edit";
        }
        if ("--no-edit".equals(trimmed)) {
            command.add("--no-edit");
        } else {
            command.add("-m");
            command.add(trimmed);
        }
        CommandResult result = runCommand(gitRoot, command);
        if (result.exitCode != 0) {
            return gitError(result);
        }
        String body = result.stdout.strip();
        if (body.isEmpty()) {
            body = "commit amended";
        }
        if (editor.toolWindowHost == null || !editor.toolWindowHost.isSelected(ToolWindowHost.Tab.GIT)) {
            editor.showToolReport(ToolWindowHost.Tab.GIT, "[git amend]", body + "\n");
        }
        return "Amend complete";
    }


    boolean gitHeadExists(File gitRoot) {
        CommandResult result = runCommand(gitRoot, List.of("git", "rev-parse", "--verify", "HEAD"));
        return result.exitCode == 0;
    }


    String runGitCheckout(File gitRoot, String argument) {
        if (argument == null || argument.isBlank()) {
            return "Usage: :git checkout <branch|path>";
        }
        List<String> command = new ArrayList<>();
        command.add("git");
        command.add("checkout");
        command.addAll(splitWhitespaceArgs(argument));
        CommandResult result = runCommand(gitRoot, command);
        if (result.exitCode != 0) {
            return gitError(result);
        }
        String output = result.stdout.strip();
        if (!output.isEmpty() && (editor.toolWindowHost == null || !editor.toolWindowHost.isSelected(ToolWindowHost.Tab.GIT))) {
            editor.showToolReport(ToolWindowHost.Tab.GIT, "[git checkout]", output + "\n");
        }
        editor.gitBranch = resolveBranchName(gitRoot);
        editor.clearGitBlameCache();
        editor.updateStatusBar();
        return "Checkout complete";
    }


    String runGitSwitch(File gitRoot, String argument) {
        if (argument == null || argument.isBlank()) {
            return "Usage: :git switch <branch>";
        }
        List<String> command = new ArrayList<>();
        command.add("git");
        command.add("switch");
        command.addAll(splitWhitespaceArgs(argument));
        CommandResult result = runCommand(gitRoot, command);
        if (result.exitCode != 0) {
            return gitError(result);
        }
        String output = result.stdout.strip();
        if (!output.isEmpty() && (editor.toolWindowHost == null || !editor.toolWindowHost.isSelected(ToolWindowHost.Tab.GIT))) {
            editor.showToolReport(ToolWindowHost.Tab.GIT, "[git switch]", output + "\n");
        }
        editor.gitBranch = resolveBranchName(gitRoot);
        editor.clearGitBlameCache();
        editor.updateStatusBar();
        return "Switch complete";
    }

    String showGitPermalink(File gitRoot, String argument) {
        FileBuffer buffer = editor.getCurrentBuffer();
        if (buffer == null || !buffer.hasFilePath()) return ":git permalink requires a file-backed buffer";
        String relativePath = relativizeAgainstGitRoot(gitRoot, new File(buffer.getFilePath()));
        if (relativePath == null || relativePath.isBlank()) return "Current file is outside git root";
        int startLine = editor.getCurrentLineNumber();
        int endLine = startLine;
        if (argument != null && !argument.isBlank()) {
            try {
                String value = argument.strip();
                java.util.regex.Matcher range = java.util.regex.Pattern.compile("([1-9][0-9]*)(?:-([1-9][0-9]*))?").matcher(value);
                if (!range.matches()) throw new NumberFormatException();
                startLine = Integer.parseInt(range.group(1));
                endLine = range.group(2) == null ? startLine : Integer.parseInt(range.group(2));
                if (endLine < startLine) throw new NumberFormatException();
            } catch (NumberFormatException error) {
                return "Usage: :git permalink [positive-line|start-end]";
            }
        }
        CommandResult remote = runCommand(gitRoot, List.of("git", "remote", "get-url", "origin"));
        if (remote.exitCode != 0 || remote.stdout == null || remote.stdout.isBlank()) return "Git permalink requires an origin remote";
        CommandResult revision = runCommand(gitRoot, List.of("git", "rev-parse", "--verify", "HEAD"));
        if (revision.exitCode != 0 || revision.stdout == null || revision.stdout.isBlank()) return "Git permalink requires a committed HEAD";
        try {
            String link = GitPermalink.create(remote.stdout.strip(), revision.stdout.strip(), relativePath.replace(File.separatorChar, '/'), startLine, endLine);
            editor.showToolReport(ToolWindowHost.Tab.GIT, "[git permalink]", link + "\n");
            return "Showing immutable Git permalink";
        } catch (IllegalArgumentException error) {
            return "Git permalink unavailable: " + error.getMessage();
        }
    }


    String runGitHunkCommand(File gitRoot, String argument) {
        List<String> args = splitWhitespaceArgs(argument);
        if (args.isEmpty()) {
            return "Usage: :git hunk stage|unstage|revert [line]";
        }
        String action = args.get(0).toLowerCase(Locale.ROOT);
        if (("stage".equals(action) || "unstage".equals(action)) && !editor.configManager.getGitStagingEnabled()) {
            return "Git staging disabled by git.staging.enabled=false";
        }
        int line = editor.getCurrentLineNumber();
        if (args.size() >= 2) {
            try {
                line = Math.max(1, Integer.parseInt(args.get(1)));
            } catch (NumberFormatException e) {
                return "Invalid line for :git hunk: " + args.get(1);
            }
        }
        FileBuffer buffer = editor.getCurrentBuffer();
        if (buffer == null || !buffer.hasFilePath()) {
            return ":git hunk requires a file-backed buffer";
        }
        String relativePath = relativizeAgainstGitRoot(gitRoot, new File(buffer.getFilePath()));
        if (relativePath == null || relativePath.isBlank()) {
            return "Current file is outside git root";
        }

        boolean reverting = "revert".equals(action) || "discard".equals(action);
        if (reverting && buffer.isModified()) {
            // The hunk comes from the file on disk, and reverting reloads it, which would drop these edits.
            return "Save or undo unsaved edits in " + buffer.getDisplayName() + " before reverting a hunk";
        }
        if (reverting && !java.awt.GraphicsEnvironment.isHeadless() && !FileConfirmationDialog.confirm(editor, "Revert hunk?",
            relativePath, "Reverting removes the working-tree change at line " + line + " from this file.", "Revert Hunk")) {
            return "Hunk revert cancelled";
        }

        boolean useCached = "unstage".equals(action);
        CommandResult diff = runCommand(gitRoot, useCached
            ? List.of("git", "diff", "--cached", "-U0", "--", relativePath)
            : List.of("git", "diff", "-U0", "--", relativePath));
        if (diff.exitCode != 0) {
            return gitError(diff);
        }
        if (diff.stdout == null || diff.stdout.isBlank()) {
            return "No matching diff hunks";
        }

        String selectedPatch = selectGitHunkPatch(diff.stdout, line);
        if (selectedPatch == null || selectedPatch.isBlank()) {
            return "No hunk found for line " + line;
        }

        List<String> applyCommand = new ArrayList<>();
        applyCommand.add("git");
        applyCommand.add("apply");
        if ("stage".equals(action)) {
            applyCommand.add("--cached");
        } else if ("unstage".equals(action)) {
            applyCommand.add("-R");
            applyCommand.add("--cached");
        } else if ("revert".equals(action) || "discard".equals(action)) {
            applyCommand.add("-R");
        } else {
            return "Usage: :git hunk stage|unstage|revert [line]";
        }
        applyCommand.add("--unidiff-zero");
        applyCommand.add("-");

        CommandResult applied = editor.runExternalCommand(
            applyCommand,
            gitRoot,
            selectedPatch,
            null,
            editor.configManager.getProcessTimeoutMs(),
            editor.configManager.getProcessOutputMaxBytes(),
            true
        );
        if (applied.exitCode != 0) {
            return gitError(applied);
        }

        if ("revert".equals(action) || "discard".equals(action)) {
            try {
                buffer.load(editor.configManager);
                if (buffer == editor.getCurrentBuffer()) {
                    editor.loadBufferIntoEditor(buffer);
                    editor.writingArea.setCaretPosition(Math.min(editor.writingArea.getCaretPosition(), editor.writingArea.getText().length()));
                }
            } catch (IOException ignored) {
            }
        }
        refreshGitGutter();
        return "git hunk " + action + " complete (line " + line + ")";
    }


    String selectGitHunkPatch(String diff, int line) {
        if (diff == null || diff.isBlank()) {
            return null;
        }
        String[] lines = diff.split("\n", -1);
        List<String> header = new ArrayList<>();
        int cursor = 0;
        while (cursor < lines.length && !lines[cursor].startsWith("@@")) {
            header.add(lines[cursor]);
            cursor++;
        }
        if (cursor >= lines.length) {
            return null;
        }

        while (cursor < lines.length) {
            int hunkStart = cursor;
            String marker = lines[cursor];
            cursor++;
            while (cursor < lines.length && !lines[cursor].startsWith("@@")) {
                cursor++;
            }
            int hunkEnd = cursor;

            if (gitHunkContainsLine(marker, line)) {
                StringBuilder patch = new StringBuilder();
                for (String headerLine : header) {
                    patch.append(headerLine).append("\n");
                }
                for (int i = hunkStart; i < hunkEnd; i++) {
                    patch.append(lines[i]).append("\n");
                }
                return patch.toString();
            }
        }
        return null;
    }


    boolean gitHunkContainsLine(String marker, int line) {
        if (marker == null || !marker.startsWith("@@")) {
            return false;
        }
        Matcher matcher = Pattern.compile("@@ -\\d+(?:,(\\d+))? \\+(\\d+)(?:,(\\d+))? @@").matcher(marker);
        if (!matcher.find()) {
            return false;
        }
        int newStart;
        int newCount;
        try {
            newStart = Integer.parseInt(matcher.group(2));
            String countRaw = matcher.group(3);
            newCount = countRaw == null || countRaw.isBlank() ? 1 : Integer.parseInt(countRaw);
        } catch (NumberFormatException e) {
            return false;
        }
        if (newCount == 0) {
            return line == newStart || line == Math.max(1, newStart - 1);
        }
        return line >= newStart && line < (newStart + newCount);
    }


    String relativizeAgainstGitRoot(File gitRoot, File file) {
        if (gitRoot == null || file == null) {
            return null;
        }
        try {
            Path rootPath = gitRoot.getCanonicalFile().toPath();
            Path filePath = file.getCanonicalFile().toPath();
            if (!filePath.startsWith(rootPath)) {
                return null;
            }
            return rootPath.relativize(filePath).toString();
        } catch (IOException e) {
            return null;
        }
    }


    String showGitHelp() {
        editor.showToolReport(ToolWindowHost.Tab.GIT, "[git help]",
            "Git commands\n\n"
                + ":git                  Show status\n"
                + ":git status|st        Show status\n"
                + ":git workbench        Open graphical read-only changes/diff/hunk workbench\n"
                + ":git conflict         Open graphical conflict-resolution document\n"
                + ":git history          Open graphical local history and explicit remote controls\n"
                + ":git worktrees|stash  Open graphical worktree and stash controls\n"
                + ":git diff [args]      Browse Git diffs or show an explicit comparison in a popup\n"
                + ":git hunks            Browse changed files and jump to diff hunks\n"
                + ":git log [count]      Show compact history\n"
                + ":git branch           Show branch list\n"
                + ":git add|stage <paths...> Stage paths\n"
                + ":git restore|unstage <paths> Unstage paths\n"
                + ":git hunk stage|unstage|revert [line] Hunk action at current/line\n"
                + ":git commit <msg>     Commit staged changes\n"
                + ":git amend <msg>      Amend last commit message/content\n"
                + ":git checkout <arg>   Checkout branch/path\n"
                + ":git switch <branch>  Switch branch\n"
                + ":git permalink [line|start-end] Show an immutable GitHub/GitLab/Bitbucket source link\n");
        return "Showing git help";
    }


    List<String> splitWhitespaceArgs(String args) {
        return parseQuotedArguments(args);
    }


    List<String> parseQuotedArguments(String raw) {
        List<String> tokens = new ArrayList<>();
        if (raw == null || raw.isBlank()) {
            return tokens;
        }
        StringBuilder current = new StringBuilder();
        boolean escaped = false;
        char quote = '\0';
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (escaped) {
                current.append(c);
                escaped = false;
                continue;
            }
            if (c == '\\') {
                escaped = true;
                continue;
            }
            if (quote != '\0') {
                if (c == quote) {
                    quote = '\0';
                } else {
                    current.append(c);
                }
                continue;
            }
            if (c == '\'' || c == '"') {
                quote = c;
                continue;
            }
            if (Character.isWhitespace(c)) {
                if (!current.isEmpty()) {
                    tokens.add(current.toString());
                    current.setLength(0);
                }
                continue;
            }
            current.append(c);
        }
        if (escaped) {
            current.append('\\');
        }
        if (!current.isEmpty()) {
            tokens.add(current.toString());
        }
        return tokens;
    }


    CommandResult runCommand(File workingDirectory, List<String> command) {
        return runCommand(workingDirectory, command, null);
    }

    CommandResult runCommand(File workingDirectory, List<String> command, AsyncJobService.JobToken token) {
        return editor.runExternalCommand(
            command,
            workingDirectory,
            null,
            token,
            editor.configManager.getProcessTimeoutMs(),
            editor.configManager.getProcessOutputMaxBytes(),
            true
        );
    }


    String gitError(CommandResult result) {
        String message = result.stderr == null ? "" : result.stderr.strip();
        if (message.isEmpty()) {
            message = result.stdout == null ? "" : result.stdout.strip();
        }
        if (message.isEmpty()) {
            message = "git command failed (exit " + result.exitCode + ")";
        }
        return "Git error: " + message;
    }

}
