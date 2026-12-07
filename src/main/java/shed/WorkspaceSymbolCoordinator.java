package shed;

import java.io.File;
import java.nio.file.Path;
import java.util.List;
import java.util.function.Consumer;

/** Coordinates explicit local workspace-symbol fallback work outside the EDT. */
final class WorkspaceSymbolCoordinator {
    private final Texteditor editor;
    private long activeRequest;
    private WorkspaceIndexService.CancellationSource activeCancellation;
    private WorkspaceSymbolService symbolSearchService;

    WorkspaceSymbolCoordinator(Texteditor editor) {
        this.editor = editor;
    }

    void close() {
        cancel();
        if (symbolSearchService != null) symbolSearchService.close();
    }

    void cancel() {
        activeRequest++;
        if (activeCancellation != null) activeCancellation.cancel();
        activeCancellation = null;
    }

    String search(String argument, Consumer<WorkspaceSymbolService.SearchResult> display) {
        String query = argument == null ? "" : argument.trim();
        if (query.isEmpty() || query.indexOf('\0') >= 0 || query.indexOf('\n') >= 0 || query.indexOf('\r') >= 0) {
            return "Usage: :workspace symbols <query>";
        }
        List<Path> roots = workspaceRoots();
        if (roots.isEmpty()) return "Workspace symbols require a directory";
        cancel();
        long request = activeRequest;
        WorkspaceIndexService.CancellationSource cancellation = new WorkspaceIndexService.CancellationSource();
        activeCancellation = cancellation;
        boolean persistentIndexEnabled = editor.configManager.getWorkspaceIndexEnabled();
        editor.asyncJobService.submit("local workspace symbols: " + query, token -> {
            token.onCancel(cancellation::cancel);
            return symbolSearchService().search(persistentIndexEnabled, roots, query, cancellation);
        }, (snapshot, result, error) -> complete(request, snapshot, result, error, display));
        return "Searching local symbols…";
    }

    private synchronized WorkspaceSymbolService symbolSearchService() {
        if (symbolSearchService == null) {
            WorkspaceIndexService index = new WorkspaceIndexService(Path.of(editor.configManager.getShedDirectoryPath(), "workspace-index"));
            symbolSearchService = new WorkspaceSymbolService(index, editor.symbolService);
        }
        return symbolSearchService;
    }

    private void complete(long request, AsyncJobService.JobSnapshot snapshot, WorkspaceSymbolService.SearchResult result,
                          Exception error, Consumer<WorkspaceSymbolService.SearchResult> display) {
        if (editor.closingDown || request != activeRequest) return;
        activeCancellation = null;
        if (snapshot != null && snapshot.getStatus() == AsyncJobService.Status.CANCELLED
            || result != null && result.state() == WorkspaceSymbolService.State.CANCELLED) return;
        if (error != null || result == null) {
            String message = error == null ? "No result returned" : error.getMessage();
            display.accept(new WorkspaceSymbolService.SearchResult(WorkspaceSymbolService.State.FAILED, List.of(), false, 0, 0, 0, message));
        } else display.accept(result);
    }

    private List<Path> workspaceRoots() {
        List<Path> roots = editor.workspaceController.roots();
        if (!roots.isEmpty()) return roots;
        FileBuffer current = editor.getCurrentBuffer();
        File base = current != null && current.hasFilePath() ? new File(current.getFilePath()).getParentFile() : editor.treeRoot;
        if (base == null || !base.isDirectory()) base = new File(".");
        File projectRoot = base;
        for (File cursor = base; cursor != null; cursor = cursor.getParentFile()) {
            if (new File(cursor, ".git").exists()) {
                projectRoot = cursor;
                break;
            }
        }
        return projectRoot.isDirectory() ? List.of(projectRoot.toPath()) : List.of();
    }
}
