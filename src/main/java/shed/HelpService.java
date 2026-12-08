package shed;

public class HelpService {
    public String getHelpText(String topic, String version) {
        String normalizedTopic = topic == null ? "" : topic.trim().toLowerCase();
        if (normalizedTopic.isEmpty()) {
            return "Shed v" + version + "\n\n" +
                   "## Jump to a line and search\n" +
                   "Use this page as a quick reference for Vim motions and Shed commands. In Vim's Normal mode, type 45gg to go to line 45. Open a forward search with /, type TODO, and press Enter. Use n for the next match and N for the previous one.\n" +
                   "```\n45gg\n/TODO  then Enter\nn / N\n```\n\n" +
                   "NORMAL MODE\n" +
                   "  h/j/k/l        Move left/down/up/right\n" +
                   "  w/b/e          Move by word\n" +
                   "  W/B/E ge/gE    WORD and backward-end motions\n" +
                   "  f/F/t/T ; ,    Find/till-char and repeat\n" +
                   "  0/^/$ g0/g$ g_ Line start/indent/end variants\n" +
                   "  gg/G 50%       File start/end and percent jump\n" +
                   "  { } ( ) H M L  Paragraph, sentence, screen motions\n" +
                   "  zt/zz/zb       Scroll current line to top/center/bottom\n" +
                   "  i/a/A/I/o/O    Insert variants\n" +
                   "  v/V/R          Visual/visual-line/replace\n" +
                   "  yy/dd/cc       Yank/delete/change line\n" +
                   "  dw/cw diw ci\"  Motion and text-object operators\n" +
                   "  D/C/Y r{char}  End-of-line yank/delete/change and replace-char\n" +
                   "  >>/<</==       Indent/dedent/auto-indent line\n" +
                   "  J/gJ           Join lines with/without space\n" +
                   "  cs/ds/ys       Surround change/delete/add\n" +
                   "  q{a-z}/q{A-Z} @a @@  Macro record, append, and playback\n" +
                   "  m{a-z}         Set mark\n" +
                   "  '{a-z}/`{a-z}  Jump to mark\n" +
                   "  Ctrl-o/Ctrl-i  Jump back/forward\n" +
                   "  g;/g,          Previous/next change\n" +
                   "  \"ap \"+p      Register-targeted edit and paste\n" +
                   "  p/P            Paste after/before\n" +
                   "  u/Ctrl-r       Undo/redo\n" +
                   "  /pattern       Search forward\n" +
                   "  ?pattern       Search backward\n" +
                   "  n/N            Next/previous match\n" +
                   "  * / #          Search word under cursor\n" +
                   "  .              Repeat last command\n\n" +
                   "PLAIN PROFILE\n" +
                   "  keymap.profile=plain keeps native text input active and bypasses Vim modes.\n" +
                   "  keymap.profile=emacs enables fixed Emacs chords without Vim modes.\n" +
                   "  F1 opens Help; :help plain/:help emacs shows profile shortcuts.\n\n" +
                   "COMMANDS\n" +
                   "  :w [file]      Write current buffer\n" +
                   "  :q / :q!       Close active editor window\n" +
                   "  :wq / :x       Write, then close active editor window\n" +
                   "  :qa / :wqa     Quit all editor windows\n" +
                   "  :e file        Edit file\n" +
                   "  :bn / :bp      Next/previous buffer\n" +
                   "  :bd            Delete buffer\n" +
                   "  :recent        Search and reopen recent files\n" +
                   "  :recover       Review deferred crash recovery snapshots\n" +
                   "  :back/:forward Navigate locations across open documents\n" +
                   "  :findinfiles   Find text across workspace files\n" +
                   "  :settings      Open user settings file\n" +
                   "  :config save   Persist current runtime config to ~/.shed/config.toml\n" +
                   "  :config heal   Persist reviewed deterministic config repairs\n" +
                   "  :config status Show config load/recovery details\n" +
                   "  :config inspector Open typed settings inspector\n" +
                   "  :log           Open command log file\n" +
                   "  :session ...   Session save/load/list\n" +
                   "  :workspace ... Workspace profiles or index status/controls\n" +
                   "  :agent api ... Local workspace API start [propose]/status/stop\n" +
                   "  :clean         Remove Shed data files\n" +
                   "  :version       Show local version and support metadata\n" +
                   "  :drop cmd      Run async command with current file path\n" +
                   "  :task ...      Run/save project tasks with quickfix integration\n" +
                   "  :open [target] Open a file chooser or a workspace folder\n" +
                   "  :files         File finder\n" +
                   "  :folder        Folder finder\n" +
                   "  :tree [path]   Toggle/open file tree pane\n" +
                   "  :tree refresh  Refresh tree pane from root\n" +
                   "  :tree reveal   Reveal current file in tree root\n" +
                   "  :tree new p    Create file at path p\n" +
                   "  :tree mkdir p  Create directory at path p\n" +
                   "  :tree rename a b Rename path a -> b\n" +
                   "  :tree rm p     Delete file/empty directory\n" +
                   "  :buffers       Buffer finder\n" +
                   "  :grep text     Grep finder\n" +
                   "  :projectreplace ... Preview/apply selected project replacements\n" +
                   "  :copen         Open quickfix list\n" +
                   "  :cnext/:cprev  Next/previous quickfix entry\n" +
                   "  :cc [n]        Jump to quickfix entry\n" +
                   "  :lsp ...       LSP commands (def/type/hierarchies/refs/rename/actions)\n" +
                   "  :format        Format using current file-type policy\n" +
                   "  :formatter     Edit current file-type formatter policy\n" +
                   "  :lsp status    Show running LSP servers\n" +
                   "  :lsp servers   List all configured + builtin LSP servers\n" +
                   "  :lsp manage    Open managed Language Services\n" +
                   "  :lsp restart   Restart LSP server for current file type\n" +
                   "  :diagnostics   Push diagnostics into quickfix\n" +
                   "  :dnext/:dprev  Jump next/prev diagnostic\n" +
                   "  :symbols [q]   Symbol picker (class/function/heading)\n" +
                   "  :git ...       Git status/diff/log/add/commit; workbench, conflicts, and history UI\n" +
                   "  :github ...    Local capability, consent, or consent-gated PR discovery\n" +
                   "  :update ...    Consent-gated signed update metadata controls\n" +
                   "  :s/:vs         Split below/right\n" +
                   "  Ctrl-w s/v/c   Split/vertical-split/close window\n" +
                   "  Ctrl-w h/j/k/l Move window focus\n" +
                   "  :registers     Show registers\n" +
                   "  :yankring      Pick from yank/delete history and paste\n" +
                   "  :marks         Show marks\n" +
                   "  :themes        Browse and apply built-in themes\n" +
                   "  :zen           Toggle Goyo layout with Limelight\n" +
                   "  :goyo          Toggle Goyo layout\n" +
                   "  :limelight     Toggle paragraph focus dimming\n" +
                   "  :reload        Reload ~/.shed/config.toml now\n" +
                   "  :config heal   Persist reviewed deterministic config repairs\n" +
                   "  :config status Show config load/recovery details\n" +
                   "  :config reference Open generated typed settings reference\n" +
                   "  :help settings  Open the settings help page and reference link\n" +
                   "  :normal keys   Replay normal keys\n" +
                   "  :!cmd          Run shell command (async)\n" +
                   "  :set nu        Enable line numbers\n" +
                   "  :set theme=x   Switch color theme\n" +
                   "  :set k=v       Set any config key in-memory\n" +
                   "  :set! k=v      Set and persist key to ~/.shed/config.toml\n" +
                   "  :keymap        Open searchable keymap inspector\n" +
                   "  :keymap list   Show effective bindings and precedence\n" +
                   "  :45            Go to line 45\n" +
                   "  :1,5d          Delete a line range\n" +
                   "  :s/a/b         Substitute current line\n" +
                   "  :1,5s/a/b/g    Substitute a range\n" +
                   "  :%s/a/b/g      Substitute whole buffer\n\n" +
                   "SETTINGS KEYS\n" +
                   "  project override file: .shed.toml (nearest parent)\n" +
                   "  project.config.allow.unsafe=false limits local overrides to UI/editor keys\n" +
                   "  tree.delete.protect.critical=true blocks deleting /, home, and cwd via :tree rm\n" +
                   "  ui.whichkey.hints=true shows prefix-key hints (g/z/Ctrl-w/...)\n" +
                   "  first-open trust prompts gate local .shed.toml per project\n" +
                   "  \"command.alias.<name>\" = \"<builtin>\"\n" +
                   "  \"keybind.<mode>.<lhs>\" = \"<rhs>\"\n" +
                   "  modes: normal/insert/visual/visual_line/replace/command/search/global\n" +
                   "  tokens: <esc> <enter> <tab> <space> <bs> <del> <up>/<down>/<left>/<right> <c-x>\n\n" +
                   "F1 opens the searchable Help window.\n";
        }

        switch (normalizedTopic) {
            case "agent":
                return "Help: AI assistance\n\n"
                    + "The command palette exposes AI: Complete, Edit Selection, Ask/Search and Run Task.\n"
                    + ":agent chat opens an ongoing local CLI conversation (also View > Agent Chat).\n"
                    + "Choose Codex, Claude Code or OpenCode, send a message, then approve control. Shed supplies visualization instructions every turn.\n"
                    + "Enter sends; Shift+Enter inserts a newline. Stop returns editor control; New chat starts a separate native conversation.\n"
                    + "The following reviewed ACP actions remain under Advanced.\n"
                    + ":agent complete requests inline ghost text; Tab accepts and Escape dismisses.\n"
                    + "Configure agent.opencode.model (or your OpenCode default), authenticate OpenCode, and set ai.completion.enabled=true.\n"
                    + "Completion is opt-in and independent of the agent connection. Existing completion and keymap bindings take priority.\n"
                    + ":agent edit captures selected code. Describe the change, then review the proposed replacement.\n"
                    + ":agent ask answers project questions; choose a returned code location to navigate.\n"
                    + ":agent run proposes changes across files. Cancel turn stops preparation or a running action.\n"
                    + "Install and sign in to OpenCode separately, choose opencode, then Connect. Nothing starts automatically.\n"
                    + "The OpenCode preset reads/searches and returns changes for human review; it does not execute shell commands.\n"
                    + "Incoming activity never takes focus or applies changes. :agent proposals opens Review changes.\n\n"
                    + "Advanced workspace API\n"
                    + ":agent api start enables read-only access to the selected workspace, including unsaved editor buffers.\n"
                    + ":agent api start propose additionally allows durable proposals; it never grants permission to apply them.\n"
                    + ":agent api start status enables only authenticated application status, without workspace or source access.\n"
                    + ":agent api start metadata explicitly grants bounded source-editor metadata for the selected project; no text or paths. Stop before changing grants.\n"
                    + ":agent api start navigation separately grants checked caret, selection and reveal in the active source pane in Insert mode; file opening is unavailable.\n"
                    + ":agent api status shows the private connection descriptor path; :agent api stop revokes its clients.\n"
                    + "Starting the workspace API does not launch an agent process or provider connection.\n"
                    + "From a terminal: shed --workspace-api --root <folder> --connect <descriptor> --stdio\n"
                    + "For metadata: shed --workspace-api --metadata --connect <descriptor> --credential <key-file>\n"
                    + "For navigation context: shed --workspace-api --navigate --connect <descriptor> --credential <key-file>; add --request '<JSON>' for a checked operation.\n"
                    + "Use --request '<JSON>' for a single request. Both CLI modes stay headless.\n"
                    + "Start with workspace/info, then documents/list or documents/read using the returned workspaceId.\n"
                    + "Legacy descriptors contain bearer credentials. Status/metadata use separate private credential files. Keep both owner-only, outside workspaces.\n"
                    + "proposals/list and proposals/read inspect persisted reviews. Proposal mode adds propose/revise/reject.\n"
                    + "In Agents, select a proposal and review every document. Edit text or select hunks, then Save review.\n"
                    + "Apply proposal accepts all saved selections. Open buffers stay unsaved; closed files are written.\n"
                    + "Rebase for review preserves disjoint human edits; Undo proposal refuses overlapping later edits.\n"
                    + "For interrupted operations, Inspect recovery compares recorded and current contents.\n"
                    + "Record verified outcome updates history only when the inspected evidence is still exact. Mixed or missing results need further recovery.\n"
                    + "Restore pre-operation restores intact recorded snapshots after an interrupted apply or undo; changed contents remain conflicts.\n"
                    + "The workspace API includes file/text search; ACP sessions use the separate Assistant connection.\n";
            case "keymap":
            case "keymaps":
                return """
                    Help: keymaps

                    The keyboard profile changes how keys work in the editor. Choose Keyboard profile in Settings. The Keyboard Shortcuts dialog shows bindings for the active profile and your saved overrides.

                    ## Find a shortcut
                    Open File → Keyboard Shortcuts and search for find. In Vim, expand Vim mode dispatcher to browse built-in keys by mode. The same search works in the command prompt.
                    ```
                    :keymap
                    :keymap list find
                    ```

                    ## Profiles
                    plain  Use familiar desktop shortcuts and type directly
                    vim  Use Normal, Insert, Visual, and other Vim modes
                    emacs  Use Emacs navigation and Ctrl+X chords

                    ## Manage overrides
                    :keymap set <scope> <lhs>=<rhs>  Save a validated override
                    :keymap reset <scope> <lhs>  Remove a saved override

                    A Vim mode-specific shortcut takes priority over a Vim-wide shortcut in that mode. Profile shortcuts take priority over global fallbacks.
                    """;
            case "plain":
                return "Help: Plain keymap\n\n"
                    + "Plain is the default profile; set keymap.profile=plain to restore it.\n"
                    + "Text input, arrows, selection, clipboard, and Select All use native text bindings.\n"
                    + "## Open a file at a line\n"
                    + "Use Ctrl/Cmd+P to open Find File. Enter a file path and line number, then press Enter. Replace the filename below with a file in your workspace.\n"
                    + "```\nCtrl/Cmd+P\nsrc/Main.java:42\nEnter\n```\n\n"
                    + "## Everyday shortcuts\n"
                    + "Ctrl/Cmd-N       New document\n"
                    + "Ctrl/Cmd-O       Open file dialog\n"
                    + "Ctrl/Cmd-P       Quick open file (supports file:line:column)\n"
                    + "Ctrl/Cmd-S       Save (asks for a path on a new document)\n"
                    + "Ctrl/Cmd-Shift-S  Save As\n"
                    + "Ctrl/Cmd-F       Find; F3 / Shift-F3 repeat forward/backward\n"
                    + "Ctrl/Cmd-Shift-F  Find text across workspace files\n"
                    + "Ctrl-minus / Ctrl-Shift-minus  Go Back / Forward (also Alt-Left/Right on Windows/Linux)\n"
                    + "Ctrl+H / Cmd+Alt+F  Open Replace on Linux/Windows / macOS\n"
                    + "Ctrl+G           Go to line on Linux/Windows\n"
                    + "Ctrl/Cmd-R       Document symbols; Shift-R searches workspace symbols\n"
                    + "Ctrl/Cmd-Z       Undo; Ctrl/Cmd-Shift-Z or Ctrl/Cmd-Y redo\n"
                    + "Ctrl/Cmd-PageDown/Up  Next or previous buffer\n"
                    + "Ctrl/Cmd-Shift-P  Command palette\n"
                    + "Ctrl/Cmd-D       Add next matching selection\n"
                    + "Alt-Up/Down     Add cursor above/below; arrows move all cursors\n"
                    + "Esc             Clear extra selections\n"
                    + "Ctrl/Cmd-B       Buffer picker\n"
                    + "Ctrl/Cmd-W       Close active split\n"
                    + "Ctrl/Cmd-Q       Quit (prompts for unsaved changes)\n"
                    + "F1               Open Help\n\n"
                    + "Plain bypasses Vim mode handling and keybind.<mode> remaps.\n";
            case "emacs":
                return "Help: Emacs keymap\n\n"
                    + "Set keymap.profile=emacs in config.toml or with :set keymap.profile=emacs.\n"
                    + "## Open, edit, and save\n"
                    + "Press the keys in each chord in sequence. Ctrl+X starts the chord. Ctrl+F then opens the file finder. After editing, Ctrl+X followed by Ctrl+S saves the buffer. C means Ctrl and M means Alt in the reference below.\n"
                    + "```\nC-x C-f    Find file\nC-x C-s    Save file\n```\n\n"
                    + "## Navigation and editing\n"
                    + "C-f/C-b/C-n/C-p     Character and line navigation\n"
                    + "C-a/C-e, M-f/M-b    Line and word navigation\n"
                    + "C-v/M-v, M-</M->    Page and file navigation\n"
                    + "C-d/C-k/C-w/M-w/C-y Delete, kill, copy, and yank\n"
                    + "C-x C-s/C-f/C-b/C-c Save, find file, buffers, quit\n"
                    + "C-x b/k             Buffers or kill current buffer\n"
                    + "M-x                 Command palette\n"
                    + "C-g                 Cancel a pending C-x chord\n"
                    + "C-h or F1           Open Help\n\n"
                    + "C-x accepts one next key; unsupported chords are ignored. Emacs bypasses Vim mode handling and keybind.<mode> remaps.\n";
            case "windows":
            case "split":
            case "vsplit":
                return """
                    Help: windows

                    Use a split to keep a second file or a different place in the same file visible. Each pane keeps its own caret and scroll position.

                    ## Put two files side by side
                    Open a file, choose View → Editor Panes → Split side by side, then use Find File in the new pane. Click either pane to focus it. In Vim, Ctrl+w followed by h or l moves focus left or right.
                    ```
                    :vsplit     Open the pane on the right
                    :files      Choose a file for that pane
                    Ctrl+w h    Focus the left pane
                    ```

                    ## Split shortcuts
                    :s / :split / :sp  Split above and below
                    :vs / :vsplit / :vsp  Split side by side
                    :close  Close the active split when multiple panes are open
                    :window next / previous  Cycle through panes
                    :window grow / shrink [percent]  Resize the active pane
                    Ctrl+w s / v / c  Split below, split right, or close the pane
                    Ctrl+w h / j / k / l  Focus a pane by direction
                    Ctrl+w w / Ctrl+w =  Cycle focus or balance pane sizes
                    """;
            case "registers":
            case "reg":
                return """
                    Help: registers

                    Registers are named slots for text. Prefix a yank, delete, change, or paste with a double quote and a register name.

                    ## Keep a line for later
                    In Normal mode, yank the current line into register a. Move the cursor to the destination, then paste from a.
                    ```
                    "ayy
                    "ap
                    ```

                    ## Register reference
                    a–z  Store text in a named register
                    A–Z  Append to the corresponding named register
                    "  Use the unnamed register
                    0  Read the most recent yank
                    + / *  Use the clipboard
                    _  Discard deleted text
                    % / : / .  Read the current file, last command, or last inserted text
                    :registers  Show current register contents in a separate buffer
                    """;
            case "macros":
            case "macro":
                return """
                    Help: macros

                    Record one edit and replay it where the same sequence makes sense. A macro includes cursor movement and any text typed in Insert mode.

                    ## Try it on two lines
                    In Normal mode, start on the first of two lines that need a semicolon. Press qa, then A to append a semicolon at the end of the line. Press Escape, move down with j, and press q to finish recording. Use @a to repeat the edit on the next line.
                    ```
                    qa  A;  Esc  j  q
                    @a
                    ```

                    ## Macro shortcuts
                    q{a-z}  Record into a named register
                    q{A-Z}  Append to a recorded macro
                    q  Stop recording
                    [count]@{register}  Replay a macro, with an optional count
                    @@  Replay the last executed macro

                    Macro playback has a recursion limit.
                    """;
            case "textobjects":
            case "text-objects":
            case "objects":
                return """
                    Help: text objects

                    In Vim's Normal mode, combine an action with a text object. The action says what to do. The object says which text it applies to, even when the cursor is in the middle of that text.

                    ## Change a quoted value
                    Put the cursor anywhere inside "old title". Press ci" to clear the text between the quotes and enter Insert mode. Type the new title, then press Escape.
                    ```
                    Before  name = "old title"
                    After   name = "new title"
                    ```

                    ## Inside and around
                    Use i for the inside of an object and a for the object plus its delimiters or surrounding whitespace. For example, yi( copies the contents of parentheses, while ya( copies the parentheses too.

                    ## Common combinations
                    diw  Delete the word under the cursor
                    ci"  Change the text inside double quotes
                    ya(  Copy the contents and surrounding parentheses
                    dap  Delete the surrounding paragraph

                    ## Supported objects
                    w / W  Word or whitespace-delimited WORD
                    p / s  Paragraph or sentence
                    " / ' / `  Quoted text
                    () / [] / {} / <>  Bracketed text
                    """;
            case "surround":
                return """
                    Help: surround

                    In Vim's Normal mode, place the cursor inside the text whose quotes or brackets you want to change. Shed edits the delimiters and leaves the text between them in place.

                    ## Replace double quotes with single quotes
                    Press cs, then the old delimiter (") and the new delimiter (').
                    ```
                    Before  "label"
                    After   'label'
                    ```

                    ## Surround shortcuts
                    cs{old}{new}  Change an existing pair
                    ds)  Remove surrounding parentheses
                    ysw]  Put square brackets around the current word
                    S{delimiter}  Surround the selection in Visual mode
                    """;
            case "lsp":
            case "completion":
                return "Help: LSP\n\n"
                    + "## Find where a symbol is defined\n"
                    + "Open a source file and put the cursor on a symbol. Use :lsp status to confirm its language server is running, then :lsp definition to jump to the declaration. If the server is missing, open Language Services from the View menu to see available options.\n\n"
                    + "```\n:lsp status\n:lsp definition\n```\n\n"
                    + "USAGE\n"
                    + "  Ctrl-n (insert)  async completion; Tab/Enter applies, Escape cancels\n"
                    + "                    selected LSP items show detail and documentation\n"
                    + "                    stale responses are ignored\n"
                    + "  Tab/Shift-Tab     move through unchanged LSP snippet placeholders\n"
                    + "  ( or , (insert)  async signature help; the next edit cancels it\n"
                    + "  :lsp definition  go to definition\n"
                    + "  :lsp type definition  go to type definition\n"
                    + "  :lsp implementation  go to implementation; multiple results open a location picker\n"
                    + "  :lsp highlights [clear]  highlight server-reported symbol occurrences\n"
                    + "  :lsp calls incoming|outgoing  searchable lazy call hierarchy\n"
                    + "  :lsp typehierarchy supertypes|subtypes  searchable lazy type hierarchy\n"
                    + "  :lsp hover       show hover info\n"
                    + "  :lsp references  pick from references; quickfix follows the list\n"
                    + "  :lsp rename X    preview rename edits for symbol -> X\n"
                    + "  :lsp renameapply apply pending rename preview\n"
                    + "  :lsp renamecancel discard pending rename preview\n"
                    + "  :lsp codeaction  show diagnostic-anchored code actions\n"
                    + "  :diagnostics     push diagnostics to quickfix\n"
                    + "  :dnext/:dprev    jump through diagnostics\n"
                    + "  :coverage import <report>  import local coverage\n\n"
                    + "MANAGEMENT\n"
                    + "  :lsp status      show running servers and errors\n"
                    + "  :lsp servers     list configured (config.toml) + builtin servers\n"
                    + "  :lsp manage      open managed Language Services; installs require approval\n"
                    + "  :lsp manage manual <ext>  show config.toml user-managed alternative\n"
                    + "  :lsp restart [ext] restart server (default: current buffer ext)\n"
                    + "  :lsp stop [ext]  stop a server\n"
                    + "  :lsp log         show LSP error log\n\n"
                    + "  :format          format using LSP or configured external formatter\n"
                    + "  :formatter       edit current file-type formatter policy\n\n"
                    + "CONFIGURATION\n"
                    + "  \"lsp.<ext>.command\" = \"<binary>\"   server command in ~/.shed/config.toml\n"
                    + "  \"lsp.<ext>.args\" = \"<flags>\"       server arguments\n"
                    + "  Builtin servers: rs py js jsx ts tsx go c cpp h hpp\n";
            case "symbols":
            case "symbol":
            case "sym":
                return """
                    Help: symbols

                    The symbol picker lists declarations or headings in the current file. It uses language-server symbols when available, with local outlines for supported files.

                    ## Jump to a declaration
                    Open a file and use Document Symbols from Navigate. In the command prompt, add part of a name to start with a filtered picker. Replace parse with part of a symbol in your file, then select a result and press Enter.
                    ```
                    :symbols
                    :symbols parse
                    ```

                    ## Symbols and location
                    :symbols <query>  Fuzzy-filter the current file's symbols
                    Enter  Jump to the selected symbol
                    Status bar  Show the current symbol when one is available
                    """;
            case "task":
            case "tasks":
                return """
                    Help: tasks

                    Store repeatable build and test commands in the workspace's .shedtasks file. Run a task explicitly to see its output. When a configured problem matcher finds file and line information, use Quickfix to jump to those locations.

                    ## Check the test plan before running it
                    List available tasks and preview the test task's execution plan. If your workspace uses another name, substitute it for test in the last two commands.
                    ```
                    :task list
                    :task dry-run test
                    :task run test
                    ```

                    ## Task commands
                    :task add <name> <command>  Save a task
                    :task remove <name>  Remove a saved task
                    :task <name> / :task run <name>  Run a task in the background
                    :task remote <connection-id> <name>  Run a task in a connected workspace
                    :task container <name>  Run a task in the active Dev Container
                    :copen  Open Quickfix when output has matched locations

                    Shed recognizes build and test as fallback task names for supported project types.
                    """;
            case "compose":
            case "docker-compose":
                return """
                    Help: Docker Compose

                    Use Compose commands when your workspace defines a group of services. Shed looks for a standard Compose file at the workspace root and uses the Docker Compose CLI you installed.

                    ## Inspect a service
                    Start with :compose status to see which local file Shed found. Then list the services, view their containers, or read recent logs. Replace web with a service from your own Compose file.
                    ```
                    :compose status
                    :compose services
                    :compose ps
                    :compose logs web
                    ```

                    ## Work with a service
                    :compose up [service...]  Start one or more services
                    :compose build [service...]  Build service images
                    :compose exec <service> <command...>  Run a command with direct arguments
                    :compose terminal <service>  Open an interactive service shell
                    :compose redeploy <service>  Build and recreate one service
                    :compose down  Stop the stack without requesting volume or image deletion
                    """;
            case "docker":
            case "containers":
                return """
                    Help: Docker containers

                    Open the Docker Workbench to browse containers, images, volumes, and networks through your installed Docker CLI. Select a container to inspect its details, read its output, or manage its lifecycle.

                    ## Find out why a container exited
                    Open the Workbench with :docker, choose a container, then use Inspect for its state and Logs for recent output. To do the same from the command prompt, list containers first and replace web with a name or ID from the list.
                    ```
                    :docker list
                    :docker inspect web
                    :docker logs web 50
                    ```

                    ## Commands
                    :docker ui / :docker workbench  Open the Docker Workbench
                    :docker start <container>  Start the selected container
                    :docker stop <container>  Stop the selected container
                    :docker restart <container>  Restart the selected container
                    :docker exec <container> <command...>  Run a command in a running container
                    :docker terminal <container>  Open an interactive session in a running container
                    :docker open <container> <absolute-path>  Create a local mirror of a container directory
                    """;
            case "container":
            case "devcontainer":
                return """
                    Help: Dev Container

                    If the active workspace defines a Dev Container, Shed can use your installed Dev Container CLI to start it and run tools inside it.

                    ## Work inside the container
                    Start the workspace container, connect Shed to it for this application session, then open a terminal there. New terminals and tasks follow the connected container.
                    ```
                    :container up
                    :container connect
                    :container terminal
                    ```

                    ## Commands
                    :container build  Build the development image
                    :container lifecycle  Run the workspace's configured lifecycle command
                    :container exec <command...>  Run a command in the development container
                    :container stop / :container down  Stop or tear down the workspace container
                    """;
            case "remote":
            case "remotes":
                return """
                    Help: remote workspaces

                    Built-in providers let you open workspaces over Git, SSH, Docker, or WSL. With SSH, you edit a local mirror. Pull to bring in changes and push when you are ready to send your edits back.

                    ## Open an SSH workspace
                    Replace the user, host, and absolute path with a workspace you can access over SSH. After Shed opens the mirror, use the connection ID shown by Shed for subsequent commands.
                    ```
                    :remote open ssh://user@host/work/project
                    :remote pull <id>
                    ```

                    ## Connection commands
                    :remote providers  List built-in providers
                    :remote reconnect <id>  Reopen the same connection
                    :remote push <id>  Send local mirror changes
                    :remote bootstrap <ssh-uri>  Create the remote workspace directory
                    :remote sync start <id> [seconds]  Opt in to scheduled pulls for this session
                    :remote sync stop <id>  Stop scheduled pulls
                    :remote exec <id> <command...>  Run an explicit background command
                    :remote use <id>  Route new terminals and tasks to this workspace
                    """;
            case "database":
            case "db":
                return """
                    Help: PostgreSQL

                    Shed uses your installed psql client. Set up the connection using your usual PostgreSQL environment, service, or credentials. Shed does not store connection strings or passwords.

                    ## Check the connection setup
                    :database status shows local configuration without connecting. Use a read-only query to test the connection.
                    ```
                    :database status
                    :database query "SELECT 1;"
                    ```

                    ## Commands
                    :database tables  List tables through psql
                    :database query <quoted-sql>  Run SQL in a background job
                    :database file <workspace-relative.sql>  Run a workspace SQL file
                    :database terminal  Open an interactive psql session
                    """;
            case "git":
                return """
                    Help: git

                    Open Source Control from View to browse changes. You can also use Git commands from Shed's prompt to inspect the repository containing the active file.

                    ## Review changes before staging
                    Check which files changed, inspect the working-tree diff, then compare it with any changes already staged for your next commit.
                    ```
                    :git status
                    :git diff
                    :git diff --cached
                    ```

                    ## Git commands
                    :git log [count]  Inspect recent commits
                    :git branch  List branches
                    :git add / stage <paths...>  Stage selected files
                    :git restore / unstage <paths...>  Remove selected paths from staging
                    :git checkout <arg> / switch <branch>  Check out a revision or switch branches
                    :git commit <message>  Commit staged changes
                    :git amend <message|--no-edit>  Amend the last commit
                    :git permalink [line|start-end]  Show a revision-specific link for the current file

                    Permalinks support GitHub, GitLab, and Bitbucket. GitHub and GitLab also support line ranges.
                    """;
            case "update":
            case "updates":
                return """
                    Help: update checks

                    Update checks start disabled. A check needs consent, a configured metadata endpoint, and a trusted signing key. Shed can verify the published information and open the installer link in your browser for manual installation.

                    ## See your update status
                    Start with the local status command. It shows consent, configuration, and the latest result without contacting the update server.
                    ```
                    :update status
                    ```

                    ## Update commands
                    :update consent  Review and confirm opt-in
                    :update check  Check signed metadata in the background when opted in
                    :update open  Open a verified installer link in the browser
                    :update disable  Revoke consent and cancel the tracked check
                    """;
            case "tree":
                return """
                    Help: tree

                    Use the Explorer button to browse your workspace alongside the editor. The chevron beside a folder expands or collapses it. Double-click a file to open it.

                    ## Browse from the current file
                    With a file open, use reveal to open its directory in Explorer. Refresh that root if files changed outside Shed.
                    ```
                    :tree reveal
                    :tree refresh
                    ```

                    ## Explorer shortcuts
                    Up / Down or k / j  Move between rows
                    Left / Right  Collapse or expand a folder
                    Enter / o  Open the selected file
                    :tree [path]  Toggle Explorer or open a specific root
                    :tree new / mkdir / rename / rm  Run a file operation from the command prompt

                    The tree.delete.protect.critical setting guards the root, home, and working directory against deletion.
                    """;
            case "session":
            case "sessions":
                return """
                    Help: sessions

                    A saved session records your open files so you can return to them later. Save your file edits separately. Workspace profiles can also save project-specific UI settings.

                    ## Return to a set of open files
                    Open the files for a review, save the session as review, then select that name when you want to return to it.
                    ```
                    :session save review
                    :session list
                    :session load review
                    ```

                    ## Sessions and workspace index
                    :session load! [name]  Force a session load when buffers are modified
                    :workspace save / load / list  Manage named workspace profiles
                    :workspace index status  Inspect workspace-index status and cost
                    :workspace index enable / disable  Change the persistent-index preference
                    :workspace index benchmark  Measure a workspace-index build

                    Search Settings for session.restore.on.start, session.autoload, or session.dir to configure startup restore and session storage.
                    """;
            case "perf":
            case "performance":
                return """
                    Help: local performance diagnostics

                    The performance dashboard shows local timings, heap observations, and workspace-index benchmark status. Use measurements from the same workspace and machine to compare runs.

                    ## Investigate a slow workspace
                    Open the dashboard and read the recent diagnostic log. With the workspace open, run the index benchmark separately if you want to measure index cost.
                    ```
                    :perf
                    :perf diagnostics
                    :perf benchmark
                    ```

                    ## What each command shows
                    :perf status  Show timing and benchmark status
                    :perf diagnostics / :perf log  Read the latest diagnostic entries
                    :perf benchmark  Run a cancellable local workspace-index measurement
                    """;
            case "keybind":
            case "keybinding":
            case "keybindings":
                return """
                    Help: keybindings

                    Open File → Keyboard Shortcuts to record a key, choose an action, and save an overlay. Use the active profile as the scope, or choose a Vim mode when the shortcut should apply only in that mode.

                    ## Give Find in Files a shortcut
                    In the Plain profile, choose the Plain scope, record F4, select Find in Files, and save. Here is the equivalent entry in your user config file.
                    ```
                    "keybind.plain.<f4>" = "action:find-in-files"
                    ```

                    ## Mapping options
                    action:<name>  Run an editor action
                    command:<Ex command>  Run a Shed command
                    nop / <nop>  Disable the key in this scope
                    Reset Selected  Remove the selected overlay in Keyboard Shortcuts

                    Mod means Cmd on macOS and Ctrl elsewhere. Vim mode mappings can also use raw characters and tokens such as <esc>, <enter>, and <c-w>. Use the global scope for a shared fallback.
                    """;
            case "commands":
            case "alias":
            case "aliases":
                return """
                    Help: command aliases

                    Aliases give built-in commands a name you prefer. Shed uses the alias both when running commands and when completing them in the prompt.

                    ## Add a short name for Find File
                    Open your user TOML and add the following line. Save the file, then enter :ff to open the file picker.
                    ```
                    "command.alias.ff" = "files"
                    ```

                    ## Alias format
                    command.alias.<name>  The name you type in the Shed prompt
                    <builtin>  The built-in command name, without a leading colon
                    """;
            default:
                return "Shed help: " + topic + "\n\n"
                    + "No dedicated topic entry exists yet for this help topic.\n"
                    + "Use :help reference for the full command reference.\n";
        }
    }
}
