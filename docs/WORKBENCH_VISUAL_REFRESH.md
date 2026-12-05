# Workbench visual refresh

## Agreed direction

Use FlatLaf for standard workbench controls as each screen is revisited. Start
from the graphite prototype and use Sublime's restraint as a reference for
spacing and visual hierarchy. Keep the source and the next action easy to
find. Use a short transition for deliberate panel actions and honor the existing
Reduce Motion preference.

Review one working screen at a time. Record what to keep, change, or drop here
after each review, then carry those decisions into the next screen.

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
- Remove the toolbar Tools menu. Its actions are available from the command
  palette and the application menu.
- Use quick entrance transitions for the file picker, command palette, split
  menu, settings, and Find. Apply easing to sidebar and folder expansion and
  collapse, with Reduce Motion respected.
- Cmd+F opens a separate Find palette with live matches in the source editor.
- Plain editing uses a thin caret with Shed's existing motion. Vim and Emacs
  keep their block caret.

The workbench direction was approved with two motion refinements. Folder
expansion and collapse reveal or tuck away child rows while nearby rows slide
vertically. The command palette, Find, and file picker use 75 ms entrances.

- New document tabs ease into place over 110 ms. Closing fades the old tab
  while the remaining tabs slide together. Reduce Motion makes the change
  immediate.
- The bottom command row appears for active command and search prompts.
  Notifications and diagnostic previews use the existing status line. Git
  blame no longer opens a row while navigating source.

## Settings and Theme Gallery

Settings has a category sidebar, a focused search field, and a modified-only
filter. Setting names and controls share a row, with descriptions underneath.
TOML, snippets, and language service actions are grouped under More.

Theme Gallery puts the editor sample first and shows the palette as a compact
set of labeled swatches. Installed and Discover stay in the left column.
Preview, apply, and package operations use FlatLaf controls and the active
Shed palette. These screens are ready for review.
