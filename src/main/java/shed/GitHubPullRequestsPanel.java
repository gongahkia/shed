package shed;

import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.Dimension;
import java.io.IOException;
import java.util.HashSet;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import javax.swing.BorderFactory;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JTabbedPane;

final class GitHubPullRequestsPanel extends JPanel {
    interface Loader {
        GitHubPullRequestModel.Snapshot load(AsyncJobService.JobToken token);
        GitHubPullRequestDetailModel.Detail detail(String repository, GitHubPullRequestModel.PullRequest pullRequest, AsyncJobService.JobToken token);
        GitHubReviewSubmissionModel.Result submit(GitHubReviewSubmissionModel.Request request, AsyncJobService.JobToken token);
        CommandResult action(String repository, java.util.List<String> arguments, AsyncJobService.JobToken token);
        String currentBranch();
    }
    private final Texteditor editor;
    private final Loader loader;
    private final GitHubReviewDraftStore draftStore;
    private final JLabel state = new JLabel("Loading pull requests…");
    private final JLabel repository = new JLabel("Repository: resolving…");
    private final JProgressBar progress = new JProgressBar();
    private final DefaultListModel<GitHubPullRequestModel.PullRequest> pullRequests = new DefaultListModel<>();
    private final JList<GitHubPullRequestModel.PullRequest> list = new JList<>(pullRequests);
    private final JTextArea details = new JTextArea();
    private final JTextArea commits = new JTextArea();
    private final ChangeDiffView patch = SourceControlPanel.diffView();
    private final JComboBox<String> files = new JComboBox<>();
    private final JPanel changes = new JPanel(new BorderLayout(4, 4));
    private GitHubPullRequestDetailModel.Detail shown;
    private int detailJob = -1;
    private long detailRequest;
    private final JButton create = FlatWorkbenchControls.button("Create PR…");
    private final javax.swing.JMenuItem checkout = FlatWorkbenchControls.menuItem("Check Out…", () -> operate(false));
    private final javax.swing.JMenuItem merge = FlatWorkbenchControls.menuItem("Merge…", () -> operate(true));
    private final JButton more = FlatWorkbenchControls.more(checkout, merge);
    private final JLabel draftTarget = new JLabel("Select a pull request to create a local unsent draft.");
    private final JTextArea draft = new JTextArea();
    private final JComboBox<GitHubReviewSubmissionModel.Action> reviewAction = new JComboBox<>(GitHubReviewSubmissionModel.Action.values());
    private final JTextArea submissionResult = new JTextArea();
    private final JPanel submissionPanel = new JPanel(new BorderLayout());
    private final JButton refresh = FlatWorkbenchControls.button("Refresh");
    private final JButton saveDraft = FlatWorkbenchControls.button("Save Local Draft");
    private final JButton discardDraft = FlatWorkbenchControls.button("Discard Local Draft");
    private final JButton submitReview = FlatWorkbenchControls.button("Submit Review…");
    private final JButton cancel = FlatWorkbenchControls.button("Cancel");
    private final JTabbedPane content = new JTabbedPane();
    private final Map<GitHubReviewDraftStore.Target, String> workingDrafts = new HashMap<>();
    private final Map<GitHubReviewDraftStore.Target, GitHubReviewSubmissionModel.Result> submissionResults = new HashMap<>();
    private final Set<GitHubReviewSubmissionModel.Request> acknowledgedReviews = new HashSet<>();
    private GitHubReviewDraftStore.Target selectedDraftTarget;
    private int jobId = -1;

    static void showFor(Texteditor editor, GitHubReviewDraftStore draftStore, Loader loader) {
        GitHubPullRequestsPanel dialog = new GitHubPullRequestsPanel(editor, draftStore, loader);
        SourceControlPanel.open(editor, SourceControlPanel.Section.PULL_REQUESTS, dialog);
        dialog.refresh();
    }

    private GitHubPullRequestsPanel(Texteditor editor, GitHubReviewDraftStore draftStore, Loader loader) {
        super(new BorderLayout(8, 8));
        this.editor = editor;
        this.draftStore = draftStore;
        this.loader = loader;
        AccessibilitySupport.describe(list, "GitHub pull requests", "Open pull requests available from the configured repository.");
        AccessibilitySupport.describe(details, "Selected pull request details", "Read-only details and diff summary for the selected pull request.");
        AccessibilitySupport.describe(draft, "Local review draft", "Editable local review draft; it is not submitted until Submit Review is chosen.");
        repository.putClientProperty("html.disable", true);
        state.putClientProperty("html.disable", true);
        state.putClientProperty("shed.muted", true);
        state.addPropertyChangeListener("text", event -> state.setToolTipText(state.getText()));
        JPanel header = new JPanel(new BorderLayout(0, 4));
        header.setBorder(BorderFactory.createEmptyBorder(8, 8, 0, 8));
        header.add(repository, BorderLayout.NORTH);
        header.add(state, BorderLayout.SOUTH);
        add(header, BorderLayout.NORTH);
        details.setEditable(false);
        list.setSelectionMode(javax.swing.ListSelectionModel.SINGLE_SELECTION);
        WorkbenchStyle.emptyText(list, "No open pull requests");
        var renderer = new javax.swing.DefaultListCellRenderer();
        renderer.putClientProperty("html.disable", true);
        list.setCellRenderer(renderer);
        list.addListSelectionListener(event -> { if (!event.getValueIsAdjusting()) showPullRequest(list.getSelectedValue()); });
        JScrollPane entries = new JScrollPane(list);
        entries.setBorder(BorderFactory.createTitledBorder("Open pull requests"));
        entries.setMinimumSize(new java.awt.Dimension(0, 0));
        details.setLineWrap(true);
        details.setWrapStyleWord(true);
        commits.setEditable(false);
        patch.setName("github.pr.patch");
        files.setName("github.pr.files");
        var fileRenderer = new javax.swing.DefaultListCellRenderer();
        fileRenderer.putClientProperty("html.disable", true);
        files.setRenderer(fileRenderer);
        files.addActionListener(event -> renderPatch());
        files.setVisible(false);
        changes.add(files, BorderLayout.NORTH);
        changes.add(new JScrollPane(patch), BorderLayout.CENTER);
        AccessibilitySupport.describe(files, "Changed files", "Select a file to view its pull-request diff.");
        draft.setLineWrap(true); draft.setWrapStyleWord(true); draft.setEditable(false);
        JPanel draftPanel = new JPanel(new BorderLayout(0, 4));
        draftPanel.setBorder(BorderFactory.createEmptyBorder(4, 4, 4, 4));
        draftPanel.add(draftTarget, BorderLayout.NORTH);
        draftPanel.add(new JScrollPane(draft), BorderLayout.CENTER);
        draftPanel.add(draftActions(), BorderLayout.SOUTH);
        submissionResult.setEditable(false);
        submissionPanel.add(new JScrollPane(submissionResult), BorderLayout.CENTER);
        content.addTab("Changes", changes);
        content.addTab("Conversation", new JScrollPane(details));
        content.addTab("Commits", new JScrollPane(commits));
        content.addTab("Local Draft", draftPanel);
        content.setMinimumSize(new java.awt.Dimension(0, 0));
        javax.swing.JSplitPane split = new javax.swing.JSplitPane(javax.swing.JSplitPane.HORIZONTAL_SPLIT, entries, content);
        split.setResizeWeight(0.34);
        add(split, BorderLayout.CENTER);
        progress.setIndeterminate(true);
        progress.setVisible(false);
        refresh.addActionListener(event -> refresh());
        create.addActionListener(event -> create());
        saveDraft.addActionListener(event -> saveDraft());
        discardDraft.addActionListener(event -> discardDraft());
        submitReview.addActionListener(event -> submitReview());
        cancel.addActionListener(event -> cancel());
        cancel.setEnabled(false);
        JPanel actions = new JPanel(new WrappingFlowLayout(new FlowLayout(FlowLayout.TRAILING, 6, 4)));
        actions.add(progress);
        actions.add(cancel);
        actions.add(refresh);
        actions.add(create);
        actions.add(more);
        add(actions, BorderLayout.SOUTH);
        setBusy(false);
        javax.swing.SwingUtilities.invokeLater(() -> split.setDividerLocation(0.34));
    }

    private JPanel draftActions() {
        var actions = new JPanel(new WrappingFlowLayout(new FlowLayout(FlowLayout.LEADING, 6, 4)));
        AccessibilitySupport.describe(reviewAction, "Review action", "Choose what to submit when the review is ready.");
        actions.add(saveDraft);
        actions.add(discardDraft);
        actions.add(reviewAction);
        actions.add(submitReview);
        return actions;
    }

    private void refresh() {
        if (jobId >= 0) return;
        String selectedNumber = list.getSelectedValue() == null ? "" : list.getSelectedValue().number();
        cancelDetails();
        setBusy(true); state.setText("Loading pull requests…");
        int expected = editor.asyncJobService.submit("GitHub pull-request discovery", token -> loader.load(token), (job, snapshot, error) -> {
            if (!isDisplayable() || job.getId() != jobId) return;
            jobId = -1; setBusy(false);
            if (job.getStatus() == AsyncJobService.Status.CANCELLED) { state.setText("Pull-request discovery cancelled."); return; }
            if (error != null || snapshot == null) {
                state.setText(GitHubReviewFailureModel.unavailable("GitHub pull-request discovery failed: "
                    + (error == null ? job.getErrorMessage() : error.getMessage())).format()); return;
            }
            repository.setText(snapshot.repository().isBlank() ? "Repository: unavailable" : "Repository: " + snapshot.repository());
            repository.setToolTipText(snapshot.repository());
            state.setText(snapshot.detail()); pullRequests.clear(); details.setText("");
            for (GitHubPullRequestModel.PullRequest pullRequest : snapshot.pullRequests()) pullRequests.addElement(pullRequest);
            if (!snapshot.pullRequests().isEmpty()) {
                int index = 0;
                for (int i = 0; i < pullRequests.size(); i++) {
                    if (pullRequests.get(i).number().equals(selectedNumber)) index = i;
                }
                list.setSelectedIndex(index);
            }
        });
        jobId = expected;
    }

    private void cancel() { if (jobId >= 0 && editor.asyncJobService.cancel(jobId)) cancel.setEnabled(false); }
    private void setBusy(boolean busy) {
        progress.setVisible(busy); refresh.setEnabled(!busy);
        list.setEnabled(!busy);
        var selected = list.getSelectedValue();
        more.setVisible(selected != null);
        more.setEnabled(!busy);
        checkout.setEnabled(!busy && selected != null);
        boolean canMerge = selected != null && !selected.draft() && shown != null && !shown.head().isBlank();
        merge.setVisible(canMerge);
        merge.setEnabled(!busy && canMerge);
        create.setVisible(!currentRepository().isBlank());
        create.setEnabled(!busy);
        cancel.setVisible(busy); cancel.setEnabled(busy);
        boolean editable = !busy && selectedDraftTarget != null;
        draft.setEditable(editable);
        reviewAction.setEnabled(editable);
        saveDraft.setEnabled(editable);
        discardDraft.setEnabled(editable);
        submitReview.setEnabled(editable);
        content.setEnabledAt(content.indexOfTab("Local Draft"), selectedDraftTarget != null);
    }
    private void cancelDetails() {
        detailRequest++;
        if (detailJob >= 0) editor.asyncJobService.cancel(detailJob);
        detailJob = -1;
    }

    void loadDetails() {
        cancelDetails();
        var selected = list.getSelectedValue();
        String repo = currentRepository();
        if (selected == null || repo.isBlank() || jobId >= 0) return;
        String lastFile = (String) files.getSelectedItem();
        long request = detailRequest;
        patch.showPatch("Loading changed files…", editor.editorUiController.resolveGitDiffFont());
        state.setText("Loading pull request #" + selected.number() + "…");
        detailJob = editor.asyncJobService.submit("GitHub pull-request detail #" + selected.number(),
            token -> loader.detail(repo, selected, token), (job, detail, error) -> {
                if (!isDisplayable() || request != detailRequest) return;
                detailJob = -1;
                if (error != null || detail == null || !detail.available()) {
                    String message = error != null ? error.getMessage() : detail == null ? job.getErrorMessage() : detail.error();
                    state.setText(message);
                    patch.showPatch(message == null ? "Unable to load pull request." : message, editor.editorUiController.resolveGitDiffFont());
                    return;
                }
                shown = detail;
                setBusy(jobId >= 0);
                files.removeAllItems();
                files.addItem("All changed files");
                for (String path : detail.files()) files.addItem(path);
                if (lastFile != null) files.setSelectedItem(lastFile);
                files.setVisible(detail.files().size() > 1);
                renderPatch();
                details.setText(selected.title() + "\n" + detail.author() + " · " + detail.state()
                    + "\n+" + detail.additions() + " −" + detail.deletions() + " across " + detail.changedFiles()
                    + " files\n\n" + detail.body() + "\n\n" + detail.conversation());
                commits.setText(detail.commits());
                details.setCaretPosition(0);
                commits.setCaretPosition(0);
                if (jobId < 0) state.setText(detail.diffNotice().isBlank() ? "Changes for PR #" + selected.number() : detail.diffNotice());
            });
    }

    private void renderPatch() {
        if (shown == null || files.getSelectedIndex() < 0) return;
        patch.showPatch(files.getSelectedIndex() == 0 ? shown.patch()
            : shown.patchFor((String) files.getSelectedItem()), editor.editorUiController.resolveGitDiffFont());
    }

    private void create() {
        String repo = currentRepository();
        String branch = loader.currentBranch();
        if (repo.isBlank() || branch.isBlank()) { state.setText("Check out a local branch before creating a PR."); return; }
        var base = FlatWorkbenchControls.textField("Repository default");
        var head = FlatWorkbenchControls.textField("Head branch");
        head.setText(branch);
        var title = FlatWorkbenchControls.textField("Pull request title");
        var body = new JTextArea(5, 30);
        var draft = new javax.swing.JCheckBox("Create as draft");
        var form = new JPanel(new java.awt.GridLayout(0, 1, 0, 4));
        form.add(new JLabel("Base branch")); form.add(base);
        form.add(new JLabel("Head branch")); form.add(head);
        form.add(new JLabel("Title")); form.add(title);
        form.add(new JLabel("Description")); form.add(new JScrollPane(body)); form.add(draft);
        if (JOptionPane.showConfirmDialog(this, form, "Create Pull Request · " + repo,
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) return;
        if (head.getText().isBlank() || title.getText().isBlank()) { state.setText("A head branch and title are required."); return; }
        var arguments = new java.util.ArrayList<>(java.util.List.of("create", "--head=" + head.getText().strip(),
            "--title=" + title.getText().strip(), "--body=" + body.getText()));
        if (!base.getText().isBlank()) arguments.add("--base=" + base.getText().strip());
        if (draft.isSelected()) arguments.add("--draft");
        runAction(repo, arguments, "Create pull request");
    }

    private void operate(boolean merging) {
        var selected = list.getSelectedValue();
        String repo = currentRepository();
        if (selected == null || repo.isBlank()) return;
        String head = shown == null ? "" : shown.head();
        if (merging && head.isBlank()) return;
        String action = merging ? "Merge" : "Check Out";
        if (JOptionPane.showConfirmDialog(this, action + " " + repo + " PR #" + selected.number() + "?",
                action + " Pull Request", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE) != JOptionPane.YES_OPTION) return;
        var args = merging ? java.util.List.of("merge", selected.number(), "--merge", "--match-head-commit=" + head)
            : java.util.List.of("checkout", selected.number());
        runAction(repo, args, action);
    }

    private void runAction(String repo, java.util.List<String> args, String label) {
        if (jobId >= 0) return;
        setBusy(true);
        state.setText(label + "…");
        jobId = editor.asyncJobService.submit(label, token -> loader.action(repo, args, token), (job, result, error) -> {
            if (!isDisplayable() || job.getId() != jobId) return;
            jobId = -1;
            setBusy(false);
            if (job.getStatus() == AsyncJobService.Status.CANCELLED) {
                state.setText(label + " cancelled. Refresh to verify the current state.");
            } else if (error != null || result == null) {
                state.setText(error == null ? job.getErrorMessage() : error.getMessage());
            } else if (result.exitCode != 0) {
                state.setText(GitHubReviewFailureModel.fromResult(label, result, false).format());
            } else {
                editor.showMessage(result.stdout.isBlank() ? label + " completed." : result.stdout.strip());
                refresh();
            }
        });
    }

    private void showPullRequest(GitHubPullRequestModel.PullRequest pullRequest) {
        preserveWorkingDraft();
        cancelDetails();
        shown = null;
        files.removeAllItems();
        files.setVisible(false);
        patch.setText("");
        commits.setText("");
        if (pullRequest == null) {
            renderSubmissionResult(null);
            details.setText(""); selectedDraftTarget = null; draft.setText("");
            draftTarget.setText("Select a pull request to create a local unsent draft."); setBusy(jobId >= 0); return;
        }
        details.setText("#" + pullRequest.number() + "\nAuthor: " + pullRequest.author() + "\nUpdated: " + pullRequest.updatedAt()
            + "\nDraft: " + pullRequest.draft() + "\nURL: " + pullRequest.url() + "\n\n" + pullRequest.title());
        try {
            selectedDraftTarget = new GitHubReviewDraftStore.Target(currentRepository(), pullRequest.number());
            String body = workingDrafts.get(selectedDraftTarget);
            if (body == null) {
                GitHubReviewDraftStore.Draft saved = draftStore.load(selectedDraftTarget);
                body = saved == null ? "" : saved.body();
            }
            draft.setText(body);
            draftTarget.setText("Local unsent draft for " + selectedDraftTarget.repository() + " PR #" + selectedDraftTarget.pullRequest()
                + ". No server comment has been created.");
            renderSubmissionResult(submissionResults.get(selectedDraftTarget));
        } catch (IOException | IllegalArgumentException error) {
            selectedDraftTarget = null; draft.setText("");
            draftTarget.setText("Local draft unavailable: " + error.getMessage()); state.setText("Unable to load local draft: " + error.getMessage());
        }
        setBusy(jobId >= 0);
        loadDetails();
    }

    private void saveDraft() {
        if (selectedDraftTarget == null) { state.setText("Select a pull request before saving a local draft."); return; }
        try {
            draftStore.save(selectedDraftTarget, draft.getText());
            workingDrafts.put(selectedDraftTarget, draft.getText());
            state.setText("Saved local unsent draft for " + selectedDraftTarget.repository() + " PR #" + selectedDraftTarget.pullRequest()
                + "; no server comment was created.");
        } catch (IOException | IllegalArgumentException error) {
            state.setText("Unable to save local draft: " + error.getMessage());
        }
    }

    private void discardDraft() {
        if (selectedDraftTarget == null) { state.setText("Select a pull request before discarding a local draft."); return; }
        try {
            boolean discarded = draftStore.discard(selectedDraftTarget);
            workingDrafts.remove(selectedDraftTarget); draft.setText("");
            state.setText((discarded ? "Discarded" : "No saved") + " local draft for " + selectedDraftTarget.repository() + " PR #"
                + selectedDraftTarget.pullRequest() + "; no server comment was changed.");
        } catch (IOException error) {
            state.setText("Unable to discard local draft: " + error.getMessage());
        }
    }

    private void submitReview() {
        if (jobId >= 0 || selectedDraftTarget == null) { state.setText("Select a pull request before submitting a review."); return; }
        GitHubReviewSubmissionModel.Request request;
        try {
            request = new GitHubReviewSubmissionModel.Request(selectedDraftTarget,
                (GitHubReviewSubmissionModel.Action) reviewAction.getSelectedItem(), draft.getText());
            if (acknowledgedReviews.contains(request) || draftStore.acknowledged(request.target(), request.action().name(), request.body())) {
                GitHubReviewSubmissionModel.Result acknowledged = GitHubReviewSubmissionModel.alreadyAcknowledged();
                submissionResults.put(request.target(), acknowledged); renderSubmissionResult(acknowledged);
                state.setText(acknowledged.detail()); return;
            }
        } catch (IOException | IllegalArgumentException error) {
            state.setText("Unable to verify review submission: " + error.getMessage()); return;
        }
        if (!confirmSubmission(request)) return;
        setBusy(true); state.setText("Submitting " + request.action() + " review for " + request.target().repository() + " PR #" + request.target().pullRequest() + "…");
        int expected = editor.asyncJobService.submit("GitHub pull-request review #" + request.target().pullRequest(), token -> loader.submit(request, token), (job, result, error) -> {
            if (job.getId() != jobId) return;
            jobId = -1; setBusy(false);
            if (job.getStatus() == AsyncJobService.Status.CANCELLED) { state.setText("Review submission cancelled; no automatic retry will run."); return; }
            if (error != null || result == null) {
                GitHubReviewSubmissionModel.Result unavailable = GitHubReviewSubmissionModel.unavailable(
                    "Review submission returned no acknowledgement: " + (error == null ? job.getErrorMessage() : error.getMessage()));
                submissionResults.put(request.target(), unavailable); renderSubmissionResult(unavailable); state.setText(unavailable.detail()); return;
            }
            submissionResults.put(request.target(), result); renderSubmissionResult(result);
            if (!result.acknowledged()) { state.setText(result.detail() + " Local draft retained."); return; }
            acknowledgedReviews.add(request);
            workingDrafts.remove(request.target()); draft.setText("");
            try {
                draftStore.acknowledge(request.target(), request.action().name(), request.body());
                state.setText(result.detail() + " Local draft removed and acknowledgement recorded; no duplicate submission will be sent.");
            } catch (IOException storageError) {
                state.setText(result.detail() + " Local acknowledgement storage failed: " + storageError.getMessage() + ". Do not retry this review.");
            }
        });
        jobId = expected;
    }

    private boolean confirmSubmission(GitHubReviewSubmissionModel.Request request) {
        String message = "Submit a GitHub " + request.action() + " review?\n\n"
            + "Target: " + request.target().repository() + " PR #" + request.target().pullRequest() + "\n"
            + (request.body().isBlank() ? "Body: none\n" : "Body: current local draft\n")
            + "\nThis invokes the user-installed gh CLI once. It creates server-side review state and is not retried automatically.";
        return JOptionPane.showConfirmDialog(this, message, "Confirm GitHub Review Submission", JOptionPane.YES_NO_OPTION,
            JOptionPane.WARNING_MESSAGE) == JOptionPane.YES_OPTION;
    }

    private void renderSubmissionResult(GitHubReviewSubmissionModel.Result result) {
        if (result == null) {
            content.remove(submissionPanel);
            submissionResult.setText("");
            return;
        }
        if (content.indexOfComponent(submissionPanel) < 0) content.addTab("Submission Result", submissionPanel);
        submissionResult.setText("State: " + result.state() + "\n" + result.detail() + "\n\nExact gh server result:\n"
            + (result.serverResult().isBlank() ? "(no output)" : result.serverResult()));
        submissionResult.setCaretPosition(0);
    }

    private void preserveWorkingDraft() {
        if (selectedDraftTarget != null) workingDrafts.put(selectedDraftTarget, draft.getText());
    }

    private String currentRepository() {
        String value = repository.getText().replaceFirst("^Repository: ", "");
        return "unavailable".equals(value) || "resolving…".equals(value) ? "" : value;
    }
}
