# GUI command-dependency audit

Source audit of the current working tree, 2026-11-28. No native windows, external services or GUI tests were run. Findings below establish the implemented paths, not a complete runtime qualification of every feature.

The relevant problem is a GUI that displays a result or failure but leaves its next action in command mode. A palette action that opens a form is fine; a palette action that opens a report telling the user to type another command is still incomplete. Command syntax may remain in reference help and optional shortcut hints.

## Confirmed workflow gaps

| Priority | Surface | Current behavior and source | Proposed GUI flow |
| --- | --- | --- | --- |
| 1 | Symbol rename preview | `LspController.lspRename` opens a comparison and directs the user to `:lsp renameapply`; `buildLspRenamePreview` also advertises `renamecancel`. `ReadOnlyComparisonPanel` only provides export/back controls. | A new-name field followed by an actionable diff with Apply and Cancel. Closing the preview should have an explicit pending-operation policy. Reuse the existing rename validation/application path. |
| 1 | Code lenses | `LspController.lspCodeLenses` displays a numbered Language report and requires `:lsp codelens <index>` to execute one. | A selectable list with source location, title, Refresh and Run Selected. Disable execution for unresolved/non-executable lenses. Bind selection to the actual returned item and document version rather than a subsequently refetched index. |
| 1 | Document links | `LspController.lspDocumentLinks` displays a numbered Language report and requires `:lsp links <index>`. | A clickable result list with Open and Go to Source, using the existing resolution and safe-link behavior. Reject stale document context. |
| 1 | Toolchain status | `ToolchainController.showStatus` opens an information dialog ending with `Select with: :toolchain select <runtime> <absolute-executable>`. The palette's Toolchain Status action opens this path. | Runtime rows with current executable, detected candidates, Browse, Use Selected, Clear Override and Detect Again. Detect asynchronously; selecting a runtime must remain explicit. |
| 2 | Remote workspaces | `RemoteWorkspaceController.showStatus` opens a read-only Remote Workspaces dialog; its continuation points are `:remote open/use/reconnect/pull/push/sync/forward/close`. The palette opens this report. | A connection manager with URI input, Connect/Reconnect/Disconnect, active-terminal/task routing, explicit Pull/Push, an opt-in sync control and a forwards table. Show progress/cancel/errors without discarding the selected connection. |
| 2 | Dev Containers | `DevContainerController.showConfiguration` opens an information dialog that says `Run :container connect`; build/up/lifecycle/stop/down are command operations. | Configuration summary plus Build, Start, Connect, Disconnect, Stop and Logs. A missing-configuration state should offer Open/Create Configuration. Keep lifecycle execution and destructive container actions explicit. |
| 2 | Updates | `UpdateController.status` opens a read-only Update Status dialog; check failures and available-version messages direct users to `:update status` and `:update open`. Checking/enabling also relies on command entry points. | A Check for Updates view with existing consent review, Check Now, Cancel, verified release details, Open Download and Disable Checks. Keep signed metadata verification and platform selection intact. |
| 3 | Advanced debug breakpoints | `DebugSessionController` renders data/instruction breakpoint reports with command instructions. `DebugToolPanel` has source/function/exception breakpoint controls, but no corresponding data/instruction controls. | Extend the existing Debug pane: watch a selected variable's read/write access; add/select an instruction address; edit enable/condition/hit settings and remove entries. Gate each control on adapter capabilities and stopped-session context. Do not require users to copy opaque IDs from reports. |
| 3 | Named editor sessions | `SessionConfigController.listSessions` opens a scratch-buffer list of names and paths. Save/load are implemented through the session command handler; the unsaved-buffer continuation mentions `:session load!`. No session-management dialog was found. | A session picker with Save Current, Load, Rename/Delete where supported, and a real unsaved-buffer decision. Show ordinary display names, keeping filesystem paths in details. Do not confuse these with the existing agent-session UI. |

## Partial flows and recovery gaps

| Surface | What already works | Remaining change |
| --- | --- | --- |
| GitHub integration | `GitHubPullRequestDialog` already provides a graphical PR browser/review flow. Consent-related settings also exist. | `GitHubCapabilityController.showPullRequests` refuses entry with `run :github consent first`; CLI/authentication failures and local-repository fallbacks also prescribe commands. Add an in-place enable/consent/check/retry state and buttons to existing local Git views. External GitHub authentication still needs a supported sign-in flow; this audit does not establish a GUI login implementation. |
| Terminal profiles | Settings already contains a detected default-shell selector. Ordinary terminal opening already honors it. | `TerminalController.showProfiles` opens an inert report ending in `:terminal profile ...` instructions. Add Open Selected, Set Default and Open Here controls to a profile picker; keep the existing Settings selector. This is a gap in acting on the report, not a missing default-profile preference. |
| Configuration recovery | Settings already edits values and provides Open TOML / Reload TOML. | `Texteditor.showConfigLoadStatus` and the config-recovery scratch report display remediation containing `:reload`, `:config heal` and `:config save`. Add Open at Error, Reload, Review Suggested Repairs and Save Repairs; show the repair diff before writing. Call existing recovery methods rather than changing validation. |

Lower-priority report actions: Workspace Index Status/Benchmark and Performance Diagnostics also use informational views. Consider explicit Rebuild/Run Benchmark/Open Diagnostic Log actions after the ordinary workflows above; long diagnostics should remain user-triggered and cancellable.

## Command mentions that do not justify another pane

- Code actions already have an **Apply code action** button in `LspController.prepareCodeActionPreview`. Its subsequent `:lsp codeaction apply` message is stale GUI guidance, not a missing apply mechanism.
- Tasks already has Save Task, Remove, Run, Dry Run and Cancel controls. Task-list reports and failure messages should point to those controls when shown in GUI flows.
- Tests already has discovery, run/debug selection, rerun failed, watch, CTest preset selection and coverage import/clear controls.
- Project replacement already has Enable, Preview, Apply Selected and Discard Preview. Command-oriented coordinator messages need GUI-specific wording where exposed by that panel.
- Workspace folders already has `WorkspaceFoldersDialog` and the File menu. The textual folder listing's command hint should not be interpreted as a missing workspace manager.
- Notebooks already has Choose Kernel, Run All, per-cell execution and cell creation. The kernel report's command hints need to link to the existing picker; this audit does not label the notebook editor itself command-only.
- Agent chat/session connection and proposal acceptance already have GUI controls. `AgentReviewPanel`'s empty state still mentions `:agent api start propose`; replace that continuation with navigation to the appropriate connection/setup controls. Developer-facing API setup instructions can remain separate.
- Theme Gallery already has a graphical apply workflow. Its command label is optional metadata.
- Undo/redo already exist in Edit; the informational Undo History view's keyboard hints are not a command dependency.
- Language-server setup now has its reusable GUI pane. Legacy LSP report/catalog strings still contain restart/manage syntax; use GUI-oriented messages when exposing them in that pane.

## Implementation recommendation

1. Finish the incomplete editor-language interactions: rename Apply/Cancel, selectable lenses and links, then clear the stale code-action message. These are direct continuations of an operation the user has already started.
2. Replace toolchain, remote, container and update status-only entry points with actionable views. Preserve their controller methods, cancellation, consent and validation; keep the existing command interface as another client of those same methods.
3. Add the advanced Debug/session controls and complete GitHub, terminal-profile and config-recovery states. Route misleading hints in already-complete tools to their real controls.

Use the existing dialogs, tool surfaces, pickers and action footers. Extend `ReadOnlyComparisonPanel` with optional actions where appropriate; `ShedInformationDialog` already supports a primary action, useful for small recovery states. Avoid introducing another generic command-entry textbox as the replacement GUI.

For each flow, qualify the complete sequence: open, empty/disabled state, selection/input, action, progress, cancellation, success, failure and recovery. Fake-host headless tests should verify real controls call the intended controller action without side effects from merely opening a view. Preserve revision/workspace/session checks for stale results, keep destructive/network/process actions explicit, and verify native layout separately when desktop testing is requested. A test forbidding every colon-command string would be misleading because documentation and optional command hints remain legitimate.

## Limits

This audit searched command-directed UI strings and traced their visible entry points and corresponding existing controls. It does not certify every command in Shed has GUI coverage. In particular, programmatic APIs, user-defined commands and advanced integrations need a separate full command-to-GUI coverage matrix if total feature parity is required. No production behavior was changed in this audit.
