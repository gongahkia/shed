# `Shed` Keybinds

### User overlays

Use `keybind.<scope>.<lhs>` in TOML or `:keymap` for a searchable GUI. In the Vim profile, a scope-specific overlay wins over `global`; Plain and Emacs retain their fixed bindings. `:keymap reset <scope> <lhs>` removes the persisted overlay.

### Plain profile

The default `keymap.profile = "plain"` provides non-modal editing. Plain bypasses Vim mode handling and `keybind.<mode>.*` remaps. Typing, arrows, Home/End, selection with Shift, clipboard shortcuts, and Select All use native text bindings. `Ctrl` applies on Linux/Windows and `Cmd` on macOS.

| Key-binds | Function |
| :---: | :---: |
| `Ctrl`/`Cmd` + `N` | New untitled document |
| `Ctrl`/`Cmd` + `O` | Open file dialog |
| `Ctrl`/`Cmd` + `Shift` + `O` | Open folder dialog (all keymap profiles) |
| `Ctrl`/`Cmd` + `,` | Open settings (all keymap profiles) |
| `Ctrl`/`Cmd` + `P` | Quick open file |
| `Ctrl`/`Cmd` + `S` | Save; prompt for a path on an untitled document |
| `Ctrl`/`Cmd` + `Shift` + `S` | Save As |
| `Ctrl`/`Cmd` + `F` | Open the Find palette with a live match count |
| `Ctrl`/`Cmd` + `Shift` + `F` | Find text across workspace files |
| `F3` / `Shift` + `F3` | Next / previous match; on macOS also `Cmd` + `G` / `Cmd` + `Shift` + `G` |
| `Ctrl` + `H` (Linux/Windows), `Cmd` + `Alt` + `F` (macOS) | Open inline Replace bar with preview and match count |
| `Ctrl` + `G` (Linux/Windows) | Open inline Go to Line bar |
| `Ctrl`/`Cmd` + `R` | Document symbols |
| `Ctrl`/`Cmd` + `Shift` + `R` | Search workspace symbols |
| `Ctrl`/`Cmd` + `Z` | Undo |
| `Ctrl`/`Cmd` + `Shift` + `Z` or `Ctrl`/`Cmd` + `Y` | Redo |
| `Ctrl`/`Cmd` + `Page Down` / `Ctrl`/`Cmd` + `Page Up` | Next / previous buffer |
| `Alt` + `Left` / `Right` (Linux/Windows), `Ctrl` + `-` / `Ctrl` + `Shift` + `-` (macOS) | Go Back / Go Forward across open documents |
| `Ctrl`/`Cmd` + `Shift` + `P` | Command palette |
| `Ctrl`/`Cmd` + `D` | Add next matching selection |
| `Alt` + `Up` / `Alt` + `Down` | Add cursor above / below |
| `Esc` | Clear extra selections |
| Arrow keys with extra selections | Move all active cursors |
| `Ctrl`/`Cmd` + `B` | Buffer picker |
| Command palette: Split Below / Split Right | Split editor |
| `Ctrl`/`Cmd` + `W` | Close active split |
| `Ctrl`/`Cmd` + `Q` | Quit; prompt for unsaved changes |
| `F1` | Plain-keymap help |

The Find palette and inline Replace bar accept Enter for the next match, Shift+Enter for the previous match, and Escape to close. Replace All shows the number of matches before applying the edit. The editor shows file position as a percentage in the status bar and opens at its previously saved window size and position.

Switching ordinary text buffers preserves the caret, selection direction, and scroll position separately in each split. Explicit line/symbol jumps override the restored position. Large-file projections retain their existing bounded-view behavior.

Quick Open accepts `Main.java:42` and `Main.java:42:7`. `:42` targets the current file when it is in the picker. Line and column numbers are one-based; columns use UTF-16 offsets, clamp to the selected line, and never split a surrogate pair. Exact filenames containing a numeric colon suffix take precedence over location syntax. Recent project files appear first for an empty query; filename matches rank ahead of incidental directory matches. **File → Recent Files** and `:recent` open a searchable picker. A missing recent file reports an error instead of creating an empty document.

Picker Enter waits for the current filter result if matching is still running. Empty results keep the picker open. Arrow and Page Up/Down keys in the filter keep the selection visible; Enter from the result list opens the selected item, and Escape dismisses the picker from any focus position. Canceling a file picker leaves the current document intact.

**Find in Files** is also available in Edit, the command palette, and `:findinfiles`. It opens the persistent Search panel, seeded from a single-line selection. Match case, whole word, regex, include/exclude globs, cancellation and result-limit feedback are available there. `:grep <text>` remains available. Inline Find's **In Files** and Search's **Current File** transfer the matching options; **Replace…** transfers them to the preview/apply surface. See [Search workflows](SEARCH_WORKFLOWS.md).

**Go Back** and **Go Forward** are also in Navigate and the command palette, or available as `:back` / `:forward` in any profile. Vim retains `Ctrl+O` / `Ctrl+I`. History holds up to 100 origins, skips closed buffers, and does not retain closed documents in memory. A new jump after going back clears the forward branch. Large-file projections and terminal/preview surfaces are not recorded.

When a completion popup is open, press `F6` to focus its suggestion list for screen reader navigation. Use the arrow keys to choose a suggestion, Enter to insert it, or Escape to close the popup.

### Emacs profile

Set `keymap.profile = "emacs"` for fixed Emacs bindings. Emacs bypasses Vim mode handling and `keybind.<mode>.*` remaps. `C-x` accepts exactly one following key; unsupported chords and `C-g` cancel harmlessly.

| Key-binds | Function |
| :---: | :---: |
| `C-f` / `C-b` / `C-n` / `C-p` | Character and line navigation |
| `C-a` / `C-e` | Beginning/end of line |
| `M-f` / `M-b` | Word navigation |
| `C-v` / `M-v` / `M-<` / `M->` | Page/file navigation |
| `C-d` / `C-k` / `C-w` / `M-w` / `C-y` | Delete, kill, copy, yank |
| `C-x C-s` / `C-x C-f` / `C-x C-b` | Save, find file, buffer picker |
| `C-x b` / `C-x k` / `C-x C-c` | Buffer picker, kill buffer, quit |
| `M-x` | Command palette |
| `C-g` | Cancel pending `C-x` chord |
| `C-h` or `F1` | Emacs-keymap help |

### Mode Switching

| Key-binds | Function |
| :---: | :---: |
| `Ctrl`/`Cmd` + `Shift` + `P` | Command palette |
| `Cmd` + `D` | Horizontal split |
| `Cmd` + `Shift` + `D` | Vertical split |
| `Cmd` + `W` | Close active split |
| `i` | Enter `Insert` mode |
| `v` | Enter `Visual` mode |
| `R` | Enter `Replace` mode |
| `:` | Enter `Command` mode |
| `/` | Enter `Command` mode (search) |
| `ESC` | Return to `Normal` mode |

### `Normal` mode

#### Character Movement

| Key-binds | Function |
| :---: | :---: |
| `h` or `←` | Move one character left |
| `j` or `↓` | Move one line down |
| `k` or `↑` | Move one line up |
| `l` or `→` | Move one character right |

#### Counts and Macros

Prefix supported motions and operators with a positive count: `600j` moves down 600 lines, and `45gg` goes to line 45. `q{a-z}` records a macro, `q{A-Z}` appends to it, `q` stops recording, `[count]@{register}` replays it, and `@@` replays the last executed macro. Insert-mode keystrokes are recorded and replayed as text.

#### Word Movement

| Key-binds | Function |
| :---: | :---: |
| `w` | Move to start of next word |
| `b` | Move to start of previous word |
| `e` | Move to end of current/next word |

#### Line Movement

| Key-binds | Function |
| :---: | :---: |
| `0` | Move to start of line |
| `$` | Move to end of line |

#### File Movement

| Key-binds | Function |
| :---: | :---: |
| `gg` | Move to start of file |
| `G` | Move to end of file |
| `Ctrl+d` | Scroll half-page down |
| `Ctrl+u` | Scroll half-page up |

#### Copy (Yank)

| Key-binds | Function |
| :---: | :---: |
| `yy` | Yank (copy) entire line |

#### Delete

| Key-binds | Function |
| :---: | :---: |
| `dd` | Delete entire line |
| `dw` | Delete word forward |
| `D` | Delete to end of line |
| `x` | Delete character under cursor |

#### Change (Delete + Insert Mode)

| Key-binds | Function |
| :---: | :---: |
| `cc` | Change entire line |
| `cw` | Change word forward |
| `C` | Change to end of line |

#### Paste

| Key-binds | Function |
| :---: | :---: |
| `p` | Paste after cursor/line |
| `P` | Paste before cursor/line |

#### Undo/Redo

| Key-binds | Function |
| :---: | :---: |
| `u` | Undo last change |
| `Ctrl+r` | Redo undone change |

#### Search

| Key-binds | Function |
| :---: | :---: |
| `/pattern` | Search forward for pattern |
| `n` | Jump to next match |
| `N` | Jump to previous match |

#### Repeat

| Key-binds | Function |
| :---: | :---: |
| `.` | Repeat last command |

#### Vim multi-selection

Multi-selection is enabled by default; set ``multi.selection.enabled = false`` to disable it. In Vim mode, ``Ctrl+Shift+D`` adds the next matching selection, and ``Alt+J`` / ``Alt+K`` add a cursor below / above (``Shift`` reverses either direction). Insert text, ``Backspace``, and ``Delete`` apply to every active selection; ``Esc`` clears extras. The total includes the primary cursor and is capped by ``multi.selection.max.cursors``.

### `Insert` mode

| Key-binds | Function |
| :---: | :---: |
| `ESC` | Exit to `Normal` mode |
| `Ctrl-j` | Expand exact snippet trigger |
| `Ctrl-n` | Manually open user/LSP/open-buffer completion |
| `Tab` / `Shift-Tab` | Next / previous active snippet placeholder |
| Any text | Insert text at cursor |

### `Visual` mode

| Key-binds | Function |
| :---: | :---: |
| `h/j/k/l` | Navigate (same as Normal mode) |
| `w/b/e` | Word movement (same as Normal mode) |
| `0/$` | Line start/end (same as Normal mode) |
| `y` | Yank (copy) selection |
| `d` | Delete selection |
| `c` | Change selection (delete + Insert mode) |
| `ESC` | Exit to `Normal` mode |

### `Replace` mode

| Key-binds | Function |
| :---: | :---: |
| `ESC` | Exit to `Normal` mode |
| Any character | Overwrite character at cursor |

### `Command` mode

| Key-binds | Function |
| :---: | :---: |
| `Cmd`/`Ctrl` + `V` | Paste into the `:` prompt |
| `←` / `→` | Move the command-prompt block cursor |
| `Tab` | Insert the selected local path suggestion, when shown |

#### File Operations

| Key-binds | Function |
| :---: | :---: |
| `:w` | Save changes to file |
| `:q` | Close the active editor window, or its last buffer and show an empty buffer (prompts if unsaved changes) |
| `:q!` | Close the active editor window without the unsaved-changes prompt |
| `:wq` or `:x` | Save and close the active editor window |
| `:e filename` | Edit file (add to buffers) |

#### Buffer Management

| Key-binds | Function |
| :---: | :---: |
| `:bn` | Switch to next buffer |
| `:bp` | Switch to previous buffer |
| `:ls` | List all open buffers |
| `:bd` | Delete current buffer |
| `:bd!` | Force delete buffer (discard changes) |

#### Search & Replace

| Key-binds | Function |
| :---: | :---: |
| `/pattern` | Search forward for pattern |
| `:%s/old/new/g` | Replace all occurrences |
| `:%s/old/new` | Replace first occurrence only |

#### Settings

| Key-binds | Function |
| :---: | :---: |
| `:set nu` | Enable line numbers |
| `:set nonu` | Disable line numbers |

#### Navigation

| Key-binds | Function |
| :---: | :---: |
| `:45` | Go to line 45 |
| `45gg` | Go to line 45 (also works in Normal mode) |

#### Utilities

| Key-binds | Function |
| :---: | :---: |
| `:wc` | Show word count |
| `:help` | Display help dialog |

#### Exit Command Mode

| Key-binds | Function |
| :---: | :---: |
| `ENTER` | Execute command |
| `ESC` | Cancel command |
| `BACKSPACE` | Delete character |

## Custom shortcuts in every profile

Open **File → Keyboard Shortcuts…**, or `:keymap ui`. The inspector lists the active profile's built-in shortcuts alongside user overrides, identifies shadowed/overridden bindings, and supports editing and resetting overlays. Choose an action from its action list, or use `command:<Ex command>`.

In Vim, click **Vim mode dispatcher** or select it and press Enter to see the keys for each mode. Search by key, mode, or action to find a binding while the group is collapsed. The Visual rows cover character, line, and block selection. Choose **Vim (all modes)** for a profile-wide shortcut, or a scope such as **Vim › Normal** for a mode-specific override. These labels use the existing TOML keys, such as `keybind.vim.<f4>` and `keybind.normal.<f4>`.

```toml
"keybind.plain.<mod-s-k>" = "action:find-in-files"
"keybind.emacs.<f2>" = "action:buffers"
"keybind.vim.<mod-s>" = "action:save"
"keybind.global.<f4>" = "command:recent"
"keybind.plain.<f3>" = "nop"
```

`mod` means Command on macOS and Control elsewhere. Explicit modifiers are `c`/`ctrl`, `meta`/`cmd`, `a`/`alt`, and `s`/`shift`; named keys include `f1`–`f12`, arrows, `pageup`, `pagedown`, `minus`, and `comma`. Each overlay binds one shortcut; existing Emacs prefix sequences remain available. Profile actions use `action:<name>` (for example `save`, `find`, `replace`, `undo`, `select-all`, or `forward-word`). Empty legacy Vim mappings and `nop` disable a binding; reset an overlay to restore the built-in shortcut.

Precedence for action bindings is Vim mode, active profile, then global. Within one scope, explicit physical modifiers take precedence over a portable Mod alias. Legacy Vim key-sequence mappings retain their existing mode/global behavior and remain Vim-only. Modified action bindings run before built-in editor shortcuts and menu accelerators. Menus omit an accelerator that has been reassigned in the editor and explain it in a tooltip.

Overrides apply only to the active source editor. Search/settings fields, terminals and IME composition are unaffected. Ctrl+Alt/AltGr is reserved for international text input; Plain/global action mappings cannot replace ordinary printable keys or Option-letter input. On macOS, Command-minus changes zoom while Control-minus navigates Back.
