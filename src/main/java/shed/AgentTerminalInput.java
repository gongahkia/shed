package shed;

import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Keyboard input an approved agent can send to a running terminal, shown as typing in that terminal.
 *
 * <p>Each terminal panel carries one under {@link #PROPERTY}. Text and keys go to the program in the terminal
 * exactly as a person typing would send them, so an agent can answer prompts, drive a REPL or press Ctrl-C.
 */
interface AgentTerminalInput {
    String PROPERTY="shed.agent.terminal";

    /** Sends text or a key sequence to the terminal's program. */
    void send(String bytes);
    /** The visible screen, one entry per row, trailing blanks trimmed. */
    List<String> screen();
    boolean connected();
    /** True while Shed itself is typing an approved command here; free typing waits until it finishes. */
    boolean busy();
    /** Shows that the agent is typing here (glow and name badge); "" ends it. */
    void activity(String agent,String phase);

    static AgentTerminalInput of(javax.swing.JComponent component){
        return component!=null&&component.getClientProperty(PROPERTY) instanceof AgentTerminalInput input?input:null;
    }

    Map<String,String> KEYS=Map.ofEntries(
        Map.entry("ENTER","\r"),Map.entry("TAB","\t"),Map.entry("shift TAB","\u001b[Z"),Map.entry("ESCAPE","\u001b"),
        Map.entry("BACK_SPACE","\u007f"),Map.entry("DELETE","\u001b[3~"),
        Map.entry("UP","\u001b[A"),Map.entry("DOWN","\u001b[B"),Map.entry("RIGHT","\u001b[C"),Map.entry("LEFT","\u001b[D"),
        Map.entry("HOME","\u001b[H"),Map.entry("END","\u001b[F"),Map.entry("PAGE_UP","\u001b[5~"),Map.entry("PAGE_DOWN","\u001b[6~"));

    /**
     * The bytes a key sends, or null when the key is not supported. Accepts the names ui-key already uses
     * (ENTER, UP, ...) and control letters such as "control C" or "ctrl C" (Ctrl-C interrupts, Ctrl-D ends input).
     */
    static String sequence(String key){
        if(key==null)return null;
        String named=KEYS.get(key);if(named!=null)return named;
        String normalized=key.trim().replaceAll("\\s+"," ");
        String lower=normalized.toLowerCase(Locale.ROOT);
        for(String prefix:List.of("control ","ctrl ","ctrl-","ctrl+","control-","control+")){
            if(lower.startsWith(prefix)&&normalized.length()==prefix.length()+1){
                char letter=Character.toUpperCase(normalized.charAt(prefix.length()));
                if(letter>='A'&&letter<='Z')return String.valueOf((char)(letter-'A'+1));
                if(letter=='[')return "\u001b";
            }
        }
        return null;
    }
}
