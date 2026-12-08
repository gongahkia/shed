# `Shed` Commands

This is the complete built-in command reference for command mode in `Shed`.

## Command Syntax

| Form | Action |
| :--- | :--- |
| `:command [args]` | Run an Ex command |
| `/pattern` | Search forward |
| `?pattern` | Search backward |
| `:N` | Go to line `N` |
| `:N,Mcommand` | Apply command to line range `N..M` (where supported) |
| `:%command` | Apply command to full buffer (where supported) |
| `:!cmd` | Run shell command asynchronously |
| `:N,M!cmd` | Filter a line range through shell command asynchronously |

In the `:` prompt, paste with `Cmd`/`Ctrl` + `V` and use Left/Right to move the block cursor. Press Tab after a partial command to complete from the registered built-in or configured user-command surface. Typing a path argument for `:e`, `:edit`, `:w`, or `:write` shows local path suggestions; click one or press Tab to insert it.

## Core File + Buffer Commands

| Command | Action |
| :--- | :--- |
| `:w`, `:write` | Write current buffer (or `:w <path>` to save as) |
| `:q`, `:quit` | Close the active editor window, or close its last buffer and open an empty buffer (prompts on unsaved changes) |
| `:q!` | Close the active editor window without the unsaved-changes prompt |
| `:wq`, `:x` | Write, then close the active editor window |
| `:e <file>`, `:edit <file>` | Open file in a buffer |
| `:bn`, `:bnext` | Next buffer |
| `:bp`, `:bprev` | Previous buffer |
| `:bd`, `:bdelete` | Delete current buffer |
| `:bd!` | Force delete current buffer |
| `:discard current buffer` | Delete current buffer without saving changes |
| `:discard current window` | Close current window without saving changes |
| `:discard all` | Quit Shed without saving modified buffers |
| `:buffers`, `:buf` | Open buffer picker |
| `:recent` | Search and open recent files in a picker |
| `:back`, `:forward` | Navigate recorded locations across open text buffers; skips closed buffers |
| `:wa`, `:wall` | Write all modified file-backed buffers |
| `:qa`, `:qall` | Quit all |
| `:qa!`, `:qall!` | Force quit all |
| `:wqa`, `:wqall`, `:xa`, `:xall` | Write all then quit all |

## Support Information

| Command | Action |
| :--- | :--- |
| `:about`, `:version`, `:buildinfo` | Show version, available build commit/target, and local Java/OS details |

Packaged jars include deterministic version and Java-target manifest entries. `Shed-Commit` is emitted only when the build supplies `-Dshed.build.commit=<commit>`; otherwise the manifest and support display omit it.

## Search, Replace, and Text Operators

| Command | Action |
| :--- | :--- |
| `/pattern` | Search forward |
| `?pattern` | Search backward |
| `:s/old/new/` | Substitute first match on current line |
| `:s/old/new/g` | Substitute all matches on current line |
| `:N,Ms/old/new/g` | Substitute in explicit line range |
| `:%s/old/new/g` | Substitute in whole buffer |
| `:g/pattern/cmd` | Run `cmd` on lines matching regex |
| `:v/pattern/cmd` | Run `cmd` on lines not matching regex |
| `:d`, `:delete` | Delete current line |
| `:N,Md` | Delete explicit line range |
| `:normal <keys>`, `:norm <keys>` | Replay normal-mode keys on current line or a range |
| `:search highlights clear`, `:noh`, `:nohlsearch` | Clear search highlights |

## Async Shell, Jobs, and Tasks

| Command | Action |
| :--- | :--- |
| `:!<cmd>` | Run shell command as async job |
| `:N,M!<cmd>` | Filter selected line range through shell command as async job |
| `:drop <cmd>` | Run async command against current file path (`%` expands to quoted file path) |
| `:toolchain status`, `:toolchain detect` | Show explicit local toolchain selections, supported runtime ids, and advisory candidates; does not select or run a candidate |
| `:toolchain select <runtime> <absolute-executable>` | Persist one reviewed local executable for the active workspace |
| `:toolchain clear <runtime>` | Remove one active-workspace toolchain selection |
| `:task open`, `:task`, `:task ui` | Open graphical Tasks/Jobs panel |
| `:task text`, `:task text list` | Show legacy task scratch buffer |
| `:task vscode` | Inspect strict runtime-only `.vscode/tasks.json` and imported `.code-workspace` task compatibility; accepted process and POSIX-shell tasks are session-only and still require explicit run |
| `:task add <name> <command>` | Save task |
| `:task remove <name>`, `:task rm <name>`, `:task delete <name>` | Remove task |
| `:task dry-run <name>` | Resolve and show task execution plan without starting it |
| `:task run <name>` | Explicitly run named task; an unambiguous explicitly-default imported VS Code `build` or `test` group can satisfy `build` or `test` when no same-named task exists; routes through an explicitly activated remote workspace or connected Dev Container when the task root is inside that session |
| `:task remote <connection-id> <name>` | Explicitly run named task through a matching connected remote workspace |
| `:task remote-dry-run <connection-id> <name>` | Resolve and show remote task plan without starting it |
| `:task container <name>` | Explicitly run named task through the active project's running Dev Container |
| `:task container-dry-run <name>` | Resolve and show the Dev Container task plan without starting it |
| `:task cmake [dry-run] <configure\|build\|test\|package\|workflow> <preset>` | Explicitly invoke a CMake/CTest/CPack/Workflow Preset as direct argv; no preset is inferred or changed |
| `:task cancel <id>` | Cancel a running task job |

Notes:
- `:task run test` and `:task run build` first honor a same-named task, then one explicit default imported VS Code group, then use built-in fallbacks for Maven, Gradle Wrapper, npm, Make, Cargo, Go modules, an unambiguous top-level .NET project/solution, and a sole conventional generated CMake tree. Gradle uses the project wrapper; no global Gradle fallback is inferred. .NET requires exactly one `.sln`, `.slnx`, `.csproj`, `.fsproj`, or `.vbproj` at the workspace root. Use `:task cmake` with an explicit name to configure, build, test, package, or run a workflow CMake Preset; ordinary fallback never chooses one. CPack package and workflow presets require CMake 3.25+ upstream.
- Task schema, variable, shell, quickfix, and presentation policy: [Workspace Tasks](TASKS.md).
- Local selection, persistence, and process-environment boundaries: [Local Toolchains](TOOLCHAINS.md).

## Test Explorer

| Command | Action |
| :--- | :--- |
| `:test`, `:test ui` | Open the docked Tests panel; this does not scan or start a process |
| `:test refresh` | Explicitly detect runners and discover tests; a selected SSH, Docker, WSL, or already-running Dev Container root runs dynamic discovery in that environment |
| `:test run` | Run every detected/configured adapter in the selected workspace root; a selected SSH, Docker, WSL, or already-running Dev Container root runs them in that environment |
| `:test run <test-id>` | Run one discovered test by its exact id |
| `:test watch`, `:test continuous` | Start an explicit session-only local recursive watcher, run tests once, then coalesce source changes into follow-up Run All jobs; requires a prior refresh and is unavailable for connected remote or Dev Container roots |
| `:test unwatch`, `:test watch off` | Stop continuous local test watching and discard a queued follow-up run |
| `:test debug <test-id>` | Start the adapter explicitly mapped by that test adapter's `.shedtests` `debug_configuration`, including an accepted runtime-only `vscode:<name>` profile; connected SSH, Docker, WSL, and an already-running Dev Container workspace may use an already-installed configured stdio adapter |
| `:test ctest list` | Explicitly run `ctest --list-presets` in the selected local, remote, or connected Dev Container root and show CTest's output |
| `:test ctest use <preset>` | Explicitly select a CMake test preset for this root's Test Explorer session; `ctest` resolves the preset |
| `:test ctest clear` | Clear the session-only CMake test-preset selection and refresh normal Test Explorer detection |
| `:test failed`, `:test rerun-failed` | Run the failed tests retained for this session |
| `:test cancel` | Cancel running test jobs for the selected root |
| `:test text` | Open a text summary of the session-local test state |
| `:coverage import <report>` | Asynchronously import a local JaCoCo XML, Cobertura XML, LCOV, or Go `-coverprofile` report for the selected root |
| `:coverage clear` | Clear manual and generated session-local coverage for the selected root |
| `:coverage text` | Open manual and generated coverage totals and per-file line summaries |

The Tests panel supports root selection, status/text filtering, Refresh, Run All, **Watch**, **Stop Watch**, Run Selection, Debug Selection, Rerun Failed, Cancel, **Import Coverage**, **Clear Coverage**, output inspection, and source navigation. An SSH, Docker, or WSL root inside a connected workspace runs explicit discovery and tests remotely and retrieves only declared results into Shed's private cache. A selected root with an already-running Dev Container runs explicit dynamic discovery and tests through `devcontainer exec`, using a generated project-mounted report cache only for that run. Debug Selection can likewise use a configured already-installed remote or Dev Container stdio adapter. Imports are explicit and local; covered/uncovered lines render in the active editor gutter. Tests are discovered only after an explicit refresh. Failure locations are also published to Problems under `test:<adapter>` without replacing quickfix entries. Adapter declarations, direct argv overrides, debug mappings, report-cache policy, remote boundary, and supported built-ins are in [Testing](TESTS.md).

## Settings and Configuration

### `:set` command

| Command | Action |
| :--- | :--- |
| `:set nu`, `:set number` | Enable absolute line numbers |
| `:set nonu`, `:set nonumber` | Disable line numbers |
| `:set rnu`, `:set relativenumber` | Enable relative line numbers |
| `:set nornu`, `:set norelativenumber` | Disable relative numbering (back to absolute) |
| `:set list`, `:set nolist` | Toggle whitespace visualization |
| `:set wrap`, `:set nowrap` | Toggle soft wrap |
| `:set hls`, `:set hlsearch` | Enable search highlight |
| `:set nohls`, `:set nohlsearch` | Disable search highlight |
| `:set ai`, `:set autoindent` | Enable leading and bounded lexical block auto-indent |
| `:set noai`, `:set noautoindent` | Disable auto-indent |
| `:set et`, `:set expandtab` | Enable expand-tab |
| `:set noet`, `:set noexpandtab` | Disable expand-tab |
| `:set cul`, `:set cursorline` | Enable current-line highlight |
| `:set nocul`, `:set nocursorline` | Disable current-line highlight |
| `:set tabstop=<n>`, `:set ts=<n>` | Set tab size (`1..16`) |
| `:set line.numbers=<mode>` | Set line-number mode (`none`, `absolute`, `relative`, `hybrid`) |
| `:set theme` | Show current theme |
| `:set theme=<name>` | Apply theme |
| `:set colorscheme=<name>` | Apply theme (alias) |
| `:set theme <name>` | Apply theme (space form) |
| `:set colorscheme <name>` | Apply theme (space form) |
| `:set conceallevel=<0|1|2>` | Set markdown conceal level |
| `:set bracketcolor`, `:set bracketcolors` | Toggle bracket pair colorization |
| `:set autopairs`, `:set noautopairs` | Toggle autopairs |
| `:set textwidth=<n>`, `:set tw=<n>` | Set text width |
| `:set scrolloff=<n>`, `:set so=<n>` | Set scrolloff |
| `:set <key>=<value>` | Set arbitrary runtime config key |
| `:set! <key>=<value>` | Set and persist key to `~/.shed/config.toml` |

### Config file commands

| Command | Action |
| :--- | :--- |
| `:settings`, `:config` | Open graphical Settings Editor |
| `:config file`, `:config toml`, `:config text` | Open user config file |
| `:config inspector`, `:config ui` | Open graphical Settings Editor |
| `:config save`, `:config write` | Persist current runtime config to disk |
| `:config heal` | Persist the deterministic repairs reported for the current config load |
| `:config status` | Show the current config load or recovery report in Configuration Status |
| `:config reference` | Show every typed setting with its description and allowed values in Settings Reference |
| `:config reload`, `:reload`, `:source` | Reload config from disk; a rejected or repaired file opens Configuration Status (automatic reloads only report in the status line) |
| `:clean`, `:shedclean` | Remove Shed data under `~/.shed` and reset in-memory history |

## Window, Picker, and UI Commands

| Command | Action |
| :--- | :--- |
| `:s`, `:split`, `:sp` | Horizontal split (`Cmd+D` in Vim/Emacs); `:s/old/new/` remains substitution |
| `:vs`, `:vsplit`, `:vsp` | Vertical split (`Cmd+Shift+D` in Vim/Emacs) |
| `:close`, `:clo` | Close active window (`Cmd+W`) |
| `:window`, `:win` `next\|previous\|left\|right\|up\|down\|equalize\|grow [percent]\|shrink [percent]` | Focus, equalize, or resize editor splits; omitted resize percentage is 5% |
| `:zoom`, `:uizoom` `in [default\|percent]\|out [default\|percent]\|reset` | Adjust UI zoom by the default 10%, or by a specified percentage; `reset` restores 100% |
| `:open [file\|folder]` | Native file chooser, or workspace-folder chooser that opens its tree |
| `:files` | Project file finder |
| `:findinfiles` | Prompt for text to search across workspace files (also Ctrl/Cmd+Shift+F in Plain mode) |
| `:grep <text>`, `:rg <text>` | Start cancellable incremental workspace text search in the Search panel; also populates quickfix navigation |
| `:project replace settings`, `:projectreplace settings` | Show persisted project-replace safety controls in a read-only report |
| `:project replace`, `:projectreplace`, `:projectreplace ui` | Open the docked Project Replace review panel |
| `:projectreplace text <subcommand>` | Run the legacy text workflow; previews and results open in the Project Replace popup |
| `:projectreplace enable`, `:projectreplace disable` | Persist the project-replace opt-in gate |
| `:projectreplace preview /find/replacement/` | Build an in-memory literal replacement preview; no file is written |
| `:projectreplace replace /find/replacement/ [confirm]` | Run the non-preview path only when preview is deliberately disabled |
| `:projectreplace file <id> [on\|off\|toggle]` | Select or deselect all previewed matches in a file |
| `:projectreplace match <id> [on\|off\|toggle]` | Select or deselect one previewed match |
| `:projectreplace apply confirm` | Start an explicit cancellable atomic apply for selected unchanged files when confirmation is required |
| `:projectreplace cancel` | Discard the current replacement preview |
| `:projectreplace preview-required on\|off`, `:projectreplace confirm on\|off`, `:projectreplace backup on\|off` | Persist preview, confirmation, or backup controls |
| `:projectreplace scope workspace\|current-file` | Persist replacement preview scope |
| `:palette`, `:commands` | Open the deduplicated command palette. Its complete action list is in [Command Palette](COMMAND_PALETTE.md); commands requiring arguments, force variants, and the palette opener itself remain in the command bar. |
| `:undo history`, `:undolist`, `:undotree` | Show undo state summary |
| `:theme`, `:theme list`, `:theme gallery`, `:themes` | Open the Theme Gallery with visual palette previews; `:theme <name>` applies one built-in theme for the current session |
| `:zen toggle`, `:zen` | Toggle Goyo layout with Limelight; restores Limelight's prior state when disabled |
| `:goyo toggle`, `:goyo` | Toggle the distraction-free layout without changing Limelight; hides status/line numbers/minimap/tree/tool windows while retaining every pane and split |
| `:limelight toggle`, `:limelight` | Toggle paragraph focus dimming; the current paragraph or selected text stays bright |
| `:minimap toggle`, `:minimap` | Toggle minimap panel |
| `:terminal open`, `:term`, `:terminal` | Open the configured default integrated terminal in a bottom split; terminal input owns focus, uses the system clipboard (`Cmd-C`/`Cmd-V` on macOS, `Ctrl-Shift-C`/`Ctrl-Shift-V` elsewhere), recognizes existing local `path:line[:column]` and HTTP(S) output links, and ignores zero-size resize events |

## Agent Workspace API

| Command | Action |
| :--- | :--- |
| `:agent api start` | Explicitly start a read-only loopback API for the selected workspace and its unsaved editor documents |
| `:agent api status`, `:agent` | Report API lifecycle and its private connection descriptor path |
| `:agent api stop` | Revoke owned connections and remove the owned descriptor asynchronously |

The API is disabled until explicitly started. From a terminal, use `shed --workspace-api --root <same-folder> --connect <descriptor-path> --stdio` or `--request '<JSON>'`. The CLI never opens an editor window. Descriptors contain credentials, must remain owner-only, and cannot be inside the exposed workspace. See [Agent workspace API](AGENT_WORKSPACE.md) for limits, errors and current operation coverage. This does not start an agent process or grant write/execution access.

## Workspace Index Commands

| Command | Action |
| :--- | :--- |
| `:workspace index`, `:workspace index status` | Show selected search source, persistent-index preference, cache status, and local cache cost |
| `:workspace index enable` | Persist the explicit persistent-index preference without building an index |
| `:workspace index disable` | Persist the ad-hoc default without deleting existing cache files |
| `:workspace index benchmark` | Start an explicit cancellable local index-build measurement |

## Performance and Local Diagnostics Commands

| Command | Action |
| :--- | :--- |
| `:perf`, `:perf status` | Show local-only timing, diagnostic-log, and workspace-index benchmark status with measurement limits |
| `:perf diagnostics`, `:perf log` | Show the newest readable structured entries from the local diagnostic log |
| `:perf benchmark` | Start the existing cancellable local workspace-index benchmark |

## Quickfix and Diagnostics Commands

| Command | Action |
| :--- | :--- |
| `:quickfix open`, `:copen` | Open the Results popup for the quickfix list |
| `:quickfix close`, `:cclose` | Close quickfix list |
| `:quickfix next`, `:cnext`, `:cn` | Next quickfix entry |
| `:quickfix previous`, `:cprev`, `:cp` | Previous quickfix entry |
| `:quickfix first`, `:cfirst` | First quickfix entry |
| `:quickfix last`, `:clast` | Last quickfix entry |
| `:quickfix current`, `:cc` | Jump to current quickfix entry |
| `:quickfix current <index>`, `:cc <index>` | Jump to one-based quickfix entry index |
| `:diagnostic show`, `:diagnostics`, `:diag`, `:ldiag` | Push current-buffer LSP diagnostics into quickfix |
| `:problems`, `:problems ui` | Open the docked, detachable Problems view of live LSP diagnostics plus retained quickfix producers |
| `:problems text` | Show the current aggregated Problems list as a read-only report in the Problems popup |
| `:problems all\|errors\|warnings\|info\|hints\|other` | Open Problems with a severity filter |
| `:diagnostic next`, `:dnext`, `:dn` | Jump to next diagnostic |
| `:diagnostic previous`, `:dprev`, `:dp` | Jump to previous diagnostic |

## Debug Commands

| Command | Action |
| :--- | :--- |
| `:debug`, `:debug ui` | Open the docked Debug panel |
| `:debug text [subcommand]` | Open legacy debug scratch output |
| `:debug vscode` | Inspect strict runtime-only `.vscode/launch.json` and imported `.code-workspace` launch compatibility; accepted profiles are named `vscode:<name>` and still require explicit selection/start |
| `:debug import [vscode]`, `:debug imports`, `:debug forget-imports` | Explicitly snapshot the currently accepted VS Code launch subset into private Shed session state, inspect it, or remove it; snapshots are named `imported:vscode:<name>`, never write project files, and still require an explicitly configured adapter and start |
| `:debug select <name>`, `:debug start [name] [-- input=value ...]`, `:debug stop`, `:debug restart [name] [-- input=value ...]` | Control an explicit DAP session, including user-installed Python/Go profiles plus explicit compiled-artifact C#/.NET and native LLDB adapters; declared native launch inputs can override defaults after `--`, while a configured pre-launch workspace task or a label mapped from an accepted VS Code process or POSIX-shell task must succeed before its adapter starts |
| `:debug continue`, `:debug next`, `:debug stepin`, `:debug stepout`, `:debug pause` | Send a capability-declared DAP execution control; Continue/step require a paused thread |
| `:debug goto [line]` | Run the paused thread to the active file's caret or one-based line when the adapter declares and advertises standard DAP `gotoTargets` support |
| `:debug breakpoint list` | Open persisted source breakpoints for the selected workspace |
| `:debug breakpoint enable\|disable\|remove <line>` | Update the active file's source breakpoint |
| `:debug breakpoint condition\|hit\|log <line> <value>` | Set a bounded condition, hit condition, or log message on the active-file breakpoint |
| `:debug breakpoint clear-condition\|clear-hit\|clear-log <line>` | Clear one active-file breakpoint option |
| `:debug function list` | Open persisted function breakpoints for the selected workspace |
| `:debug function add\|enable\|disable\|remove <name>` | Add or update a named function breakpoint; it is synchronized only with a declared and runtime-advertised DAP function-breakpoint adapter |
| `:debug function condition\|hit <name> -- <value>` | Set a bounded function-breakpoint condition or hit condition; `--` separates a name that may contain spaces from its value |
| `:debug function clear-condition\|clear-hit <name>` | Clear one function-breakpoint option |
| `:debug exception list` | Show exception filters returned by the current compatible adapter and their effective workspace settings |
| `:debug exception enable\|disable <filter>` | Persist an explicit override and synchronize it with the running compatible adapter |
| `:debug variables [reference]` | Refresh paused-frame inspection, or lazily load one nested variable reference shown by the Debug panel/inspector |
| `:debug set <reference> <name> -- <value>` | Change a displayed paused variable only when the adapter was declared with `set_variable` and advertises `supportsSetVariable` |
| `:debug eval <expression>` | Evaluate one bounded single-line expression in the selected paused frame with standard DAP `repl` context |
| `:debug console [clear]` | Show retained adapter output and REPL evaluations, or clear the retained console text |

## LSP and Symbol Commands

### Top-level LSP shortcuts

| Command | Action |
| :--- | :--- |
| `:lsp <subcommand>` | Run explicit LSP subcommand |
| `:lsp definition`, `:definition` | LSP go-to-definition |
| `:lsp type definition`, `:lsp type-definition`, `:typedefinition`, `:typedef` | LSP go-to-type-definition |
| `:lsp implementation`, `:implementation`, `:impl` | LSP go-to-implementation; multiple results open a searchable location picker |
| `:highlights`, `:documenthighlights` | Highlight LSP symbol occurrences in the current document; cleared on edits, pane changes, or `clear` |
| `:lsp hover`, `:hover` | LSP hover |
| `:lsp references`, `:references` | LSP references in a searchable location picker; also fills quickfix |

### `:lsp` subcommands

| Command | Action |
| :--- | :--- |
| `:lsp completion`, `:lsp complete`, `:lsp comp` | Completion picker (LSP with local fallback) |
| Insert-mode typing | Debounced suggestions after two word characters or a server-advertised trigger character; LSP details resolve only for the selected item |
| Insert-mode `Ctrl-n` | Manually open the asynchronous completion popup, including at an empty prefix; user snippets, LSP, and cached open-buffer words are merged; Up/Down or Ctrl-p/Ctrl-n selects, Tab/Enter applies, Escape cancels |
| After any snippet completion | Tab/Shift-Tab moves through ordered placeholders; positions survive ordinary edits |
| Insert `(` or `,` | Shows capability-gated asynchronous signature help; the next edit or Escape cancels it |
| `:lsp definition`, `:lsp def` | Go to definition |
| `:lsp type definition`, `:lsp typedefinition`, `:lsp type`, `:lsp typedef` | Go to type definition |
| `:lsp implementation`, `:lsp impl` | Go to implementation; multiple results open a searchable location picker |
| `:lsp highlights` | Highlight server-reported occurrences for the caret symbol; `:lsp highlights clear` removes them |
| `:lsp calls incoming\|outgoing` | Open searchable lazy LSP call hierarchy |
| `:lsp typehierarchy supertypes\|subtypes` | Open searchable lazy LSP type hierarchy |
| `:lsp hover` | Show hover info |
| `:lsp semantic`, `:lsp semantictokens` | Browse named token types and jump to their source. Supported tokens also render inline by default |
| `:lsp inlay`, `:lsp inlayhints` | Browse current-document hints and jump to their source. Supported hints also render inline by default |
| `:lsp codelens [index]`, `:lsp code-lens [index]` | Browse actions in the Code Lenses popup. Run Action or pass an explicit index to run an available lens |
| `:lsp selection`, `:lsp selection expand` | Expand the active selection to the next larger LSP selection range at the caret |
| `:lsp links [index]`, `:lsp documentlinks [index]` | Review targets in Document Links. Open Link or pass an explicit index to open a resolved local-file, HTTP(S), or mail link |
| `:lsp colors`, `:lsp documentcolors` | Browse RGBA swatches in Document Colors and jump to their source |
| `:lsp pulldiagnostics`, `:lsp pulldiag` | Explicitly refresh a current-document pull-diagnostic provider and open its results in quickfix |
| `:lsp workspacediagnostics`, `:lsp workspacediag` | Explicitly request bounded direct workspace diagnostics from active compatible servers and open local-file results in quickfix |
| `:lsp folding`, `:lsp foldingranges` | Browse current-document folding ranges and jump to a range start |
| `:lsp format` | Apply server formatting edits to the current document when supported |
| `:format current`, `:format`, `:fmt` | Format with the current extension's selected formatter policy |
| `:format policy`, `:formatter`, `:formatpolicy` | Edit the current extension's formatter mode, direct command, args, and format-on-save policy |
| `:lsp references`, `:lsp refs` | Find references in a searchable location picker; also fills quickfix |
| `:lsp rename [newName]` | Enter a new name in the Rename Symbol popup or pass it directly to prepare the review |
| `:lsp renameapply`, `:lsp rename!` | Apply pending rename edits |
| `:lsp renamecancel`, `:lsp renameclear` | Discard pending rename |
| `:lsp codeaction [index]`, `:lsp codeactions [index]`, `:lsp actions [index]`, `:lsp ca [index]` | Review the diagnostic-anchored actions at the caret. An index opens that action's preview directly |
| `:lsp codeaction apply` | Apply the reviewed code-action preview |
| `:lsp diagnostics`, `:lsp diag` | Same as `:diagnostics` |
| `:lsp status` | Inspect server state, capability availability, and errors by workspace |
| `:lsp restart [ext]` | Restart LSP for extension (defaults to current buffer extension) |
| `:lsp stop [ext]` | Stop LSP for extension |
| `:lsp servers` | Filter configured and built-in server mappings and inspect launch commands |
| `:lsp manage`, `:lsp manage ui` | Open the local Language Services panel; each install/update requires a fresh GUI confirmation |
| `:languageservices`, `:language-services`, `:lspmanage` | Direct-command aliases that open Language Services; the command palette uses `:lsp manage` |
| `:lsp manage status` | Inspect managed install availability and cached local detection |
| `:lsp log` | Filter language-server errors and inspect their details |

### Symbol and location helpers

| Command | Action |
| :--- | :--- |
| `:document symbols [query]`, `:symbols [query]`, `:sym [query]` | Asynchronous LSP document-symbol picker for the current file; falls back to a local Java AST declaration scan or lexical outlines when unavailable |
| `:workspace symbols [query]`, `:workspace sym [query]` | Open workspace symbol search, optionally with an initial query. It uses available language servers and falls back to bounded local declaration search. |
| `:45` | Go to line 45 (any numeric command) |

## Git Commands

### Top-level

| Command | Action |
| :--- | :--- |
| `:git` | Show git status |
| `:git help` | Show git help buffer |

### `:git` subcommands

| Command | Action |
| :--- | :--- |
| `:git workbench`, `:git changes`, `:git ui` | Open docked Git Changes panel |
| `:git worktree`, `:git worktrees`, `:git stash`, `:git stashes` | Open graphical worktree and stash controls |
| `:git text [subcommand]` | Run Git command with legacy text presentation |
| `:git status`, `:git st` | Status (`--short --branch`) |
| `:git diff [args]` | Diff |
| `:git log [count]` | Colored topology graph (default 20); click a commit for its details. Falls back to the ASCII log when graphical Git history is disabled. |
| `:git branch`, `:git branches` | List branches; press Enter on a local branch to switch to it |
| `:git add <paths...>`, `:git stage <paths...>` | Stage paths |
| `:git restore <paths...>`, `:git unstage <paths...>` | Unstage paths |
| `:git commit <message>` | Commit staged changes |
| `:git amend <message>`, `:git amend --no-edit` | Amend latest commit |
| `:git checkout <arg>`, `:git co <arg>` | Checkout branch/path |
| `:git switch <branch>`, `:git sw <branch>` | Switch branch |
| `:git permalink [line\|start-end]`, `:git link [line\|start-end]` | Show an immutable current-file permalink for supported GitHub, GitLab, or Bitbucket `origin` remotes; GitHub/GitLab accept ranges |
| `:git hunk stage [line]` | Stage hunk at current or explicit line |
| `:git hunk unstage [line]` | Unstage hunk at current or explicit line |
| `:git hunk revert [line]` | Revert hunk at current or explicit line |

## Update Commands

| Command | Action |
| :--- | :--- |
| `:update`, `:update status` | Show local consent, configuration, trusted-metadata, and error state; no request |
| `:update consent`, `:update enable` | Show consent boundary, then enable signed metadata checks |
| `:update disable` | Revoke consent and cancel the tracked check |
| `:update check` | Start a consent-gated signed metadata check |
| `:update open` | Open a verified platform installer URL in the system browser |
| `:update rollback` | Report the no-op rollback boundary because Shed never replaces itself |

See [Update Checks](UPDATES.md) for endpoint/key configuration and metadata validation.

## Tree Commands

| Command | Action |
| :--- | :--- |
| `:tree toggle` | Toggle tree pane (open/close) |
| `:tree` | Toggle tree pane (open/close) |
| `:tree <path>` | Open tree rooted at path |
| `:tree refresh` | Refresh tree |
| `:tree reveal` | Reveal current file in tree |
| `:tree new <path>` | Create file |
| `:tree mkdir <path>` | Create directory |
| `:tree rename <from> <to>` | Rename/move path |
| `:tree rm <path>`, `:tree delete <path>` | Delete file or empty directory |
| `:tree rm! <path>`, `:tree delete! <path>` | Force recursive delete |

The Explorer loads directories when expanded. Use arrows or `j`/`k` to select, Left/Right to collapse or expand, and `Enter` or `o` to open the selected file. Drag a file onto an editor to open it in a split. The left and right edges create side-by-side panes; the central top and bottom halves create stacked panes. A translucent, theme-colored preview marks the new pane's location before the drop.

## Session and Workspace Commands

| Command | Action |
| :--- | :--- |
| `:session save [name]` | Save session JSON |
| `:session load [name]` | Load session (blocks if unsaved changes exist) |
| `:session load! [name]` | Force load session |
| `:session list` | List sessions |
| `:workspace save [name]`, `:ws save [name]` | Save workspace profile |
| `:workspace load [name]`, `:ws load [name]` | Load workspace profile |
| `:workspace load! [name]`, `:ws load! [name]` | Force load workspace profile |
| `:workspace list`, `:ws list` | List workspace profiles |
| `:workspace`, `:workspace ui`, `:workspace folders` | Open the Workspace Folders popup |
| `:workspace roots` | Show workspace folders and imported-manifest details in a read-only report |
| `:workspace add <folder>` | Add a local folder without changing the active tree |
| `:workspace open <folder>`, `:workspace switch <folder\|index>` | Make a workspace folder active and show its tree |
| `:workspace remove <folder\|index>` | Remove a folder from the workspace; files are retained |
| `:workspace import <manifest>` | Replace folders from a validated `.shed-workspace` or `.code-workspace` list; the latter can additionally expose strict session-only VS Code task/launch compatibility, the documented two-key editor-settings subset, Explorer-only `files.exclude` globs, and workspace Search/Project Replace `search.exclude` globs |
| `:workspace reload`, `:workspace refresh` | Re-read the editor-settings snapshot of an imported `.code-workspace` only when its resolved folder set is unchanged; does not run tasks or a debugger |
| `:workspace export <manifest>` | Write the current folders as a portable manifest |

For a file inside a configured workspace folder, task discovery, built-in SCM, and Dev Container commands use the deepest folder containing that file. For a scratch or outside file, they use the selected workspace folder. The Tests panel intentionally exposes its own root selector, so a user can inspect or run a sibling project's tests without changing editors.

Portable-manifest format, safety boundary, and its distinction from private session profiles: [Workspace Manifests](WORKSPACE_MANIFESTS.md).

## Markdown and Writing Commands

| Command | Action |
| :--- | :--- |
| `:markdown toc`, `:document toc`, `:toc` | Open markdown table-of-contents buffer |
| `:markdown outline`, `:document outline`, `:outline` | Open the Markdown table of contents, or the symbol Outline popup for other files |
| `:markdown preview`, `:mdpreview` | Open a live native Markdown preview beside the source buffer |
| `:markdown refresh` | Re-render the open Markdown preview |
| `:markdown close` | Close the open Markdown preview |
| `:markdown heading promote`, `:markdown heading demote` | Shift the current verified ATX heading by one level, retaining existing single-line shift behavior outside headings |
| `:markdown heading promote-subtree`, `:markdown heading demote-subtree` | Atomically shift a supported standalone ATX subtree; code examples remain source text |
| `:markdown checkbox toggle`, `:toggle`, `:checkbox` | Toggle markdown checkbox under cursor |
| `:markdown table insert`, `:table` | Insert default `3x2` markdown table |
| `:table NxM` | Insert `NxM` table |
| `:table align` | Align current markdown table |
| `:table sort N` | Sort table by column `N` ascending |
| `:table sort N desc` | Sort table by column `N` descending |
| `:table insert-col` / `insertcol` / `addcol` | Insert table column after current column |
| `:table delete-col` / `deletecol` / `delcol` | Delete current (or specified) table column |
| `:markdown link insert`, `:link` | Wrap selected text as a literal link label and select `url`; otherwise insert the existing link template |
| `:markdown image insert`, `:img`, `:image` | Wrap selected text as literal image alt text and select `path`; otherwise insert the existing image template |
| `:conceal 0|1|2`, `:conceallevel 0|1|2` | Set markdown conceal level |
| `:snippets`, `:snippet` | Show user and built-in snippets for the current language |
| `:snippet edit`, `:snippets open`, `:snippets edit` | Create if needed and open global user snippets |
| `:bracket colors toggle`, `:bracketcolor`, `:bracketcolors` | Toggle bracket pair colorization |

Markdown preview is native, live, and side-by-side; it renders CommonMark + GFM, TeX math, local images, and Mermaid fences while escaping raw HTML and never fetching remote assets. See [Markdown Preview](MARKDOWN_PREVIEW.md).

## Registers, Marks, Help, and Misc

| Command | Action |
| :--- | :--- |
| `:register list`, `:registers`, `:reg` | Show register contents |
| `:yank ring`, `:yankring`, `:pastepicker`, `:yr` | Yank/delete history picker |
| `:mark list`, `:marks` | Show marks for current buffer |
| `:document wordcount`, `:wc`, `:wordcount` | Show line/word/char count |
| `:command log`, `:log`, `:commandlog` | Open command log file |
| `:help open`, `:help [topic]`, `:h [topic]` | Open help buffer |

## SCM, Docker, Remote Workspaces, and Notebooks

| Command | Action |
| :--- | :--- |
| `:scm`, `:scm list` | List SCM providers that support the active workspace |
| `:scm status [provider]` | Show SCM status from one/all supported providers |
| `:scm <provider> <declared-action> [args]` | Run an explicitly declared provider action |
| `:remote providers` | List built-in remote workspace providers |
| `:remote open <uri>` | Explicitly connect a remote workspace as a local working tree/mirror |
| `:remote reconnect <id>` | Reconnect an existing mirror URI |
| `:remote bootstrap <ssh-uri>` | Create an SSH workspace directory without installing host software |
| `:remote pull\|push\|close <id>` | Synchronize or disconnect a remote workspace |
| `:remote sync start <id> [seconds]`, `:remote sync stop <id>`, `:remote sync list` | Start, stop, or inspect opt-in automatic remote pulls |
| `:remote exec <id> <command...>` | Explicitly run a direct-argv command in a connection when its provider supports execution |
| `:remote terminal <id> [command...]` | Open an explicit interactive terminal at the connection root when its provider supports it |
| `:remote use <id>`, `:remote unuse <id>` | Start/stop in-memory routing of new ordinary terminals and `:task run` calls through an eligible connected remote workspace |
| `:remote forward <id> <local-port> <remote-host> <remote-port>` | Explicitly start a loopback-only local SSH forward for a connected `ssh://` workspace |
| `:remote forward list`, `:remote forward close <local-port>` | Show forward state or stop one explicit SSH forward |
| `:container status` | Show the active workspace's `.devcontainer/devcontainer.json` and whether it is connected for this application session |
| `:container build` | Explicitly build the active workspace's Dev Container through the local CLI |
| `:container up`, `:container start` | Explicitly run the local `devcontainer up` workflow as a cancellable job |
| `:container lifecycle`, `:container run-user-commands` | Explicitly run Dev Container lifecycle user commands |
| `:container stop`, `:container down` | Explicitly stop or tear down the active workspace's Dev Container through the local CLI |
| `:container connect`, `:container reopen` | Explicitly start/verify the Dev Container, then route new ordinary terminals and tasks for that workspace through it for this application session |
| `:container disconnect` | Stop that routing without stopping or deleting the container |
| `:container exec <command...>`, `:container terminal [command...]` | Explicitly run/open a direct-argv command through the local Dev Container CLI |
| `:container open <container> <absolute-path>` | Open an explicit Docker container mirror |
| `:docker`, `:docker ui`, `:docker workbench` | Open the themed local Docker workbench |
| `:docker list`, `:docker ps`, `:docker status` | Show local Docker containers and their state in a read-only report |
| `:docker inspect <container>` | Show one local container's metadata in the Tasks popup |
| `:docker start\|stop\|restart <container>` | Explicitly change one local container's lifecycle state |
| `:docker logs <container> [lines]` | Show bounded container logs in the Tasks popup (default 500 lines, maximum 10,000) |
| `:docker exec <container> <command...>`, `:docker terminal <container> [command...]` | Explicitly run or open a PTY command in a running local container |
| `:docker open <container> <absolute-path>` | Create a local mirror of an absolute container path |
| `:compose`, `:compose status` | Show the nearest workspace-root local Compose configuration without contacting Docker |
| `:compose up [service...]`, `:compose build [service...]`, `:compose ps`, `:compose services`, `:compose logs [service...]` | Explicitly manage, inspect, or read bounded local Compose output in the Tasks popup |
| `:compose exec <service> <command...>`, `:compose terminal <service> [command...]` | Explicitly run or open a PTY in a running Compose service |
| `:compose redeploy <service>`, `:compose down` | Explicitly rebuild/recreate one service, or stop/remove the stack without volumes/images flags |
| `:database`, `:database status` | Show the local database CLI boundaries without opening a connection |
| `:database query <quoted-sql>`, `:database tables`, `:database file <workspace-relative.sql>` | Explicitly execute a PostgreSQL query, bounded table listing, or workspace SQL file; output opens in the Tasks popup |
| `:database terminal` | Open an explicit interactive `psql` terminal |
| `:database sqlite query <workspace-relative.db> <quoted-sql>`, `:database sqlite tables <workspace-relative.db>`, `:database sqlite terminal <workspace-relative.db>` | Query, list, or open an existing workspace-local SQLite database through `sqlite3`; output opens in the Tasks popup |
| `:database mysql query <quoted-sql>`, `:database mysql tables`, `:database mysql terminal` | Query, list the selected database's tables (output in the Tasks popup), or open the installed `mysql` client using its user-managed option/login configuration |
| `:notebook open`, `:notebook run [kernel]`, `:notebook kernels`, `:notebook select`, `:notebook kernel [name]`, `:notebook console [kernel]`, `:notebook raw` | Open, execute with the persisted or one-shot local kernelspec, discover or select installed local kernels, persist a known kernel name, open a local Jupyter Console, or show raw JSON for the current `.ipynb` file |
| `:terminal list`, `:terminal profile <builtin:id\|id>` | Show the configured default plus detected built-in profiles; open one explicitly |
| `:terminal split <side|bottom>` | Open the configured default terminal beside the active pane or below it |
| `:terminal commands`, `:terminal cwd` | Show in-memory Bash/Zsh/Fish shell-integration events or latest reported cwd |

See [Docker](DOCKER.md), [Remote Workspaces](REMOTE_WORKSPACES.md), [Jupyter Notebooks](NOTEBOOKS.md), and [Terminal](TERMINAL.md).

## Extended / User-Defined Commands

| Mechanism | What it adds |
| :--- | :--- |
| `"command.alias.<new>" = "<builtin>"` in `~/.shed/config.toml` | Adds command aliases resolved before execution |
| `"command.user.<name>" = "<shell>"` in `~/.shed/config.toml` | Adds `:<name>` shell-backed user commands |
