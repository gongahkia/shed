# MAC-HANDOFF prompt

Continue the Shed FlatLaf workbench refresh on my Mac from the latest `main`
of `gongahkia/shed`. Check the existing worktree and fetch `origin/main` first.
Preserve any local edits. Use the repository’s existing Java 21, Maven, and
Swing/FlatLaf tooling.

This batch has already had a Linux desktop review. It includes file
confirmations and disk conflict review, Markdown links and editor history
tables, rename and code action reviews, searchable symbols and contextual
hover, and language-service result pickers. The latest pass combines Catalog,
Server Status, Mappings, Errors, and Managed Status in one Language Services
modal. Existing palette entries open their respective tabs. Managed Status
can jump to the matching Catalog entry.

Start by building and opening Shed on macOS from the repository root.

```sh
export JAVA_HOME="$(scripts/resolve-toolchain.sh home)"
make build
make run .
```

Use **View → Command Palette…** or **Cmd+Shift+P**. Open **Language Services**
and check keyboard focus, Escape, native window placement, tab changes, and
the existing popup motion with Reduce Motion both on and off. Filter
**Managed Status** for **Pyright**, select **Manage Server**, and confirm that
Catalog shows Python in the same modal. Check the direct palette entries
**Language Server Status**, **Language Server Mappings**, **Language Server
Errors**, and **Managed Language Status**. Use a source file with an available
server to check **Show Hover Information** from the editor context menu and
one document-level picker such as **Document Colors**. The Linux review used
a temporary demo server. Use a server available on this Mac for data-driven
checks and report any checks that remain unavailable.

Read [the workbench review notes](docs/WORKBENCH_VISUAL_REFRESH.md) and
[palette command reference](docs/COMMAND_PALETTE.md) before changing screens.
Keep FlatLaf controls, the native Shed palette, and contextual actions.
Reuse the existing row-slide behavior for expandable trees and respect Reduce
Motion. Fix macOS differences you can reproduce, then propose the next related
batch using the review notes. Leave the app open for review and tell me exactly
what to select. Use atomic commits for completed changes.

Run the relevant reviewed fixtures through `scripts/run-portable-tests.py`
or the full reviewed set through
`python3 scripts/ci-portable-tests.py --release` with JDK 21 and Maven
available. Report the build, test, and desktop checks separately.
