# Command Palette

The command palette is Shed’s discoverable surface for controls that run without user-supplied arguments. It omits its own opener and commands that require a target, path, query, replacement, or explicit confirmation; use the `:` command bar for those.

Each action is unique by visible label and normalized command. The application rejects duplicate entries when it starts.

## Files and buffers

| Action | Command | Purpose |
| :--- | :--- | :--- |
| Open File | `:open file` | Choose and open a local file. |
| Open Folder | `:open folder` | Choose a local folder, activate it as the workspace, and show its file tree. |
| Toggle File Tree | `:tree toggle` | Open or close the workspace file tree. |
| File Finder | `:files` | Open the project file finder. |
| Local File History | `:localhistory` | Compare saved versions or restore an undoable buffer draft. |
| Outline | `:outline-sidebar` | Open the active file’s symbols in a popup. |
| Recent Files | `:recent` | Search and open recently used files. |
| Buffer Picker | `:buffers` | Show every open buffer, filter the list, and switch to a selected buffer. |
| Switch to Next Open Buffer | `:bn` | Switch to the next open buffer. |
| Switch to Previous Open Buffer | `:bp` | Switch to the previous open buffer. |
| Go Back | `:back` | Return to the previous location in an open document. |
| Go Forward | `:forward` | Return to the next location in navigation history. |
| Close Current Buffer | `:bdelete` | Close the current buffer, prompting when needed. |
| Discard Current Buffer | `:discard current buffer` | Close the current buffer without saving its changes. |
| Save Current Buffer | `:write` | Write the current buffer. |
| Save All Buffers | `:wall` | Write all modified file-backed buffers. |
| Save and Close Active Window | `:wq` | Write the current buffer, then close its editor split. |
| Save All and Quit | `:wqa` | Write all modified buffers and quit. |
| Close Active Window | `:q` | Close the active editor split, prompting when its buffer has unsaved changes. |
| Close Active Window Without Saving | `:q!` | Close the active editor split without saving its changes. |
| Quit All | `:qa` | Quit all buffers, prompting when needed. |
| Quit All Without Saving | `:qa!` | Quit Shed without saving modified buffers. |

## Splits and interface scale

| Action | Command | Purpose |
| :--- | :--- | :--- |
| Split Below | `:s` | Create a horizontal split below the active editor. |
| Split Right | `:vs` | Create a vertical split beside the active editor. |
| Focus Next Split | `:window next` | Focus the next editor split. |
| Focus Previous Split | `:window previous` | Focus the previous editor split. |
| Focus Split Left | `:window left` | Focus the split to the left. |
| Focus Split Right | `:window right` | Focus the split to the right. |
| Focus Split Above | `:window up` | Focus the split above. |
| Focus Split Below | `:window down` | Focus the split below. |
| Equalize Splits | `:window equalize` | Give each editor split an equal share of space. |
| Grow Current Split | `:window grow` | Increase the active split by 5%, or specify a percentage after grow. |
| Shrink Current Split | `:window shrink` | Decrease the active split by 5%, or specify a percentage after shrink. |
| Zoom In | `:zoom in default` | Increase the interface scale by the default 10% increment. |
| Zoom Out | `:zoom out default` | Decrease the interface scale by the default 10% increment. |

## Quickfix and diagnostics

| Action | Command | Purpose |
| :--- | :--- | :--- |
| Open Quickfix | `:quickfix open` | Open the current quickfix list. |
| Next Quickfix Result | `:quickfix next` | Move to the next quickfix result. |
| Previous Quickfix Result | `:quickfix previous` | Move to the previous quickfix result. |
| First Quickfix Result | `:quickfix first` | Move to the first quickfix result. |
| Last Quickfix Result | `:quickfix last` | Move to the last quickfix result. |
| Open Current Quickfix Result | `:quickfix current` | Open the selected quickfix result. |
| Problems | `:problems` | Open the Problems popup with diagnostics and quickfix entries. |
| Show Diagnostics | `:diagnostic show` | Show diagnostics for the active buffer. |
| Next Diagnostic | `:diagnostic next` | Move to the next diagnostic. |
| Previous Diagnostic | `:diagnostic previous` | Move to the previous diagnostic. |

## Configuration and appearance

| Action | Command | Purpose |
| :--- | :--- | :--- |
| Settings | `:settings` | Open the Settings inspector, including font and Markdown-preview settings. |
| Open Settings TOML | `:settings file` | Open the persisted settings.toml buffer. |
| Configuration Status | `:config status` | Show configuration loading and recovery details. |
| Crash Recovery | `:recover` | Review deferred recovery snapshots. |
| Apply Suggested Config Repairs | `:config heal` | Persist the reviewed deterministic configuration repairs. |
| Reload Configuration | `:config reload` | Reload configuration from disk. |
| Keymap Inspector | `:keymap inspector` | Inspect and edit validated keymap overlays. |
| Themes | `:theme list` | Browse and apply built-in themes with palette previews. |
| Compact UI Density | `:density compact` | Reduce workbench spacing without changing fonts. |
| Default UI Density | `:density default` | Restore the standard workbench spacing. |
| Comfortable UI Density | `:density comfortable` | Increase workbench spacing without changing fonts. |
| Toggle Zen Mode | `:zen toggle` | Toggle the distraction-free Zen layout. |
| Toggle Goyo Mode | `:goyo toggle` | Toggle the Goyo layout. |
| Toggle Focus Mode | `:focus toggle` | Hide workbench chrome and center the current editors. |
| Exit Focus Mode | `:focus off` | Restore the layout from before focus mode. |
| Toggle Centered Writing | `:center toggle` | Center source viewports without hiding workbench panels. |
| Toggle Limelight | `:limelight toggle` | Toggle paragraph focus dimming. |
| Toggle Minimap | `:minimap toggle` | Toggle the minimap panel. |
| Undo History | `:undo history` | Show the undo history summary. |
| Clear Search Highlights | `:search highlights clear` | Clear active search highlights. |
| Command Log | `:command log` | Open the command log buffer. |
| Performance Diagnostics | `:perf` | Show local editing, startup, and language-server timings. |
| Show Help | `:help open` | Open the searchable Help window. |
| About Shed | `:about` | Show Shed version and local runtime details. |

## Editing and local information

| Action | Command | Purpose |
| :--- | :--- | :--- |
| Format Current Buffer | `:format current` | Format the active buffer with its selected formatter. |
| Formatter Policy | `:format policy` | Configure the current language's formatter and format-on-save policy. |
| Markdown Preview | `:markdown preview` | Open the live native Markdown preview beside the source buffer. |
| Table of Contents | `:markdown toc` | Open the current Markdown document's table of contents. |
| Promote Markdown Heading | `:markdown heading promote` | Promote the current verified ATX heading by one level. |
| Demote Markdown Heading | `:markdown heading demote` | Demote the current verified ATX heading by one level. |
| Promote Markdown Subtree | `:markdown heading promote-subtree` | Promote the current standalone ATX heading and its verified subheadings. |
| Demote Markdown Subtree | `:markdown heading demote-subtree` | Demote the current standalone ATX heading and its verified subheadings. |
| Toggle Markdown Checkbox | `:markdown checkbox toggle` | Toggle the checkbox at the caret. |
| Insert Markdown Table | `:markdown table insert` | Insert the default Markdown table template. |
| Follow Markdown Link | `:markdown link follow` | Follow the verified Markdown link or wiki-link under the caret. |
| Markdown Outgoing Links | `:markdown outgoing` | Inspect verified outgoing links, including current unsaved edits. |
| Markdown Backlinks | `:markdown backlinks` | Inspect known project references, with explicit index completeness. |
| Insert Link | `:markdown link insert` | Insert a Markdown link template or use selected text as its label. |
| Insert Image | `:markdown image insert` | Insert a Markdown image template or use selected text as alt text. |
| Edit Snippets | `:snippet edit` | Open the user snippets buffer for editing. |
| Toggle Bracket Colors | `:bracket colors toggle` | Toggle matching bracket colorization. |
| Integrated Terminal | `:terminal dock` | Open the terminal below the editor. |
| Terminal Pop-out | `:terminal popout` | Open the terminal in its own window. |
| New Terminal | `:terminal new` | Open a new terminal tab. |
| Word Count | `:document wordcount` | Show line, word, and character counts. |
| Registers | `:register list` | Show register contents. |
| Yank Ring | `:yank ring` | Open the copied and deleted text history. |
| Marks | `:mark list` | Show marks for the active buffer. |

## Language services

| Action | Command | Purpose |
| :--- | :--- | :--- |
| Language Services | `:lsp manage` | Open the Language Services popup. |
| Show Completions | `:lsp completion` | Request completion candidates at the caret. |
| AI: Complete | `:agent complete` | Request an inline suggestion through the configured OpenCode model. Tab accepts; Escape dismisses. |
| Inline Suggestions: Enable | `:agent complete on` | Opt in to sending bounded source context to your configured OpenCode model. |
| Inline Suggestions: Disable | `:agent complete off` | Stop inline suggestions and cancel pending requests. |
| AI: Edit Selection | `:agent edit` | Describe a change to selected code, then review the proposal before applying. |
| AI: Ask/Search | `:agent ask` | Ask about the project and navigate to referenced code. |
| AI: Run Task | `:agent run` | Request changes across files and review the proposed changes. |
| Agents: Enable Reviewed Editor Control | `:agent api start control` | Explicitly authorize local file opening, bounded source reads and proposed edits. Changes require review. |
| Go to Definition | `:lsp definition` | Go to the definition at the caret. |
| Go to Type Definition | `:lsp type definition` | Go to the type definition at the caret. |
| Go to Implementation | `:lsp implementation` | Go to the implementation at the caret. |
| Highlight Symbol Occurrences | `:lsp highlights` | Highlight server-reported occurrences for the symbol at the caret. |
| Show Hover Information | `:lsp hover` | Show language-service hover information at the caret. |
| Code Lenses | `:lsp codelens` | Browse server-provided actions in the current file. |
| Document Links | `:lsp links` | Review and open server-provided links in the current file. |
| Document Colors | `:lsp colors` | Browse color swatches and jump to their source in the current file. |
| Folding Ranges | `:lsp folding` | Browse the current file's folding ranges and jump to a range start. |
| Inlay Hints | `:lsp inlay` | Browse language-server hints and jump to their source in the current file. |
| Semantic Tokens | `:lsp semantic` | Browse token types and jump to a token in the current file. |
| Language Server Status | `:lsp status` | Inspect server state and capability availability by workspace. |
| Language Server Mappings | `:lsp servers` | Find the launch command mapped to a file extension. |
| Language Server Errors | `:lsp log` | Review language-server errors by workspace. |
| Managed Language Status | `:lsp manage status` | Review local detection and managed installation availability. |
| Find References | `:lsp references` | Find references for the symbol at the caret. |
| Code Actions | `:lsp codeaction` | Show diagnostic-anchored code actions at the caret. |
| Rename Symbol | `:lsp rename` | Enter a new name for the symbol at the caret and review the proposed edits. |
| Incoming Call Hierarchy | `:lsp calls incoming` | Open the incoming-call hierarchy for the symbol at the caret. |
| Outgoing Call Hierarchy | `:lsp calls outgoing` | Open the outgoing-call hierarchy for the symbol at the caret. |
| Type Supertypes | `:lsp typehierarchy supertypes` | Open the supertype hierarchy for the symbol at the caret. |
| Type Subtypes | `:lsp typehierarchy subtypes` | Open the subtype hierarchy for the symbol at the caret. |
| Document Symbols | `:document symbols` | Browse and jump to declarations in the current file. |
| Workspace Symbols | `:workspace symbols` | Search for declarations across the workspace. |

## Workspace and tools

| Action | Command | Purpose |
| :--- | :--- | :--- |
| Workspace Folders | `:workspace folders` | Open the workspace-folder manager. |
| Workspace Index Status | `:workspace index status` | Show the workspace search index status. |
| Project Replace | `:project replace` | Open the reviewed project-wide replacement panel. |
| Find in Files | `:findinfiles` | Search text across workspace files and open matching locations. |
| Find in Current File | `:find` | Open the Find palette for the active document. |
| Replace in Current File | `:replace` | Open the Replace palette for the active document. |
| Go to Line | `:gotoline` | Jump to a line number in the active document. |
| Open Results | `:tools results` | Open the Results popup to filter and navigate quickfix locations. |
| Agent Chat | `:agent chat` | Open the docked coding-agent chat. |
| Tasks | `:task open` | Open the workspace Tasks popup. |
| Tests | `:test open` | Open the Test Explorer popup. |
| Import Coverage Report | `:coverage open` | Open Tests, then use Import Coverage to choose a local coverage report. |
| Debug | `:debug open` | Open the Debug popup. |
| Toolchain Status | `:toolchain status` | Show selected local toolchains and advisory candidates. |
| Git Changes | `:git workbench` | Open Git changes in the Source Control popup. |
| Git Diff | `:git diff` | Compare working changes, staged changes, or a commit in a popup. |
| Git Diff Hunks | `:git hunks` | Browse changed files and jump to a selected hunk. |
| Git Status | `:git status` | Show the active repository's Git status. |
| Git Branches | `:git branches` | Show the active repository's branches. |
| Git Conflict Resolution | `:git conflict` | Open the graphical conflict-resolution view. |
| Source Control | `:scm gui` | Open the Git workspace. |
| Git History and Remotes | `:git history` | Open graphical local history and explicit remote controls. |
| Git Worktrees and Stashes | `:git worktrees` | Open graphical worktree and stash controls. |
| Git Graph | `:git log` | Open graphical local Git history when enabled. |
| GitHub Pull Requests | `:github prs` | Open pull requests and approve GitHub review on first use. |
| Remote Workspaces | `:remote list` | Inspect explicit remote connections, active execution sessions, and loopback SSH forwards. |
| Dev Container | `:container status` | Inspect the active workspace's Dev Container configuration and session routing state. |
| Docker Containers | `:docker` | Open the themed local Docker workbench. |
| Compose Status | `:compose status` | Show workspace Compose configuration status. |
| Database Status | `:database status` | Show workspace database configuration status. |
| Update Status | `:update status` | Show the configured update channel's status. |
