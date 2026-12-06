# Workbench visual refresh

## Agreed direction

Use FlatLaf for standard workbench controls as each screen is revisited. Start
from the graphite prototype and use Sublime's restraint as a reference for
spacing and visual hierarchy. Keep the source and the next action easy to
find. Use a short transition for deliberate panel actions and honor the existing
Reduce Motion preference.

Review one working screen at a time. Record what to keep, change, or drop here
after each review, then carry those decisions into the next screen.

After each Shed change, close the running instance and rebuild with JDK 21 and
Maven. Run `make run .` from the repository root and verify that the new
instance opens on workspace 2 on the ThinkPad's built-in display.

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

Shed Help is the next review. Put the FlatLaf search field above the topic
list. Keep topic groups visible and highlight only the selected topic.
Give the article the main reading area and keep its internal links and
keyboard navigation. Show a topic count during search and keep Close in a
compact footer.
Give topic group headings more room above their first topic. Every Help topic
uses the active palette, starts with a practical workflow or worked example,
and links to related guides. Use command tables for reference material.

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
Provide command-palette and File menu entries. Open comparisons from the Git
dock and explicit Git diff commands in the same popup.

## Outline

Outline is approved. Present it in an owned popup near the
right side of the editor. Keep the FlatLaf filter, nesting, and right-aligned
line numbers. Double-click or press Enter to reveal a symbol while the
popup stays open. Group repeated declarations of the same name, kind, and
scope under an expandable row. Alt+Up and Alt+Down cycle through matching
declaration lines, opening a group when needed. Keep the existing symbol cache
and revision check. Expanding and collapsing a group uses Explorer's row slide
and respects Reduce Motion.
