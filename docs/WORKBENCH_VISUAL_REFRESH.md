# Workbench visual refresh

## Agreed direction

Use FlatLaf for standard workbench controls as each screen is revisited. Start
from the graphite prototype and use Sublime's restraint as a reference for
spacing and visual hierarchy. Keep the source and the next action easy to
find. Use a short transition for deliberate panel actions and honor the existing
Reduce Motion preference.

Batch related screen changes for review. Record what to keep, change, or drop
here, then carry those decisions into the next batch.

Move the existing bottom-docked tools into separate, editor-owned popups as
they are reviewed. Find in Files, Debug, Tasks, Tests, Problems, Replace in
Files, Results, and Language Services should be available through their menus
and commands without opening a bottom dock. Terminal can stay docked at the
bottom or open in a separate window.

After each Shed change, close the running instance and rebuild with JDK 21 and
Maven. Run `make run .` from the repository root and verify that the new
instance opens on workspace 4 on the ThinkPad's built-in display for this review.

## Main workbench

The first pass puts workspace actions in a compact toolbar, sizes document tabs
to their labels, gives Explorer a distinct surface, and adds a small inset
around source text. The status bar shows the cursor, editing mode, branch, and
diagnostics. File details are available on hover. Explorer fades during explicit
show and hide actions over 130 ms. Focus mode and startup apply layout changes
immediately.

The graphite palette is **Shed Dark**. The toolbar and layout also use the
selected palette, zoom, and density, including the default **Shed Light**.

## Workbench review feedback

- Remove the toolbar workspace name and Explorer heading. The tree still
  identifies the project by its root folder.
- Keep the expand and collapse chevron visible while its folder row is selected.
- Remove the toolbar Tools menu. Its actions are available from the command
  palette and the application menu.
- Use quick entrance transitions for the file picker, command palette, split
  menu, settings, and Find. Apply easing to sidebar and folder expansion and
  collapse, with Reduce Motion respected.
- Cmd+F opens a separate Find palette with live matches in the source editor.
- Plain editing uses a thin caret with Shed's existing motion. Vim and Emacs
  keep their block caret.
- Carry the caret animation across visible editor splits, with Reduce Motion
  respected.
- Keep Explorer and split controls in the toolbar. Find File, Command Palette,
  and Settings use the existing menu and keyboard routes.

The workbench direction was approved with two motion refinements. Folder
expansion and collapse reveal or tuck away child rows while nearby rows slide
vertically. The command palette, Find, and file picker use 75 ms entrances.

- New document tabs ease into place over 110 ms. Closing fades the old tab
  while the remaining tabs slide together. Reduce Motion makes the change
  immediate.
- Drag open tabs to reorder them. Neighboring tabs use the same 110 ms slide
  and move immediately with Reduce Motion enabled.
- The selected tab follows split focus. When the same file is visible in
  multiple panes, its selected tab shows the focused pane number.
- Closing the last empty, untitled tab quits Shed.
- The bottom command row appears for active command and search prompts.
  Notifications and diagnostic previews use the existing status line. Git
  blame no longer opens a row while navigating source.

## Settings and Theme Gallery

Theme Gallery is approved.

Settings has a category sidebar, a focused search field, and a modified-only
filter. Setting names and controls share a row, with descriptions underneath.
The Settings layout was approved. Keep Open TOML and Language Services in More.
Shed automatically reloads saved TOML changes and the open Settings dialog
reflects the reloaded values. Modified only shows saved values that differ
from Shed’s defaults within the selected category and search.

Size workbench dialogs to fit inside their parent window. When the parent
shrinks, open dialogs shrink as needed and regain space when it grows. On
narrow Settings windows, controls stack below their labels.

Theme Gallery puts the editor sample first and shows the palette as a compact
set of labeled swatches. **Show VSX themes** adds Open VSX color packages to
the installed-theme list. Selecting a package loads its preview and a palette
strip that follows the selected variant. The gallery checks package manifests
before listing results and hides confirmed incompatible packages.
Preview, apply, and package operations use FlatLaf controls and the active Shed palette.
Preview loading skips unused artwork while counting it against the archive
expansion limit.

## Keyboard Shortcuts

Keyboard Shortcuts is approved. Use a FlatLaf search field
above the bindings table and group shortcut recording, editing, and saving
below it. Give Mapping more room in the table and keep reset available for
user overlays. The dialog uses the active palette and respects Reduce Motion.
Expand Vim mode dispatcher to browse the built-in editor bindings by mode.
Search includes those bindings even when the dispatcher is collapsed. List
the active menu shortcuts, user overlays, and individual Emacs chords in the
same table. Keep the recording and editing controls for overrides.
Use the Explorer's row slide for the dispatcher and honor Reduce Motion.
Group Normal, Insert, and the other modes under Vim in the scope picker.
Vim applies across modes and each mode can override it.

## Shed Help

Shed Help is approved. Put the FlatLaf search field above the topic
list. Keep topic groups visible and highlight only the selected topic.
Give the article the main reading area and keep its internal links and
keyboard navigation. Show a topic count during search and keep Close in a
compact footer.
Give topic group headings more room above their first topic. Every Help topic
uses the active palette, starts with a practical workflow or worked example,
and links to related guides. Search help also filters documented command names
and descriptions in the All commands topic.

## Local History

Local History and Git Diff are approved. Show saved versions newest first with
readable timestamps and open the latest preview by default. Give the saved
text most of the space. Use FlatLaf controls for Compare, Restore, and Close,
and put deletion under More.
Compare the selected version with the current draft in the dialog's preview
pane, with saved versions still visible. Show Saved Version returns to the
saved text. Copy Diff is available under More while comparing. Compare works
in Vim Normal mode. Keep the revision check through Restore confirmation.

Default to Amp-style histogram alignment for Local History, Live Changes, and
Git diff views. Settings offers conventional Git alignment as an alternative.
Keep the existing patch application and staging logic.

Open Git diffs in a popup with searchable revisions and a changed-file picker.
Provide command-palette and File menu entries. Open comparisons from Source Control
and explicit Git diff commands in the same popup.

## Outline

Outline is approved. Present it in an owned popup near the
right side of the editor. Keep the FlatLaf filter, nesting, and right-aligned
line numbers. Double-click or press Enter to reveal a symbol while the
popup stays open. Group repeated declarations of the same name, kind, and
scope under an expandable row. Alt+Up and Alt+Down cycle through matching
declaration lines, opening a group when needed. Keep the existing symbol cache
and revision check. Expanding and collapsing a group uses Explorer's row slide
and respects Reduce Motion.

## Find and Replace in Files

Find and Replace in Files is approved. Both modes share
one editor-owned popup, query field, matching options, and file filters.
Find in Files opens with replacement controls collapsed. Replace in Files
opens the same popup with those controls expanded. Use a FlatLaf query field with Search and Cancel
alongside it. Keep Include and Exclude under Filters and show the number of
active filters when they are set. At narrow widths, move the buttons below
the query and stack expanded filters.
Give each result a file name, line and column, and matching text preview.
Keep keyboard navigation and streamed results. Close the popup when opening
a match and retain the query and results for the next visit.

Show files and their matches side by side when replacement is expanded,
with the replacement preview below. Refresh the preview after a brief pause
in typing and keep per-file and per-match selection. Require confirmation
before writing. If project replacement is disabled, confirmation authorizes
only the reviewed batch.

## Problems

Problems and the diagnostic underlines are approved. Use an editor-owned
popup with a FlatLaf filter field and severity selector. Give messages the widest column and
show full paths on hover. The list updates as diagnostics arrive, preserving
the selected problem when it is still present. Open Source, Enter, and
double-click close the popup and jump to the diagnostic. Opening a compiler
or task diagnostic underlines the reported token, or the nonblank part of
the line when only a line number is available. The underline clears when
the source is edited or the editor switches away from it. Use a smooth,
severity-colored underline that scales with the editor text.

## Results

Results is approved. Open quickfix results in an owned popup via
View → Tool Windows → Results or Open Results in the command palette.
Filter by path, location, or message and show full file paths on hover.
Keep the original navigation order as results arrive. Open Source, Enter,
and double-click close the popup and jump to the selected location.

The palette used to list both Open Quickfix (`quickfix open`) and Open
Results (`tools results`); both opened this popup, the first refusing when
the list was empty. They are merged into one Open Results entry beside the
quickfix navigation actions (user approval, 8 December 2026). `:copen` and
`:quickfix open` still work.

## Debug, Tasks, Tests, and Language Services

Review these four tools together. Open each in an editor-owned popup from
View → Tool Windows or the command palette. Keep the editor visible and let
the popup fit when the editor window shrinks. Keep common Debug and Tests
actions visible and put specialized operations under More. Keep Tasks'
explicit Run, job output, and Results access. Use the same Language Services
popup from Settings and commands, including when choosing a service for
installation. Review and approve installs from within the popup.

The first review favored fewer controls on the default screens. Debug shows
session controls as they become usable. The Go and Python presets are debug
launch configurations. Tests discovers runners separately and shows selection
and rerun actions when they apply. Tasks starts with New Task and Run, and
keeps Dry Run and Refresh under More. Language Services identifies languages
with PNGs and keeps executable settings and maintenance actions under
Configure. The install confirmation shows the source and verification details.

These refinements are approved. Browse Mason in Language Services searches
the published registry's language-server entries. Matching entries can open
the corresponding Shed catalog page and use its existing install review.

## Terminal

Review Terminal through View → Tool Windows or the command palette. The dock
and pop-out share a group of live terminal tabs. Use + to open a session and
the tab close control to end it. The strip reuses the editor tab transitions,
drag reordering, and Reduce Motion setting. Dock and Pop Out move the group.
Default Shell switches the selected session in place and saves the selection
for future sessions. Explicit split commands still open editor-pane terminals.

## Source Control

Source Control is an editor-owned Git popup with Working Copy, History, Compare,
Pull Requests, and repository maintenance views. Selecting a changed file,
commit, or pull request loads its preview in place. Working Copy reveals the
commit composer when changes are staged. Contextual actions appear when they
can be used. See [Source Control](SOURCE_CONTROL.md) for the full workflows.

## Workspace and environment tools

Workspace Folders uses a FlatLaf popup with an active-folder marker and
keyboard activation. Docker Workbench keeps common actions visible and places
advanced resource actions in More. Read-only reports such as Remote
Workspaces, Dev Container, Database Status, and Update Status share a compact
popup with Copy Details.

## Recovery

Crash Recovery automatically compares the selected draft with disk. Amp-style
is the default, with Git-style and aligned, color-coded Side by Side views. Restore
Selected follows the checked rows. Defer keeps the journal, which you can
reopen with Crash Recovery in the command palette. Discard All requires
confirmation under More. External-file comparisons use a read-only
popup with the same side-by-side layout.

## About and diagnostics

About Shed uses a themed panel for the logo and version, with build and runtime
details and a single action row below. Performance Diagnostics puts timings,
slow edits, and the local diagnostic log in one popup. Timing units are visible
above the table. Selecting a log entry shows its cause and remediation. Run
workspace benchmark appears in Timings when a workspace is available.

## Editor navigation popups

Find, Replace, and Go to Line open as compact editor-owned palettes. Markdown
Table of Contents shows the current document and indents headings by level.
Call and type hierarchies group the filter above the symbol tree and keep
details and source navigation visible as branches load. Expanding and collapsing
branches uses the file tree's row slide and respects Reduce Motion.

The command palette includes Find in Current File, Replace in Current File,
and Go to Line. Markdown files show a preview button beside the split control.
The source context menu shows call or type hierarchy actions for the symbol
under the pointer. Actions are disabled when its language server is unavailable
or lacks the required capability.

## Formatter Policy

Open Formatter Policy from the command palette. Language defaults to the active
file's type. Pick another language or extension to load its settings without
opening a file. Choose Language server, External formatter, or Off. Executable
and arguments appear for External formatter. Edits stay in the popup when you
switch languages. Save Policy validates and saves the selected language's policy.

## File confirmations

Discard and overwrite prompts name the affected file and default to Cancel.
When disk changes conflict with unsaved edits, the prompt opens an aligned,
color-coded comparison. It offers Save a Copy, Reload from Disk, and Keep My
Edits as applicable.

`:w` and `:wq` with a path ask before replacing a different existing file,
like Save As; `:w!` keeps Vim's explicit override. Source Control Revert,
`:git hunk revert`, Local History Restore and Delete, and Crash Recovery
Discard All use the same confirmation, parented to the dialog that asked.
A hunk revert refuses while the buffer has unsaved edits, because it
reloads the file from disk.

Verified locally on macOS: the `:w` prompt names the file, Return keeps
the default Cancel and leaves the file unchanged. `:git hunk revert`
refused with unsaved edits, Escape cancelled its confirmation, and Revert
Hunk restored the line and reloaded the buffer. The Source Control, Local
History, and Crash Recovery prompts were exercised through the build and
reviewed tests only.

Language Services Install / Update and Remove Managed use the same prompt
(user approval, 8 December 2026). The install review keeps the source,
checksum or npm packages, license, and verification notice; it scrolls
when long, and the action reads Install instead of Yes. A host without the
workbench prompt refuses rather than falling back to a system dialog. Not
yet checked on the desktop.

## Markdown links and editor history

Backlinks and Outgoing Links show the file, target heading, source line, and
resolution status in separate columns. Partial index coverage is visible above
the results. Filter the table and press Enter to open the selected link or source.

Marks lists positions and source lines and can jump to the selected mark.
Registers shows a preview of the selected register. Undo History shows recent
retained edits and identifies the next undo and redo steps.

## Rename Symbol and Code Actions

Rename Symbol opens with the word at the caret selected. Review Changes lists
each replacement with its file and location. Code Actions opens the review
directly for one action and offers a searchable picker when there are several.
Both reviews show the proposed text and file operations. Apply explicitly from
the review, or use the existing commands. Closing a review discards its proposal.
Workspace edits initiated by the language server open as read-only reviews.

## Symbol navigation and hover information

Document Symbols shows declarations in source order with separate kind and line
columns. Workspace Symbols searches as you type in the same popup, with file
paths and local fallback status in the results. Both tables support arrow keys
and Enter from the search field. Hover Information loads asynchronously and
shows the symbol, source location, and copyable language-server text.

## Language-service detail popups

Open these popups from the command palette on a file with a language server
that provides the corresponding feature. Code Lenses lists available actions
by source line. Document Links previews the selected target before opening it.
Document Colors shows RGBA swatches and jumps to the selected source location.
Folding Ranges shows both ends of each range and jumps to its start. Inlay
Hints shows server-provided labels and jumps to the corresponding position.
Semantic Tokens displays the names from the server's token legend and jumps to
the selected token.
The tables share the workbench filter and keyboard navigation.

Language Services groups Catalog, Server Status, Mappings, Errors, and Managed
Status in one popup. The command-palette entries open their corresponding
tabs. Catalog keeps detection, configuration, install reviews, and Mason in
the same window. Managed Status shows cached detection and install availability
and opens the selected server in Catalog through Manage Server.

### macOS review

The Language Services modal opens centered over the editor. Catalog opens
with the service list focused, and the direct palette entries focus their
tab's filter. Escape returns focus to the editor. The entrance fades with
motion enabled and opens at full opacity with Reduce Motion. Filtering
Managed Status for Pyright and choosing Manage Server selects Python in the
same modal.

Apple clangd returned live contextual hover results and folding ranges on
macOS. Go to Start jumped to the selected folding range. Document Colors
requires a server that advertises that capability.

## References and implementations

Find References and Go to Implementation share an editor-owned location
picker. It lists the file, line, column, and source line for each result,
filters as you type, and previews a few surrounding lines in the editor font.
Enter, double-click, or Open Location closes the picker and opens the
location through normal editor navigation, so Go Back returns to the origin.
A single implementation still jumps directly. The picker keeps the quickfix
list in step, so `:quickfix next` and Results walk the same locations.

Requests run on the job service and are discarded when the source, caret,
pane, or language server changes before the response arrives. Editing the
source cancels a pending request. Empty results and unsupported servers
report in the status line without opening the picker.

### macOS check

Verified locally with Apple clangd 17 on a small C++ project, in Shed Light
and Shed Dark, with Reduce Motion on and off. The palette and `:lsp`
routes open the picker with the filter focused. Escape closes it and
returns focus to the editor. Filtering then pressing Enter opened the
filtered reference, and Go Back returned to the origin. Two overrides
listed as implementations, and a single override jumped directly. A plain
text file reported "LSP unavailable". This screen has not had a personal
review yet.

## Command routes into adopted popups

Older `:` commands that still wrote reports to scratch buffers now open the
popup that already owns the same information:

- `:workspace` (and `:workspace ui`) opens Workspace Folders;
  `:workspace roots` shows the folder list as a read-only report.
- `:problems text` shows the plain-text report inside the Problems popup,
  with Back to Problems and Export.
- `:outline` opens the Outline popup for code files; Markdown files keep
  their table of contents.
- `:keymap list <query>` opens Keyboard Shortcuts with the query in the
  filter.
- `:github status`, `:docker list`, and `:remote providers` use the shared
  read-only report popup with Copy Details.

The read-only report popup no longer repeats its heading when a report's
first line restates the title; Copy Details still copies the full report.

A second pass, approved by the user on 8 December 2026, moved the rest:

- `:projectreplace text` previews and apply results open in the Project
  Replace popup as a report with Back to Project Replace;
  `:projectreplace settings` uses the read-only report popup.
- `:config reference` opens Settings Reference.
- Configuration Status replaces the `[config recovery]` buffer. It opens
  at startup and after an explicit `:config reload` when the file was
  rejected or repaired. Automatic reloads (file watcher, saving the settings
  file) only say so in the status line and point to `:config status`, so a
  popup never takes focus mid-typing.
- Docker operation output (`inspect`, `logs`, lifecycle), database queries
  (PostgreSQL, SQLite, MySQL), and compose operations open verbatim in the
  Tasks popup, in the code font. Export Displayed Text still gives an
  editable copy.

### macOS check

Verified locally in Shed Light: each route above opened its popup with
focus in the popup, Escape returned to the editor, and the Outline filter
was focused once clangd answered. `:github status` and `:docker list` also
opened their report popups. GitHub Status reported no repository context
because the active file was outside a Git repository; the check follows the
active file's folder. Docker Containers showed the daemon-not-running error,
since Docker was not running. This has not had a personal review yet.

## Agent chat and control

**Update, 10 December 2026:** the built-in chat was removed by user decision;
coding CLIs drive Shed from outside. The chat sections below are a record.
The sidebar page is now Agent, with Changes as its home and Review and
Advanced opening over it with Back to Changes. The approval prompt, control
pill and Take Back Control are unchanged.

The Chat page has a quiet header with Changes, New chat, and a settings
button that reveals the CLI command field. The composer is a rounded field
that shows focus, context chips are raised rows, and status text uses the
muted and error tones. Transcript user turns and code blocks use the raised
surface. Pages opened from Chat (Changes, Review, Advanced) show an icon
Back to Chat button and a single title.

Agent prompts share one workbench popup (`AgentPrompt`); `JOptionPane` is no
longer used. Cancel is the default and has focus, and Escape cancels.
- Delegate control: a compact, modeless prompt naming the folder and lease.
  It remembers the last permission choices for each project for the
  session (user decision, 9 December 2026: lighter prompt). The task field
  appears only for external CLIs.
- Terminal command review: the plan in the code font, Run once and Reject,
  with Run once marked as consequential. It expires after 60 seconds.
- Delegate Task (`:agent task`): one form with the CLI (Codex, Claude Code,
  OpenCode, or Other), display name, command, and task. Errors show inline.
- Save As from the agent workbench and the handback summary use the same
  styles; the summary is a read-only information popup.

The control strip is a raised pill naming the agent, the Ctrl+Shift+Esc
hint, and Take Back Control.

Fixes in the same pass: chat reports why a turn can't start when the agent
API is running with other permissions (it previously did nothing); menu
items say why nothing ran while an agent has control; Add to Chat explains
refusals; the agent palette allowlist accepts New Terminal; `:agent` and
`shed ctl` usage list every command.

Verified locally: build and the reviewed agent test classes. On the macOS
desktop (9 December 2026), real Codex and OpenCode chat turns in a throwaway
project showed the compact approval (the second showed "your last choices
for this project"), the control pill, the amber reading highlight, the green
writing replay, the Explorer M badge and the reply. `make demo` passed its
animation stages. Not yet reviewed personally.

Visual issues from that check, now fixed. Rechecked on the macOS desktop
(9 December 2026) with a real Codex turn in a narrow chat sidebar, Shed run
with `-Dsun.java2d.metal=false` because of the separate Metal stall:
- The CLI picker takes only the width beside Send, so a narrow sidebar
  shrinks it instead of drawing it under the button (checked at 180-400 px).
- Between requests the agent pointer stays parked but faint and unlabelled,
  so its name no longer covers the edited line.
- The chat transcript always wraps to the sidebar. A long path breaks at the
  last character that fits instead of adding a horizontal scrollbar or, as
  the first fix still did, clipping the part between break points.

The composer placeholder now wraps in a narrow sidebar (it was clipped).

### Chat brought in line with IDE agent chats (9 December 2026)

Compared with the agent chats in VS Code and Zed, Shed's Chat had two header
rows, a blank empty page, a boxed CLI picker, a faint Send button, a status
line that was always present, and no sign of the agent's tool calls or of
the files it changed. Changes:
- One header row: Changes, New chat and CLI settings sit in the sidebar's
  tab row beside Close, and only while the Chat page itself is shown.
- Empty state: a short title and line on what Chat does, and three starting
  points naming the active file ("Find bugs in calc.py"). They fill the
  message box; nothing is sent until you press Send.
- Composer: an Add selection (+) button, a flat CLI picker inside the frame,
  a placeholder that names the CLI, and a round accent Send button once
  there is text (dark arrow on light accents). The Enter/Shift+Enter hint
  moved to Send's tooltip; the status line appears only when there is
  something to say.
- Steps: while a turn runs the reply shows "Working…", then one quiet ticked
  line per tool call ("Read calc.py", "Edited calc.py", "Ran git status").
  Steps come from Codex, Claude Code and OpenCode stream events and are kept
  with the reply.
- Changed files: a bar above the composer ("1 file changed · calc.py") with
  Review, which opens the conversation's change summary. New chat clears it.

Verified locally: build; the four chat test classes (25 tests) and seven
related workbench classes (52 tests). On the macOS desktop (9 December
2026), checked in Shed Light and in a Shed Dark preview (not saved):
- the single header row and the empty state;
- the suggestions naming the open file, and that clicking one fills the
  composer;
- the wrapped placeholder, flat picker and accent Send button;
- the dark-theme fixes found in that check: suggestion colour after a theme
  change, contrast of the Send arrow, and a provider mark that was black on
  the dark composer.
Not yet checked on the desktop: the step lines and the changed-files bar in
a real CLI turn. The test checks them with a recorded Codex stream. Not yet
reviewed personally.
