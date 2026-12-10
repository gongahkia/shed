package shed;

import static org.junit.jupiter.api.Assertions.*;
import static shed.AgentWorkbenchCoreTest.edt;
import java.util.*;
import java.util.List;
import java.util.concurrent.*;
import javax.swing.*;
import org.junit.jupiter.api.Test;

/** Free typing into a running terminal. The terminal is a recording double; no shell starts. */
class AgentTerminalInputTest {
    static final class Terminal implements AgentTerminalInput {
        final StringBuilder sent=new StringBuilder();final List<String> phases=new ArrayList<>();
        boolean connected=true,busy;List<String> rows=List.of("$ npm init","Proceed? (y/n)");
        public void send(String bytes){sent.append(bytes);}
        public List<String> screen(){return rows;}
        public boolean connected(){return connected;}
        public boolean busy(){return busy;}
        public void activity(String agent,String phase){phases.add(agent+":"+phase);}
    }
    static final class Fixture implements AgentUiSession.Host,AutoCloseable {
        final Terminal terminal=new Terminal();
        final JPanel panel=new JPanel(){@Override public boolean isShowing(){return true;}};
        final JRootPane root=new JRootPane();
        final AgentUiPresentation presence=new AgentUiPresentation();
        final AgentUiSession session=new AgentUiSession(this,presence);
        final EnumSet<AgentUiPermission> permissions=EnumSet.of(AgentUiPermission.NAVIGATE,AgentUiPermission.TOOLS);
        Fixture(){root.setSize(640,400);panel.setBounds(0,0,600,300);root.getContentPane().setLayout(null);root.getContentPane().add(panel);panel.putClientProperty(AgentTerminalInput.PROPERTY,terminal);}
        public List<AgentUiTarget> targets(){return List.of(new AgentUiTarget("pane/1/terminal","Terminal",panel,AgentUiPermission.TOOLS,null));}
        public boolean permitted(AgentUiPermission p){return permissions.contains(p);}
        public boolean current(){return true;}
        public boolean motion(){return false;}
        public JRootPane root(){return root;}
        public void close(){session.close();}
    }
    static Map<String,Object> run(Fixture f,String kind,Map<String,Object> args)throws Exception{
        return edt(()->{long r=((Number)f.session.state(0).get("revision")).longValue();return f.session.execute(new AgentUiRequest(kind,"pane/1/terminal","Codex",r,args),()->true);}).get(5,TimeUnit.SECONDS);
    }

    @Test void keysMapToWhatATerminalSends(){
        assertEquals("\r",AgentTerminalInput.sequence("ENTER"));
        assertEquals("\u0003",AgentTerminalInput.sequence("control C"));
        assertEquals("\u0003",AgentTerminalInput.sequence("ctrl c"));
        assertEquals("\u0004",AgentTerminalInput.sequence("ctrl-D"));
        assertEquals("\u001b[A",AgentTerminalInput.sequence("UP"));
        assertEquals("\u007f",AgentTerminalInput.sequence("BACK_SPACE"));
        assertNull(AgentTerminalInput.sequence("meta Q"));assertNull(AgentTerminalInput.sequence("control 1"));
    }

    @Test void agentAnswersAPromptAndInterruptsVisibly()throws Exception{
        var f=edt(Fixture::new);try{
            var state=edt(()->f.session.state(0));
            @SuppressWarnings("unchecked") var target=((List<Map<String,Object>>)state.get("targets")).getFirst();
            assertEquals("terminal",target.get("role"));assertEquals(2,target.get("count"));
            var screen=edt(()->f.session.inspect("pane/1/terminal",0));
            assertTrue(screen.toString().contains("Proceed? (y/n)"),screen::toString);
            run(f,"text",Map.of("mode","insert","text","y","start",0L,"end",0L));
            run(f,"key",Map.of("key","ENTER"));
            run(f,"key",Map.of("key","control C"));
            assertEquals("y\r\u0003",f.terminal.sent.toString());
            assertTrue(f.terminal.phases.contains("Codex:typing"),f.terminal.phases::toString);
        }finally{edt(()->{f.close();return null;});}
    }

    @Test void needsToolsPermissionAndWaitsForShedsOwnCommand()throws Exception{
        var f=edt(Fixture::new);try{
            f.permissions.remove(AgentUiPermission.TOOLS);
            var denied=assertThrows(ExecutionException.class,()->edt(()->{long r=((Number)f.session.state(0).get("revision")).longValue();return f.session.execute(new AgentUiRequest("key","pane/1/terminal","Codex",r,Map.of("key","ENTER")),()->true);}));
            assertTrue(denied.getCause() instanceof WorkspaceApiException e&&e.code()==WorkspaceApiException.Code.PERMISSION_DENIED,denied::toString);
            f.permissions.add(AgentUiPermission.TOOLS);f.terminal.busy=true;
            var busy=assertThrows(ExecutionException.class,()->run(f,"text",Map.of("mode","insert","text","ls","start",0L,"end",0L)));
            assertTrue(busy.getCause() instanceof WorkspaceApiException e&&e.code()==WorkspaceApiException.Code.BUSY,busy::toString);
            f.terminal.busy=false;f.terminal.connected=false;
            assertThrows(ExecutionException.class,()->run(f,"key",Map.of("key","ENTER")));
            assertEquals("",f.terminal.sent.toString());
            assertThrows(ExecutionException.class,()->run(f,"text",Map.of("mode","delete","text","","start",0L,"end",0L)));
        }finally{edt(()->{f.close();return null;});}
    }
}
