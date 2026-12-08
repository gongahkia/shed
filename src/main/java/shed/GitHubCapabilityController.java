package shed;

import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import javax.swing.JOptionPane;

final class GitHubCapabilityController {
    private final Texteditor editor;
    private final GitHubReviewDraftStore reviewDraftStore;

    GitHubCapabilityController(Texteditor editor) {
        this.editor = editor;
        this.reviewDraftStore = new GitHubReviewDraftStore(Path.of(editor.configManager.getShedDirectoryPath(), GitHubReviewDraftStore.FILE_NAME));
    }

    String handle(String argument) {
        String subcommand = argument == null || argument.isBlank() ? "status" : argument.trim().toLowerCase();
        if ("prs".equals(subcommand) || "pulls".equals(subcommand)) return showPullRequests();
        if ("consent".equals(subcommand) || "enable".equals(subcommand)) return requestConsent();
        if ("disable".equals(subcommand)) return revokeConsent();
        if (!"status".equals(subcommand) && !"check".equals(subcommand)) return "Usage: :github [status|prs|consent|disable]";
        int jobId = editor.asyncJobService.submit("GitHub CLI capability check", token -> inspect(token), (job, report, error) -> {
            if (job.getStatus() == AsyncJobService.Status.CANCELLED) {
                editor.showMessage("GitHub CLI capability check cancelled");
            } else if (error != null || report == null) {
                editor.showMessage(GitHubReviewFailureModel.unavailable("GitHub CLI capability check failed: "
                    + (error == null ? job.getErrorMessage() : error.getMessage())).format());
            } else {
                ShedInformationDialog.showFor(editor, "GitHub Status", report.format());
                editor.showMessage(report.ready() ? "GitHub CLI capability check completed" : "GitHub CLI capability check requires remediation");
            }
        });
        return "GitHub CLI capability check started (local-only) job " + jobId;
    }

    private String requestConsent() {
        GitHubReviewConsent.State current = editor.configManager.getGitHubReviewConsent();
        if (current.enabled()) return "GitHub review integration already enabled; use :github disable to revoke consent.";
        String failure = askForConsent();
        return failure == null ? "GitHub review integration enabled by explicit consent." : failure;
    }

    // A successful approval returns null so the requested action can continue immediately.
    private String askForConsent() {
        if (editor.agentOwnsEditor()) return "Take back editor control to approve GitHub review.";
        String review = "Allow Shed to use GitHub for pull-request review?\n\n"
            + "Shed uses your installed gh client and its signed-in account to load pull requests on request.\n"
            + "Submitting a review still requires its own confirmation.\n"
            + "You can turn GitHub review off in Settings.";
        int choice = JOptionPane.showOptionDialog(editor, review, "Allow GitHub Review?", JOptionPane.YES_NO_OPTION,
            JOptionPane.QUESTION_MESSAGE, null, new String[] {"Yes", "No"}, "No");
        if (choice != JOptionPane.YES_OPTION) return "GitHub review consent not granted.";
        try {
            editor.configManager.grantGitHubReviewConsent();
            return null;
        } catch (IOException error) {
            return "Unable to persist GitHub review consent: " + error.getMessage();
        }
    }

    private String revokeConsent() {
        try {
            editor.configManager.setAndPersist("github.review.enabled", "false");
            editor.configManager.setAndPersist("github.review.consent.granted", "false");
            return "GitHub review integration disabled and consent revoked.";
        } catch (IOException error) {
            return "Unable to revoke GitHub review consent: " + error.getMessage();
        }
    }

    private String showPullRequests() {
        if (!editor.configManager.getGitHubReviewEnabled()) {
            String failure = askForConsent();
            if (failure != null) return failure;
        }
        File root = editor.resolveGitRoot();
        GitHubPullRequestsPanel.showFor(editor, reviewDraftStore, new GitHubPullRequestsPanel.Loader() {
            @Override public GitHubPullRequestModel.Snapshot load(AsyncJobService.JobToken token) { return loadPullRequests(root, token); }
            @Override public GitHubPullRequestDetailModel.Detail detail(String repository, GitHubPullRequestModel.PullRequest pullRequest,
                AsyncJobService.JobToken token) { return loadPullRequestDetail(root, repository, pullRequest, token); }
            @Override public GitHubReviewSubmissionModel.Result submit(GitHubReviewSubmissionModel.Request request, AsyncJobService.JobToken token) {
                return submitReview(root, request, token);
            }
            @Override public String currentBranch() {
                if (root == null) return "";
                var result = run(root, List.of("git", "symbolic-ref", "--quiet", "--short", "HEAD"), null);
                return result.exitCode == 0 ? result.stdout.strip() : "";
            }
            @Override public CommandResult action(String repository, List<String> arguments, AsyncJobService.JobToken token) {
                if (editor.agentOwnsEditor() || !matchesRepository(root, repository, token)) {
                    return new CommandResult(1, "", "GitHub review is disabled or the repository has changed.");
                }
                var command = new java.util.ArrayList<>(List.of("gh", "pr"));
                command.addAll(arguments);
                command.addAll(List.of("--repo", repository));
                return run(root, command, token);
            }
        });
        return "GitHub pull-request discovery opened";
    }

    private GitHubPullRequestModel.Snapshot loadPullRequests(File root, AsyncJobService.JobToken token) {
        if (root == null) return GitHubPullRequestModel.unavailable("Current workspace is not a Git repository.");
        CommandResult remote = run(root, List.of("git", "remote", "get-url", "origin"), token);
        String repository = GitHubCapabilityModel.repository(remote.stdout);
        if (remote.exitCode != 0 || repository.isBlank()) return GitHubPullRequestModel.unavailable("Origin is not a GitHub repository.");
        if (!editor.configManager.getGitHubReviewEnabled()) return GitHubPullRequestModel.unavailable("GitHub review consent was revoked before discovery.");
        String template = "{{range .}}{{.number}}{{\"\\x00\"}}{{.title}}{{\"\\x00\"}}{{.author.login}}{{\"\\x00\"}}{{.updatedAt}}{{\"\\x00\"}}{{.isDraft}}{{\"\\x00\"}}{{.url}}{{\"\\x00\"}}{{end}}";
        CommandResult result = run(root, List.of("gh", "pr", "list", "--repo", repository, "--state", "open", "--limit", "100", "--json",
            "number,title,author,updatedAt,isDraft,url", "--template", template), token);
        return GitHubPullRequestModel.fromResult(repository, result);
    }

    private GitHubPullRequestDetailModel.Detail loadPullRequestDetail(File root, String repository, GitHubPullRequestModel.PullRequest pullRequest,
        AsyncJobService.JobToken token) {
        if (pullRequest == null || pullRequest.number().isBlank()) return GitHubPullRequestDetailModel.fromResults(null, null, null);
        if (!matchesRepository(root, repository, token)) return GitHubPullRequestDetailModel.fromResults(null, null, null);
        String template = "{{.state}}{{\"\\x00\"}}{{.author.login}}{{\"\\x00\"}}{{.updatedAt}}{{\"\\x00\"}}{{.additions}}{{\"\\x00\"}}{{.deletions}}{{\"\\x00\"}}{{.changedFiles}}{{\"\\x00\"}}{{.body}}";
        CommandResult metadata = run(root, List.of("gh", "pr", "view", pullRequest.number(), "--repo", repository, "--json",
            "state,author,updatedAt,additions,deletions,changedFiles,body", "--template", template), token);
        CommandResult files = run(root, List.of("gh", "pr", "diff", pullRequest.number(), "--repo", repository, "--name-only"), token);
        CommandResult patch = run(root, List.of("gh", "pr", "diff", pullRequest.number(), "--repo", repository), token);
        var detail = GitHubPullRequestDetailModel.fromResults(metadata, files, patch);
        if (!detail.available() || token.isCancelled()) return detail;
        String separator = "{{\"\\x00\"}}";
        String activityTemplate = "{{.baseRefOid}}" + separator + "{{.headRefOid}}" + separator
            + "{{range .comments}}{{.author.login}}: {{.body}}{{println}}{{println}}{{end}}" + separator
            + "{{range .commits}}{{.oid}}  {{.messageHeadline}}{{println}}{{end}}";
        var activity = run(root, List.of("gh", "pr", "view", pullRequest.number(), "--repo", repository,
            "--json", "baseRefOid,headRefOid,comments,commits", "--template", activityTemplate), token);
        String[] fields = activity.stdout.split("\u0000", 4);
        boolean available = activity.exitCode == 0 && fields.length == 4 && !activity.stdout.endsWith("\n[shed: output truncated]");
        String comments = available ? fields[2].strip() : "Comment history unavailable.";
        String commits = available ? fields[3].strip() : "Commit history unavailable.";
        String rendered = detail.patch();
        String notice = "";
        if (editor.configManager.getDiffStyle() == DiffStyle.AMP) {
            String localPatch = available ? localPullRequestPatch(root, fields[0], fields[1], token) : null;
            if (localPatch == null) notice = "Showing GitHub’s patch. Amp-style is available after both revisions are present locally.";
            else rendered = localPatch;
        }
        return detail.withView(comments.isEmpty() ? "No comments." : comments, commits.isEmpty() ? "No commits." : commits,
            rendered, notice, available && fields[1].matches("[0-9a-f]{40,64}") ? fields[1] : "");
    }

    private String localPullRequestPatch(File root, String base, String head, AsyncJobService.JobToken token) {
        if (!base.matches("[0-9a-f]{40,64}") || !head.matches("[0-9a-f]{40,64}") || token.isCancelled()) return null;
        var result = run(root, List.of("git", "diff", "--diff-algorithm=histogram", "--find-renames",
            "--color=never", "--no-ext-diff", "--no-textconv", base + "..." + head, "--"), token);
        return result.exitCode == 0 && !result.stdout.endsWith("\n[shed: output truncated]") ? result.stdout : null;
    }

    private boolean matchesRepository(File root, String repository, AsyncJobService.JobToken token) {
        if (root == null || repository.isBlank() || !editor.configManager.getGitHubReviewEnabled()) return false;
        var remote = run(root, List.of("git", "remote", "get-url", "origin"), token);
        return remote.exitCode == 0 && repository.equals(GitHubCapabilityModel.repository(remote.stdout));
    }

    private GitHubReviewSubmissionModel.Result submitReview(File root, GitHubReviewSubmissionModel.Request request, AsyncJobService.JobToken token) {
        if (request == null) return GitHubReviewSubmissionModel.unavailable("Review request is unavailable; no gh command was run.");
        if (!editor.configManager.getGitHubReviewEnabled()) {
            return GitHubReviewSubmissionModel.unavailable("GitHub review consent was revoked; no gh command was run.");
        }
        if (editor.agentOwnsEditor() || !matchesRepository(root, request.target().repository(), token)) {
            return GitHubReviewSubmissionModel.unavailable("Repository has changed or review is unavailable.");
        }
        return GitHubReviewSubmissionModel.fromResult(run(root, GitHubReviewSubmissionModel.command(request), token));
    }

    private GitHubCapabilityModel.Report inspect(AsyncJobService.JobToken token) {
        File root = editor.resolveGitRoot();
        CommandResult version = run(List.of("gh", "--version"), token);
        CommandResult auth = run(List.of("gh", "auth", "status"), token);
        CommandResult remote = root == null ? new CommandResult(1, "", "no Git repository") : run(root, List.of("git", "remote", "get-url", "origin"), token);
        CommandResult prList = run(List.of("gh", "pr", "list", "--help"), token);
        CommandResult prView = run(List.of("gh", "pr", "view", "--help"), token);
        CommandResult api = run(List.of("gh", "api", "--help"), token);
        return GitHubCapabilityModel.inspect(editor.configManager.getGitHubReviewEnabled(), version, auth, remote, prList, prView, api);
    }

    private CommandResult run(List<String> command, AsyncJobService.JobToken token) {
        return run(new File("."), command, token);
    }

    private CommandResult run(File root, List<String> command, AsyncJobService.JobToken token) {
        return editor.runExternalCommand(command, root, null, token, editor.configManager.getProcessTimeoutMs(),
            editor.configManager.getProcessOutputMaxBytes(), true);
    }
}
