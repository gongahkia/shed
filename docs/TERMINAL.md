# Terminal

## Workbench terminal

Open **View → Tool Windows → Terminal** for a docked shell or choose
**Terminal Pop-out** for a separate window. Use **+** or **New Terminal**
in the command palette to add a tab. Click a tab to select it, drag it to
reorder, and click its **×** to close that session. With the tab strip
focused, use Left and Right to select, Enter to focus the shell, and Delete
to close. The tabs use the editor's transitions and respect Reduce Motion.

**Pop Out** and **Dock** move the whole group of live sessions. Closing the
pop-out returns them to the dock. **Hide Terminal** keeps the docked sessions
running. Closing the final tab dismisses the terminal area.

## Editor splits

Shed opens an interactive shell in a PTY-backed bottom split. `:terminal split side` places a configured-default terminal beside the active pane, while `:terminal split bottom` makes the default placement explicit. `:terminal list` shows that default, detected standard shell profiles, and the resolved execution target for the current file; `:terminal profile <builtin:id>` opens one. After an explicit `:remote use <id>`, new ordinary terminals for files in that connected SSH/Docker/WSL workspace run through that provider; after an explicit `:container connect`, they run through `devcontainer exec`. A selected remote execution session takes precedence when both apply. Terminal session restoration, when enabled, records only a pane's host working directory and starts a fresh local shell. It never restores commands, arguments, scrollback, process state, remote/container connections, or credentials.

On a native Windows host, a local default terminal resolves to the system Windows PowerShell executable when available, then `ComSpec`/`cmd.exe`. Shell-backed local task and command execution use PowerShell's `-NoProfile -Command` or `cmd.exe /d /s /c` direct argument form. SSH, Docker, WSL, and Dev Container defaults remain selected by their remote provider rather than inheriting the host shell.

## Shell profiles

`terminal.default.profile` defaults to `system`. **Default Shell…** in the
terminal header saves the preference and starts the selected shell in the current
tab. The new shell starts in the reported local working directory
when available. Restarting clears the terminal output. Shed asks before
replacing a terminal with a detected child process. **Settings → Terminal**
sets the default for future sessions. `:terminal list` shows the available
profiles and executable paths.
Shed detects Bash, Zsh, Fish, and PowerShell 7 on POSIX, and PowerShell 7,
Windows PowerShell, and Command Prompt on Windows. It also detects installed
Nushell and Elvish, and reads additional interactive shells registered in
`/etc/shells` on POSIX. Select a profile in TOML with its qualified id:

```toml
"terminal.default.profile" = "builtin:bash"
```

The setting does not accept arbitrary executable paths or arguments. If a selected built-in profile is unavailable, Shed opens the system shell and reports that fallback. Detection checks only the configured shell and executable paths; it does not start a shell, probe versions, or edit shell configuration.

Settings lists the actual detected profiles for `terminal.default.profile`, including their executable paths, rather than the `builtin:<id>` schema placeholder. A configured but unavailable profile remains visible and labeled unavailable. The System shell choice shows its currently resolved shell. On POSIX this follows a supported executable `$SHELL`, then the existing executable fallback list; it does not select Zsh merely because Zsh is installed. Ordinary local terminal tabs identify the selected shell (for example, Bash or Zsh). No account login shell or shell startup configuration is changed.

## Shell integration

For newly opened interactive Bash, Zsh, Fish, PowerShell, and PowerShell 7 terminals, `terminal.shell.integration` defaults to `true`. Shed creates startup files under `~/.shed/shell-integration/` for that terminal process only; it does not edit `.bashrc`, `.zshrc`, `config.fish`, a PowerShell profile, or another user dotfile. The generated hooks emit Jediterm's private custom-command OSC channel with command start, command completion status, and current-directory events. Fish gets an isolated `XDG_CONFIG_HOME`; its existing `config.fish`, when present, is sourced explicitly before Shed's hook. PowerShell starts with `-NoProfile`, explicitly sources its current-user profiles in their normal order, then loads Shed's hook. When the existing Enter binding is the stock PSReadLine `AcceptLine`, the hook emits a command event before submitting input; custom Enter bindings are retained and use a history-based post-execution command-event fallback instead.

Bash loads the first readable login profile and uses `.bashrc` as a fallback when that profile has not already loaded it. This also applies when the profile sources `.bashrc` through a helper or symlink.

Use `:terminal commands` to inspect the retained event history and `:terminal cwd` to show the last reported directory. Turn the feature off with:

```toml
"terminal.shell.integration" = false
```

The integration is unavailable for noninteractive commands and unsupported shells. It is command metadata, not a shell security boundary: command text may contain secrets typed at a prompt, so event history remains in memory only for the terminal's lifetime and should be treated as sensitive.

## Emulator boundary

`TerminalConformanceFixtureTest` feeds deterministic characters into Jediterm's emulator without launching a shell. It covers plain output, ANSI SGR, newline output, Up-arrow and Enter input codes, and an unsupported private CSI sequence. The fixture requires surrounding output to remain intact and escape control bytes not to leak into terminal text.

Shed retains Jediterm/PTy4J behavior for terminal emulation. The fixture is a regression boundary, not a claim of complete xterm-sequence support.

## Colors and syntax highlighting

The built-in terminal already interprets ANSI colors, extended 256-color SGR and RGB true-color output. New terminal processes advertise `TERM=xterm-256color` and `COLORTERM=truecolor`. Programs decide which color sequences to emit; plain program output is not parsed as source code by Shed. Shell command-line syntax highlighting comes from the selected shell and its existing configuration, loaded through the shell integration above. Shed does not install a Zsh highlighting plugin, edit user dotfiles or replace the shell's line editor.

The default terminal palette uses readable theme-derived colors. Its red, yellow and magenta fallback roles now use Shed's existing semantic hues rather than editor-mode backgrounds: those backgrounds are identical in Shed Light/Dark and had collapsed all three ANSI hues into one gray. Bright variants retain the existing contrast adjustment. Nib's dedicated ANSI palette, explicit 256/RGB colors, terminal fonts, input and shell behavior are unchanged.

To inspect colors in your own ordinary terminal session, run:

```sh
printf '\033[31mred\033[0m  \033[33myellow\033[0m  \033[35mmagenta\033[0m\n'
printf '\033[38;5;196m256-color red\033[0m  \033[38;2;18;164;239mRGB blue\033[0m\n'
```

`TerminalColorTest` verifies real emulator styles and palette values without starting a shell: basic ANSI, independent foreground/background, 256-color/RGB handling, reset/defaults, light/dark contrast, Nib preservation and font/theme refresh. See [live task and terminal-color evidence](performance/live-codex-task/INDEX.md). Native-shell process confinement remains unqualified; these component checks do not qualify shell startup, user plugins or every application's color configuration.

## Output links

Shed makes an existing local source location such as `src/Main.java:12:4` clickable, resolving a relative path against the terminal's latest shell-reported directory when available, otherwise its startup directory. Clicking opens that regular local file at the reported one-based line and column. An explicitly connected Dev Container maps only absolute paths beneath its verified mounted workspace to existing files beneath the matching host workspace. For a connected SSH/container/WSL workspace that declares a remote language-server root, an absolute terminal path under that remote root is also clickable only when the corresponding local-mirror file exists. An ordinary terminal opened through `:remote use` also resolves relative paths from its requested local-mirror subdirectory, and only accepts results that remain inside that mirror. It also makes `http://` and `https://` output clickable for an explicit system-browser handoff.

It does not link a missing file, map a remote path outside the declared mirror root, infer a current remote directory after a user changes it in an SSH shell, parse every compiler's diagnostic format, or open arbitrary URI schemes. Link detection itself makes no network request; a browser handoff occurs only after the user clicks an HTTP(S) link.
