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

Review feedback is pending.
