package shed;

import java.util.regex.Pattern;

/**
 * Decides whether a shell command a coding CLI wants to run in Shed-only mode is just a {@code shed ctl} call.
 *
 * <p>Allowed: {@code shed ctl <arguments>}, optionally fed by a heredoc with a quoted delimiter (so nothing in it is
 * expanded) or by one {@code echo}/{@code printf} of plain or quoted words piped in. Arguments may be plain words,
 * single-quoted text, or double-quoted text without {@code $}, backquotes or backslashes. Anything else, including
 * {@code ;}, {@code &&}, redirection, substitution or a second command, is refused, so the agent cannot run other
 * programs through a {@code shed ctl} prefix.
 */
final class ShedOnlyCheck {
    private ShedOnlyCheck() { }

    private static final String WORD = "(?:[A-Za-z0-9_./:@%+=,~^-]+|'[^']*'|\"[^\"$`\\\\]*\")+";
    private static final String WORDS = "(?:[ \\t]+" + WORD + ")*";
    private static final Pattern PLAIN = Pattern.compile("shed[ \\t]+ctl" + WORDS);
    private static final Pattern PIPED = Pattern.compile("(?:echo|printf)" + WORDS + "[ \\t]*\\|[ \\t]*shed[ \\t]+ctl" + WORDS);
    private static final Pattern HEREDOC = Pattern.compile("(shed[ \\t]+ctl" + WORDS + ")[ \\t]*<<-?[ \\t]*'([A-Za-z_][A-Za-z0-9_]*)'\\n(.*)\\n\\2", Pattern.DOTALL);

    static boolean allowed(String command) {
        if (command == null || command.length() > 65_536 || command.indexOf('\0') >= 0) return false;
        String text = command.strip().replace("\r\n", "\n");
        if (text.indexOf('\n') < 0) return PLAIN.matcher(text).matches() || PIPED.matcher(text).matches();
        var heredoc = HEREDOC.matcher(text);
        if (!heredoc.matches()) return false;
        String delimiter = heredoc.group(2);
        // The body may not contain its own delimiter line, which would end the heredoc early and start a new command.
        for (String line : heredoc.group(3).split("\n", -1)) if (line.strip().equals(delimiter)) return false;
        return PLAIN.matcher(heredoc.group(1).strip()).matches();
    }

    /** The command a hook payload asks to run: tool_input.command of a Bash call, or null. */
    static String command(String payload) {
        var value = MiniJson.asObject(MiniJson.parseStrict(payload));
        var input = value == null ? null : MiniJson.asObject(value.get("tool_input"));
        return input != null && input.get("command") instanceof String command ? command : null;
    }

    static final String REFUSED = "Shed-only mode: this terminal's agent may run only `shed ctl` commands. "
        + "Use shed ctl for everything: read <path>, search <text>, files <glob>, ui-run files.change, git ..., tests run, terminal-run. Run `shed ctl help` for the list.";
}
