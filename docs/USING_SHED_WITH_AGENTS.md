# Use Shed with an external coding agent

## Ask your coding CLI to use Shed

Shed has no built-in chat (it was removed on 10 December 2026). Talk to your coding CLI (Codex, Claude Code, OpenCode or another) where you already use it, and ask it to use Shed. Shed is the surface the agent works in: you approve control once, then watch it open, read and edit the real files, and take control back at any time with **Take Back Control** (Ctrl+Shift+Esc). **View → Agent Changes…** shows what it changed and opens Review.

### From Shed's own terminal

Open a terminal in Shed (`:terminal`), start your CLI there (`codex`, `claude`, `opencode`), and say "use Shed". The agent can find out how by itself: every Shed terminal has a `shed` command and `SHED_WINDOW`, which names the window the terminal belongs to.

```sh
shed ctl help                                                     # step-by-step instructions for the agent
printf '%s\n' 'Turn on format on save' | shed ctl attach --agent Codex --task-file -
shed ctl ui-targets                                               # after you approve; no environment to copy
shed ctl session-finish --task-file - <<< 'Turned on format on save.'
```

`attach` shows the usual approval prompt in that window and waits up to two minutes. Nothing is granted until you click **Allow Control**, and **Take Back Control** works as always. After approval, later `shed ctl` commands in the same terminal use the approved session automatically (it is kept in an owner-only file next to the window's pointer and removed by `session-finish`). Opening a terminal starts the window's authenticated control listener if it is not already running. Turn this off with **Settings → Agents in the terminal can ask for control** (`agent.terminal.attach = false`); it applies to terminals opened afterwards. Outside Shed's terminals `shed ctl help` explains `shed delegate` instead.

Status: verified locally by unit tests and the build (10 December 2026). Not yet run end to end on screen, and not yet user-approved.

Once attached, an agent can also change a setting in one step with `shed ctl set <key> <value>` (you watch Settings open and the value change), type into a running terminal and press keys there (answer a prompt, press Ctrl-C), rename a symbol, format a file or run code actions through Shed's preview, and create, rename or delete files from the Explorer's right-click menu. See [workbench control](AGENT_WORKBENCH_CONTROL.md#surfaces-and-workflows).

To start a CLI on a one-off task from inside Shed, use `:agent task` (Delegate Task). It starts the CLI with Shed's instructions and the same approval prompt.

Reads performed through the instructed `ctl read <path>` open and highlight the real file. Ordinary writes use the existing watcher and animations. Agent instruction compliance still matters: ordinary filesystem reads cannot be inferred by the watcher. Native tool permissions and login remain those of the CLI; Shed adds no permission-bypass flags.

For an already-running external agent, one command launches a normal Shed window and waits for your approval:

```sh
printf '%s\n' 'Describe the project task here.' | ./scripts/shed delegate . --agent Codex --task-file -
```

The JSON result contains `SHED_CONTROL`, `SHED_DELEGATION` and ready-to-use agent instructions. Have the agent use that environment for its Shed commands. `--connect <descriptor>` explicitly targets an existing control-enabled window instead of opening another. No window is chosen implicitly. An agent that ignores the instructions can still write files, but ordinary filesystem reads cannot produce reading animations.

After a disk write to an open file, `shed ctl sync <path> --sha256 <raw-file-SHA-256> --timeout-ms 2500` acknowledges that Shed's editor snapshot matches the expected bytes. It waits off the EDT and rejects dirty buffers, changed bytes and deadlines. It never forces a reload or overwrites a draft.

See [delegation, lifecycle, tests and limitations](AGENT_DELEGATION.md). The sections below document the existing explicitly enabled, human-reviewed proposal workflow; that workflow remains available separately.


Shed uses the same source buffers and Undo history for human and reviewed agent edits. Start Shed normally, open the intended project, and explicitly run `:agent api start control`. The status line shows a private connection descriptor. Stop access with `:agent api stop`. Credentials remain in the owner-only session directory; do not paste key contents into a prompt.

Select that attachment once in your shell:

```sh
export SHED_CONTROL=/path/shown/by/Shed/status-ATTACHMENT.json
shed ctl state
shed ctl open src/App.java
shed ctl read --offset 0 --limit 2048
```

`--connect <descriptor>` is the equivalent explicit option. The matching `.key` filename is derived from the authenticated descriptor; `--credential <file>` remains available. There is no automatic choice among running windows or projects. The installed launcher may be replaced with `java -jar /path/to/shed.jar` in these examples. All replies are JSON-RPC JSON; `--json` is optional. Existing `--workspace-api` commands remain available.

To show what an external agent is reading, use the path form:

```sh
shed ctl read src/App.java --offset 0 --limit 2048 --agent "My agent"
```

This opens the actual file in the source pane, reveals the requested chunk, returns its exact text and displays a slower amber reading pulse with an underline marker and reading label. It can start with the tree active and an untitled source pane; an existing unsaved draft stays in its buffer. The animated pulse expires after approximately six seconds and clears on source changes, document replacement or hiding. Reduced motion retains a static indicator until replacement/cleanup without a running animation timer. No human caret/selection is moved by the reading decoration itself. Opening a different file uses the existing navigation behavior.

Continue from `nextOffset` to reveal successive chunks. `shed ctl read` without a path remains an observation of the already-active file without visual side effects; `read-file` remains the existing project read. Ordinary `cat`, editor tool and filesystem reads do not send reading signals. Ask the external agent to use the path form when visualizing reads. The label is agent-reported, not proof of who accessed a file. Use matching client/application builds and relaunch older windows after upgrading.

Opening and reading are checked requests, not a single atomic RPC. Human context changes can reject the read after the file has opened; do not retry an uncertain navigation blindly. The API retains path policy, root pinning, project authorization, source revision and pane/context checks.

Read replies include `documentId`, `documentRevision`, exact UTF-16 `offset`/`nextOffset`, and `truncated`. Reads are bounded to 2,048 UTF-16 units and respect grapheme boundaries. Continue from `nextOffset`; never interpret it as a byte or code-point index. Use the document ID and revision from the observation that motivated your edit:

```sh
shed ctl propose --document DOCUMENT_ID --revision REVISION \
  --start 100 --end 150 --text-file /tmp/desired-chunk.txt
shed ctl replace --document DOCUMENT_ID --revision REVISION \
  --text-file /tmp/desired-small-file.txt
```

`--text-file -` reads bounded UTF-8 from stdin. A chunk is limited to 8,192 UTF-16 units. `replace` means the entire currently observed small document; use it only when you have read the complete source. `--request-id` supports deliberate retry identification; do not retry an uncertain mutation blindly. Invalid/stale context fails rather than retargeting another buffer. There is no CLI Apply, Save, arbitrary process execution, or automatic acceptance. The human explicitly opens `:agent proposals`, chooses hunks, and presses Apply. Incoming proposals do not open the review panel automatically. Text changes become dirty editor contents; saving remains a separate human action.

You can show a transient distinct agent marker and pulsing source range with:

```sh
shed ctl activity --start 100 --end 150
```

This never types fake intermediate characters into the source or moves the human caret. Complex/large wrapped layouts retain the existing performance restrictions. Missing glyph coverage in the physical default font remains a separate limitation; use exact source replies as the text authority.

## Shed-only mode

By default an agent in Shed's terminal still has its own tools: Claude Code or Codex can edit files and run shell commands directly, and Shed only shows those edits after they land. To have it work only through Shed, where you can watch every step, turn on `agent.terminal.shed.only` in Settings. An agent can ask to change it with `shed ctl set`, but you have to allow the change in Shed. It applies to terminals opened afterwards.

In those terminals `claude` and `codex` start through small launchers placed ahead of the real programs on `PATH`, and the terminal exports `SHED_ONLY=1`:

- **Claude Code** starts with `--settings`, which denies its own file tools (Edit, Write, NotebookEdit, Read, Grep, Glob), subagents and MCP tools. A Bash hook lets through only `shed ctl …` calls, optionally fed by a quoted heredoc or one `echo`/`printf` pipe; it refuses chaining, redirection and substitution. Deny rules set this way cannot be undone by your own or the project's Claude Code settings. A `disableAllHooks` in those settings may switch off the hook, but the deny rules still apply.
- **Codex** starts with `--sandbox read-only --ask-for-approval on-request`, so its own commands cannot write files. That sandbox also blocks the local connection `shed ctl` uses (checked on this Mac with Codex 0.174), so Codex asks you before running `shed ctl` outside it. Codex can still read files with its own commands without that showing in Shed.

Everything an agent needs then has a visible Shed command: `read`, `search`, `files`, `definition`, `references`, `ui-run files.change` or the Explorer menu for file changes, `git …`, `tests run`, `set`, and `terminal-run` for builds. Approve a test command once with **Always allow this command in this project**, and it runs in view from then on without asking. Manage that list from Tool Windows › Allowed Agent Commands….

Status (12 December 2026): launchers, hook and command check verified locally by unit tests; the Codex sandbox behaviour checked with `codex sandbox`. Not yet run end to end with a real Claude Code or Codex session, and not yet user-approved.

## Suggested agent instruction

> Use the explicit Shed attachment selected by SHED_CONTROL. Read the intended source and retain its document ID and revision. Propose bounded changes through `shed ctl`; leave acceptance and saving to the human. If a request is stale, reread and reconsider. Never execute future/unknown endpoints, edit the backing file to bypass review, or treat screenshots as authoritative text. Leave the source and view useful for human review.

Authentication protects the attachment against clients without its key and binds it to the selected instance. It is not an OS sandbox against another process with unrestricted access to the same user’s files. Do not expose the endpoint to other hosts or share private session files.

## Named activity and cancellation

For search matches, examining/navigation targets, check results and conflicts in the actual source buffer, see [agent buffer intentions](AGENT_BUFFER_INTENTS.md). All harnesses use the same `shed ctl intent` contract for these signals. Moves, symbol renames, formatting and agent-driven reverts use ordinary observed edits with the existing deletion/creation animations.

```sh
shed ctl progress --session-id turn-1 --agent Codex --phase thinking --completed 1 --total 3 --start 100 --end 150
shed ctl activity-state
shed ctl propose --session-id turn-1 --document DOCUMENT_ID --revision REVISION --start 100 --end 150 --text-file /tmp/chunk.txt
shed ctl cancel --session-id turn-1
```

Phases are `reading`, `thinking`, `proposing`, `complete`, `cancelled`, and `failed`. A total of zero means indeterminate progress. One display session is active per attachment; another session is rejected until the current one finishes or is cancelled. A finished session ID cannot resume. Names are display labels, not authenticated agent identities. Updates reuse the status line and distinct source marker; progress pulses expire after 30 seconds without another update and stop on source edits, hidden/disposed views, completion, cancellation, or attachment revocation. Reduced-motion preferences remain authoritative.

Pass the same `--session-id` with edit proposals to make cancellation meaningful: finished/cancelled sessions cannot submit new chunks. Cancellation is cooperative; it does not terminate an external agent process or retract an already durable proposal. Reject an outstanding proposal in the review panel. `:agent api stop` revokes the entire attachment. Legacy one-shot proposals without a session remain available.

## Reviewed project changes

`read-file` observes a project-relative file without switching the human's tab. It returns a bounded `file` object containing `content`, opaque `version`, `offset`, `nextOffset`, `length`, `truncated`, and `source`. Keep the version from the source you actually inspected.

```sh
shed ctl read-file src/Other.java
shed ctl propose-files --changes-file /tmp/reviewed-changes.json --request-id task-42
```

The changes file is a JSON array, at most eight files and 8,192 replacement UTF-16 units total:

```json
[
  {"kind":"text","path":"src/Other.java","version":"VERSION_FROM_READ","text":"desired full source"},
  {"kind":"create","path":"src/New.java","text":"class New {}\n"},
  {"kind":"rename","path":"old.txt","version":"VERSION_FROM_READ","destination":"new.txt"},
  {"kind":"delete","path":"obsolete.txt","version":"VERSION_FROM_READ"}
]
```

These operations create one proposal in the existing multi-document review panel. They do not apply remotely. The human inspects each file and accepts through existing checked transactions and recovery. Applying text to an open buffer leaves it dirty; applying changes to closed files and create/rename/delete operations deliberately changes disk through that existing review action. Review Undo restores the transaction, subject to the existing conflict checks. No remote save or arbitrary tool execution is exposed. Paths outside the approved project, nested independently configured roots, protected README files, excluded environment files, stale versions and conflicting targets are rejected. The trusted-local path contract is not a sandbox against hostile same-user filesystem races.

## Feedback and rendered-file observation

```sh
shed ctl diagnostics
shed ctl feedback
shed ctl open notes.md
shed ctl preview
shed ctl preview-state
shed ctl preview-capture --output /tmp/shed-preview.png
```

Diagnostics return at most 32 cached entries for the active source (256 message units each), with zero-based LSP UTF-16 line/column coordinates. They do not start a server or consume its pending message queue. `freshness: unverified` is intentional: the existing cache does not bind every entry to an exact source revision. The response's document revision identifies the observation context, not guaranteed diagnostic freshness. Feedback returns aggregate existing application job counts, without commands, environment, output, unrelated filenames or execution permissions.

Agent-opened previews reuse Shed's existing Markdown preview and disable remote image fetching for the newly opened preview without changing saved preferences. A pre-existing human-opened preview retains its existing policy. Observation is limited to Markdown sources of at most 4,096 UTF-16 units. Mermaid, math and local image support remain those of the existing preview renderer; this does not add inline source rendering.

Capture reads only the current source's existing, showing, revision-current preview viewport. It crops up to 256×160 logical units at the actual display scale, at most 262,144 pixels and 20,000 PNG bytes. A more complex viewport can exceed the byte budget and is rejected. The CLI creates a new requested output file and refuses to overwrite an existing file. No desktop, other application, source tab, picker or arbitrary window can be selected for capture. Captures are visual observations, not authoritative source text. Known physical-font glyph coverage, first-use Unicode layout and stock HTML-preview EDT latency limitations remain open. Readiness/timeout/context errors are reported; do not retry a potentially applied presentation operation blindly.

## Visualize ordinary CLI edits

For a CLI agent that already edits files directly, use `shed visualize .`. The watcher works with any agent or tool writing project files; an optional `--agent "Display name"` only labels the presentation. It opens a normal editor window with background watching and returns; ordinary filesystem changes appear in Agents → Live changes without being converted to proposals. See [the live visualization guide](LIVE_AGENT_VISUALIZATION.md) for baselines, follow/pause, controls and limits.

For output-producing tool commands in the normal terminal, see [agent terminal commands](AGENT_TERMINAL.md). They require the explicit terminal-enabled attachment and per-request approval.
