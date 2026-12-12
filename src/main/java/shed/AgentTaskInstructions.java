package shed;

import java.nio.file.Path;
import java.util.List;

/** Vendor-neutral instructions for using the actual authorized editor, never an alternate buffer. */
final class AgentTaskInstructions {
    private AgentTaskInstructions(){}
    static List<String> cli() {
        String exe=System.getProperty("os.name","").startsWith("Windows")?"java.exe":"java";
        return List.of(Path.of(System.getProperty("java.home"),"bin",exe).toString(),"-cp",
            ShedVisualize.absoluteClassPath(System.getProperty("java.class.path"),Path.of(System.getProperty("user.dir"))),"shed.Texteditor","ctl");
    }
    static String prompt(String task,String agent) {
        return context(task,agent)+"Finish with a concise summary of changed files, checks actually run, failures and remaining work. The launcher returns control and opens the existing session change summary when your process exits. For an externally attached CLI, call session-finish --request-id <SHED_DELEGATION> --task-file - with your summary on standard input. Never claim that a successful exit proves tests passed.\n";
    }
    private static String context(String task,String agent) {
        if(task==null||task.isBlank()||task.length()>4096)throw new IllegalArgumentException("Use a task of at most 4096 characters");
        return "You are working with the human's real Shed window as "+agent+". Complete this task:\n\n"+task+"\n\n"+
            "Shed has already obtained the user's approval for this bounded session. SHED_CONTROL and SHED_DELEGATION in your environment select the authenticated instance and permission lease. Never print their values or credential contents.\n"+
            "Invoke the Shed CLI using this exact argument-array prefix (quote individual arguments for your shell): "+MiniJson.stringify(cli())+"\n"+
            usage(agent);
    }
    /** Help for an agent in one of Shed's own terminals: no task or approval yet; `shed` is on PATH there. */
    static String terminalHelp() {
        return "Shed is the editor window this terminal belongs to. You can work in it visibly: the human watches you open, read and edit files, and can take control back at any time.\n"+
            "1. Ask for control: shed ctl attach --agent <your name> --task-file - (put one or two sentences on standard input saying what the human asked you to do). Shed shows an approval prompt; the command waits up to two minutes for the human. Nothing else works until it is approved.\n"+
            "2. Then run further commands as: shed ctl <command> ... This terminal already selects the window and the approved session; never print or copy credential files.\n"+
            "3. When you finish, run: shed ctl session-finish --task-file - with a short summary on standard input.\n"+
            "Commands (prefix each with shed ctl):\n"+
            usage("<your name>").replace("use that prefix followed by: ","run: shed ctl ");
    }
    /** What an agent in Shed's terminal is told once the human approves `shed ctl attach`. */
    static String terminalPrompt(String task,String agent) {
        if(task==null||task.isBlank()||task.length()>4096)throw new IllegalArgumentException("Use a task of at most 4096 characters");
        return "The human approved you ("+agent+") to work in their Shed window on: "+task+"\n"+
            "This terminal already selects the window and the approved session, so run every Shed command as: shed ctl <command> ...\n"+
            usage(agent).replace("use that prefix followed by: ","run: shed ctl ")+
            "When you finish, run: shed ctl session-finish --task-file - with a concise summary of changed files, checks actually run, failures and remaining work on standard input. That returns control to the human.\n";
    }
    private static String usage(String agent) {
        return "Before examining a source file, use that prefix followed by: read <project-relative-path> --agent "+MiniJson.stringify(agent)+" --offset <UTF-16-offset> --limit 2048. This opens the actual file and highlights the chunk being read. Continue with nextOffset for further chunks. Ordinary filesystem reads cannot be visualized.\n"+
            "To visibly use Shed controls, first run ui-targets (pages of 48; --offset <nextOffset>), then ui-inspect <target> (items in pages of 24). Only advertised targets are supported. ui-run <action-id> invokes the existing workbench action; ui-type <target> --text-file - types into a real field; ui-key <target> --key 'mod F' resolves the existing keymap. Use ui-scroll <target> --axis vertical|horizontal --unit lines|pages|pixels --amount <signed-count>, ui-select <target> --index <row>, ui-click, ui-double-click, ui-context or ui-hover <target>. ui-drag <target> --start <offset> --end <offset> selects text, or uses 0..1000 fractions for dividers/scrollbars. To change a Shed setting, run set <key> <value> (for example set font.size 15): Shed opens Settings, finds the setting and changes it in view, then reports the outcome; settings that run programs or loosen protections also work, but Shed asks the human to allow the change first and the command waits for that answer. A terminal pane is a target with role terminal: ui-inspect shows its screen, ui-type types into the running program, and ui-key sends ENTER, arrows or control keys such as 'control C'. Actions symbol.rename, source.format and code.actions use the language server through Shed's review. The Explorer has a context menu (ui-context on the explorer tree) for New File, New Folder, Rename and Delete. Prefer these one-step commands, each done visibly in Shed and printing its outcome: search <text> [--mode literal|regex|word] [--match-case true|false] [--include <glob>] [--exclude <glob>] prints path:line:column: text matches; files <name or glob> prints project files; definition and references [--line N --column N] use the language server on the symbol at the caret or that position; git stage|unstage <paths...>, git commit <message> [paths...], git branch <name>, git switch <name>, git fetch, git pull and git push work in Source Control (pull and push ask the human first). For a merge or rebase with conflicts: git conflicts lists unresolved files; git resolve <path> --side ours|theirs|file applies one side, or the file as you edited it (no conflict markers left), and stages it; git continue finishes once none remain (aborting is the human's). To look back: git log [count] lists commits from History; git diff [<from> [<to>]] [--staged true] [--path <path>] and git show <revision> open the patch in Compare and print up to 500 of its lines. Tests: tests lists the tests Shed found; tests run [test ids...] runs all or some in the Tests panel and prints failures with a passed/failed count; tests failed reruns the failures (needs the session's tests permission). More, each asking the human first where it widens what agents may do: allowed [list] | allowed add|remove [--directory <dir>] -- <command words> (commands that then run without asking; removing needs no answer); workspace [list] | switch|remove <folder> | open|add <full path> (ends this session; attach again there); language [list] | detect|install|remove <language> | configure <language> --server <executable> [--server-args <text>]; quit. If the human declines, the command reports it: do not retry or work around it. Approved commands (terminal-run) keep their whole output: terminal-output --request-id <id> [--command N] [--offset N --limit N | --tail N]. The default clipboard is private to the session; use ui-copy and ui-paste. Do not read the system clipboard without explicit permission.\n"+
            "UI commands return requested, ui-updated or painted. After a requested action, discover and operate any owned dialog; do not wait for a modal dialog to close before supplying its input. ui-wait reports the latest action completion, not completion of an asynchronous search/build/tool job. Unknown or denied controls must not be bypassed with desktop automation. The approved project/session chooses allowed edits, files, VCS, tools and settings. Open/Save use Shed pickers and project-relative paths, never OS dialogs. ui-sequence --steps-file <json> runs up to 32 explicit semantic steps.\n"+
            "If your own file and shell tools are turned off (Shed-only mode, SHED_ONLY=1 in this terminal), do everything through shed ctl: read files with read, find with search and files, change files with ui-run files.change or the Explorer, and run checks with terminal-run --commands-file - and, on stdin, {\"reason\":\"why\",\"commands\":[{\"argv\":[\"python3\",\"-m\",\"unittest\"],\"directory\":\".\",\"timeoutSeconds\":120}]} (one to four commands; read the full output with terminal-output --request-id <id> --tail 400). Otherwise, edit files normally through your existing tools, in the approved project only. Shed watches additions, modifications, moves and deletions. Keep your normal permission and approval rules; this session does not authorize arbitrary tools, external paths or destructive commands.\n"+
            "After writing an open file, compute SHA-256 of its exact disk bytes, then invoke: sync <relative-path> --sha256 <hash> --timeout-ms 2500. Only a successful sync confirms Shed displays those bytes. Never use an old read as proof of freshness. On timeout or dirty-buffer conflict, stop and report the conflict; do not overwrite or force reload.\n"+
            "If any Shed command returns AUTHORIZATION_REVOKED, CANCELLED, SESSION_EXPIRED or SESSION_INVALID, stop working immediately: the human has taken control back or the lease ended. Do not retry around permission failures. Do not start another server or daemon.\n";
    }
}
