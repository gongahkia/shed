package shed;

import java.util.ArrayList;
import java.util.List;

final class GitHubPullRequestDetailModel {
    record Detail(String state, String author, String updatedAt, String additions, String deletions, String changedFiles, String body,
        List<String> files, String patch, String error, String conversation, String commits, String diffNotice, String head) {
        Detail(String state, String author, String updatedAt, String additions, String deletions, String changedFiles,
               String body, List<String> files, String patch, String error) {
            this(state, author, updatedAt, additions, deletions, changedFiles, body, files, patch, error, "", "", "", "");
        }

        Detail withView(String conversation, String commits, String patch, String diffNotice, String head) {
            return new Detail(state, author, updatedAt, additions, deletions, changedFiles, body, files, patch, error,
                conversation, commits, diffNotice, head);
        }

        String patchFor(String path) {
            for (var block : patch.split("(?m)(?=^diff --git )")) {
                var header = block.split("(?m)^@@", 2)[0];
                if (header.lines().anyMatch(line -> pathMatches(line, "+++ ", "b/" + path)
                    || pathMatches(line, "rename to ", path)
                    || pathMatches(line, "copy to ", path)
                    || header.contains("+++ /dev/null") && pathMatches(line, "--- ", "a/" + path)
                    || line.equals("diff --git a/" + path + " b/" + path))) return block;
            }
            return "A separate patch is unavailable for this file. Choose All changed files to inspect the full patch.";
        }
        private static boolean pathMatches(String line, String prefix, String path) {
            if (!line.startsWith(prefix)) return false;
            String value = line.substring(prefix.length());
            if (value.endsWith("\t")) value = value.substring(0, value.length() - 1);
            if (value.startsWith("\"")) value = org.eclipse.jgit.util.QuotedString.GIT_PATH.dequote(value);
            return path.equals(value);
        }

        Detail {
            state = state == null ? "" : state;
            author = author == null ? "" : author;
            updatedAt = updatedAt == null ? "" : updatedAt;
            additions = additions == null ? "" : additions;
            deletions = deletions == null ? "" : deletions;
            changedFiles = changedFiles == null ? "" : changedFiles;
            body = body == null ? "" : body;
            files = files == null ? List.of() : List.copyOf(files);
            patch = patch == null ? "" : patch;
            error = error == null ? "" : error;
        }

        boolean available() { return error.isEmpty(); }
    }

    private GitHubPullRequestDetailModel() { }

    static Detail fromResults(CommandResult metadata, CommandResult files, CommandResult patch) {
        String failure = failure(metadata, "gh pr view");
        if (failure != null) return new Detail("", "", "", "", "", "", "", List.of(), "", failure);
        failure = failure(files, "gh pr diff --name-only");
        if (failure != null) return new Detail("", "", "", "", "", "", "", List.of(), "", failure);
        failure = failure(patch, "gh pr diff");
        if (failure != null) return new Detail("", "", "", "", "", "", "", List.of(), "", failure);
        List<String> fields = nulSeparated(metadata.stdout);
        if (fields.size() != 7) return new Detail("", "", "", "", "", "", "", List.of(), "",
            GitHubReviewFailureModel.malformed("gh pr view metadata").format());
        return new Detail(fields.get(0), fields.get(1), fields.get(2), fields.get(3), fields.get(4), fields.get(5), fields.get(6),
            lines(files.stdout), patch.stdout, "");
    }

    private static String failure(CommandResult result, String command) {
        if (result == null) return GitHubReviewFailureModel.unavailable(command + " returned no result.").format();
        if (result.exitCode != 0) return GitHubReviewFailureModel.fromResult(command, result, false).format();
        return result.stdout.endsWith("\n[shed: output truncated]") ? GitHubReviewFailureModel.malformed(command + " output was truncated").format() : null;
    }

    private static List<String> nulSeparated(String value) {
        List<String> fields = new ArrayList<>(); String source = value == null ? "" : value; int start = 0;
        for (int index = 0; index < source.length(); index++) if (source.charAt(index) == '\u0000') { fields.add(source.substring(start, index)); start = index + 1; }
        if (start != source.length()) fields.add(source.substring(start));
        return fields;
    }

    private static List<String> lines(String value) {
        List<String> files = new ArrayList<>();
        for (String line : (value == null ? "" : value).split("\\R")) if (!line.isBlank()) files.add(line);
        return files;
    }
}
