package shed;

import java.util.ArrayList;
import java.util.List;

/** The coding CLIs Delegate Task can start with a one-off task; each keeps its own login, model and permissions. */
enum CodingClis {
    CODEX("Codex", "codex"), CLAUDE("Claude Code", "claude"), OPENCODE("OpenCode", "opencode");

    /** Codex's workspace-write sandbox blocks loopback, so the agent could not reach Shed's control bridge. This also allows other network access (user decision, 9 December 2026). */
    static final String CODEX_LOOPBACK="sandbox_workspace_write.network_access=true";
    final String title,executable;
    CodingClis(String title,String executable){this.title=title;this.executable=executable;}
    /** One-shot task invocation for :agent task; the task text is sent on standard input. */
    List<String> taskCommand(String executable){
        var args=new ArrayList<String>();args.add(executable);
        switch(this){
            case CODEX -> args.addAll(List.of("exec","--sandbox","workspace-write","-c",CODEX_LOOPBACK,"-"));
            case CLAUDE -> args.add("-p");
            case OPENCODE -> args.add("run");
        }
        return List.copyOf(args);
    }
    @Override public String toString(){return title;}
}
