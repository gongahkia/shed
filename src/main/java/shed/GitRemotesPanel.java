package shed;

import java.awt.BorderLayout;
import java.awt.FlowLayout;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.SwingConstants;

final class GitRemotesPanel extends JPanel {
    interface Loader {
        GitHistoryModel.Snapshot load(AsyncJobService.JobToken token);
        GitHistoryModel.RemoteResult run(GitHistoryModel.RemoteAction action, AsyncJobService.JobToken token);
    }

    private final Texteditor editor;
    private final Loader loader;
    private final JLabel repository = new JLabel("Repository: resolving…");
    private final JLabel state = new JLabel("Loading remotes…");
    private final JProgressBar progress = new JProgressBar();
    private final JLabel configuredRemotes = new JLabel();
    private final JScrollPane outputScroll = new JScrollPane();
    private final JTextArea operationOutput = readOnly();
    private final JButton refresh = FlatWorkbenchControls.button("Refresh");
    private final JButton fetch = FlatWorkbenchControls.button("Fetch");
    private final JButton pull = FlatWorkbenchControls.button("Pull (FF only)");
    private final JButton push = FlatWorkbenchControls.button("Push");
    private final JButton cancel = FlatWorkbenchControls.button("Cancel");
    private GitHistoryModel.Snapshot snapshot;
    private int activeJobId = -1;

    static void showFor(Texteditor editor, Loader loader) {
        GitRemotesPanel dialog = new GitRemotesPanel(editor, loader);
        SourceControlPanel.open(editor, SourceControlPanel.Section.REMOTES, dialog);
        dialog.refresh();
    }

    private GitRemotesPanel(Texteditor editor, Loader loader) {
        super(new BorderLayout(8, 8));
        this.editor = editor;
        this.loader = loader;
        AccessibilitySupport.describe(operationOutput, "Git remote operation output", "Read-only output from fetch, pull, or push.");
        repository.putClientProperty("html.disable", true);
        state.putClientProperty("html.disable", true);
        state.putClientProperty("shed.muted", true);
        state.addPropertyChangeListener("text", event -> state.setToolTipText(state.getText()));
        add(header(), BorderLayout.NORTH);
        add(content(), BorderLayout.CENTER);
        add(actions(), BorderLayout.SOUTH);
        updateRemoteActions();
    }

    private JPanel header() {
        JPanel text = new JPanel(new BorderLayout(0, 4));
        text.add(repository, BorderLayout.NORTH);
        state.setHorizontalAlignment(SwingConstants.LEFT);
        text.add(configuredRemotes, BorderLayout.CENTER);
        text.add(state, BorderLayout.SOUTH);
        progress.setIndeterminate(true);
        progress.setVisible(false);
        JPanel panel = new JPanel(new BorderLayout(8, 0));
        panel.setBorder(BorderFactory.createEmptyBorder(8, 8, 0, 8));
        panel.add(text, BorderLayout.CENTER);
        panel.add(progress, BorderLayout.EAST);
        return panel;
    }

    private JPanel content() {
        var panel = new JPanel(new BorderLayout());
        panel.setBorder(BorderFactory.createEmptyBorder(0, WorkbenchStyle.px(8), 0, WorkbenchStyle.px(8)));
        outputScroll.setViewportView(operationOutput);
        outputScroll.setBorder(BorderFactory.createTitledBorder("Operation Output"));
        outputScroll.setVisible(false);
        panel.add(outputScroll);
        return panel;
    }

    private JPanel actions() {
        refresh.addActionListener(event -> refresh());
        fetch.addActionListener(event -> startRemote(GitHistoryModel.RemoteAction.FETCH));
        pull.addActionListener(event -> startRemote(GitHistoryModel.RemoteAction.PULL));
        push.addActionListener(event -> startRemote(GitHistoryModel.RemoteAction.PUSH));
        cancel.addActionListener(event -> cancelActiveJob());
        cancel.setVisible(false);
        JPanel panel = new JPanel(new WrappingFlowLayout(new FlowLayout(FlowLayout.TRAILING, 6, 4)));
        panel.add(refresh);
        panel.add(fetch);
        panel.add(pull);
        panel.add(push);
        panel.add(cancel);
        return panel;
    }

    private void refresh() {
        if (activeJobId >= 0) return;
        setBusy(true);
        state.setText("Loading remotes…");
        int jobId = editor.asyncJobService.submit("Git remote refresh", token -> loader.load(token), (job, result, error) -> {
            if (!isDisplayable() || job.getId() != activeJobId) return;
            activeJobId = -1;
            setBusy(false);
            if (job.getStatus() == AsyncJobService.Status.CANCELLED) {
                state.setText("Git remote refresh cancelled.");
                return;
            }
            if (job.getStatus() != AsyncJobService.Status.SUCCEEDED || result == null) {
                state.setText(error == null ? job.getErrorMessage() : error.getMessage());
                return;
            }
            render(result);
        });
        activeJobId = jobId;
    }

    private void render(GitHistoryModel.Snapshot loaded) {
        snapshot = loaded;
        repository.setText(loaded.root().isBlank() ? "Repository: unavailable" : "Repository: " + loaded.root());
        repository.setToolTipText(loaded.root());
        configuredRemotes.putClientProperty("html.disable", true);
        configuredRemotes.setText(loaded.remotes().isEmpty() ? "No remotes configured" : String.join(", ", loaded.remotes()));
        state.setText(outputScroll.isVisible() && !remoteResult.isEmpty() ? remoteResult : loaded.available() ? " " : loaded.detail());
        updateRemoteActions();
    }

    private String remoteResult = "";

    private void startRemote(GitHistoryModel.RemoteAction action) {
        if (activeJobId >= 0) return;
        if (!remoteActionsEnabled()) {
            state.setText("Remote actions disabled by git.remote.actions.enabled=false");
            return;
        }
        if (snapshot == null || !snapshot.available()) {
            state.setText("Refresh available Git history before remote actions.");
            return;
        }
        if (snapshot.remotes().isEmpty()) {
            state.setText("No configured Git remote is available for " + action.label() + ".");
            return;
        }
        if (action.requiresConfirmation() && !confirm(action)) return;
        setBusy(true);
        state.setText("Running " + action.label() + "; cancel is available.");
        outputScroll.setVisible(false);
        operationOutput.setText("");
        int jobId = editor.asyncJobService.submit("Git remote " + action.label(), token -> loader.run(action, token), (job, result, error) -> {
            if (!isDisplayable() || job.getId() != activeJobId) return;
            activeJobId = -1;
            setBusy(false);
            if (job.getStatus() == AsyncJobService.Status.CANCELLED) {
                remoteResult = action.label() + " cancelled.";
                state.setText(remoteResult);
                return;
            }
            if (job.getStatus() != AsyncJobService.Status.SUCCEEDED || result == null) {
                remoteResult = action.label() + " failed: " + (error == null ? job.getErrorMessage() : error.getMessage());
                state.setText(remoteResult);
                return;
            }
            operationOutput.setText(result.detail());
            outputScroll.setVisible(!result.detail().isBlank());
            operationOutput.setCaretPosition(0);
            remoteResult = result.succeeded() ? action.label() + " completed." : action.label() + " failed.";
            state.setText(remoteResult);
            if (result.succeeded()) refresh();
        });
        activeJobId = jobId;
    }

    // Agent actions (AgentGitActions) press the same Fetch, Pull and Push buttons; Pull and Push ask the person first.
    JButton agentButton(GitHistoryModel.RemoteAction action) { return switch (action) { case FETCH -> fetch; case PULL -> pull; case PUSH -> push; }; }
    boolean agentBusy() { return activeJobId >= 0; }
    /** The outcome of the last Fetch, Pull or Push, kept while the remotes refresh afterwards; empty until one ends. */
    String agentRemoteResult() { return remoteResult; }
    void agentClearRemoteResult() { remoteResult = ""; }
    boolean agentLoaded() { return snapshot != null; }
    String agentState() { return state.getText(); }

    private boolean confirm(GitHistoryModel.RemoteAction action) {
        String message = switch (action) {
            case PULL -> "Run git pull --ff-only against the configured upstream? This can update the working tree.";
            case PUSH -> "Run git push to the configured remote? This publishes local commits.";
            default -> "Run " + action.label() + "?";
        };
        return PersonConfirmation.confirm(this, message, "Confirm " + action.label());
    }

    private void cancelActiveJob() {
        if (activeJobId < 0) return;
        if (editor.asyncJobService.cancel(activeJobId)) {
            state.setText("Cancellation requested…");
            cancel.setEnabled(false);
        }
    }

    private void setBusy(boolean busy) {
        progress.setVisible(busy);
        refresh.setEnabled(!busy);
        cancel.setVisible(busy);
        cancel.setEnabled(busy);
        if (busy) {
            fetch.setEnabled(false);
            pull.setEnabled(false);
            push.setEnabled(false);
        } else {
            updateRemoteActions();
        }
    }

    private void updateRemoteActions() {
        boolean enabled = remoteActionsEnabled() && snapshot != null && snapshot.available() && !snapshot.remotes().isEmpty();
        fetch.setVisible(enabled);
        pull.setVisible(enabled);
        push.setVisible(enabled);
        fetch.setEnabled(enabled);
        pull.setEnabled(enabled);
        push.setEnabled(enabled);
    }

    private boolean remoteActionsEnabled() {
        return editor.configManager.getGitRemoteActionsEnabled();
    }

    private static JTextArea readOnly() {
        JTextArea area = new JTextArea();
        area.setEditable(false);
        area.setLineWrap(false);
        return area;
    }
}
