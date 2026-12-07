# Source Control

Open **View → Source Control** or search for **Source Control** in the command palette. All Git views share one resizable popup. The palette can still open individual views directly.

- **Working Copy** lists staged and unstaged changes. Select a file to inspect its patch. Stage or unstage the file, or select a text hunk and stage it individually. The commit composer appears once there are staged changes. Open **Hunks** above the diff to work with part of a file.
- **History** shows the branch graph. Select a commit to see its patch and choose a changed file. Scroll to load more history. **Compare** also accepts two refs, such as `main` and `HEAD`.
- **Pull Requests** loads the selected PR’s changed files, conversation, and commits. The first visit asks for permission to use the installed GitHub CLI. Keep an unsent review in **Local Draft**. Review submission, checkout, and merge have separate confirmations. To create a PR, push the source branch first, then choose **Create PR**.
- **Branches**, **Worktrees & Stashes**, and **Remotes** provide the repository operations. **Conflicts** provides a resolution editor. **Diff Hunks** can jump to source, and **Reflog** displays recent ref movements.

Use the diff style selector to switch between **Amp-style** and **Git**. Amp-style is the default. For pull requests, Amp-style compares the revisions locally when both are available. The popup displays GitHub’s patch when those revisions are missing.

The `:git` text commands remain available, and `:scm gui` opens the Git popup.
