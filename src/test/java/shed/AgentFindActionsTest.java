package shed;

import static org.junit.jupiter.api.Assertions.*;
import java.io.*;
import java.nio.file.Path;
import java.util.*;
import javax.swing.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Text and file search for agents: accepted queries, glob matching, and results read through ui-inspect. */
class AgentFindActionsTest {
    @TempDir Path temporary;

    @Test void searchQueriesAreChecked() {
        assertNull(AgentFindActions.searchProblem(Map.of("query","TODO")));
        assertNull(AgentFindActions.searchProblem(Map.of("query","fo+","mode","regex","matchCase",false,"include","src/**","exclude","build/**")));
        assertNotNull(AgentFindActions.searchProblem(Map.of("query","")));
        assertNotNull(AgentFindActions.searchProblem(Map.of("query","a\nb")));
        assertNotNull(AgentFindActions.searchProblem(Map.of("query","(","mode","regex")));
        assertNotNull(AgentFindActions.searchProblem(Map.of("query","x","mode","fuzzy")));
        assertNotNull(AgentFindActions.searchProblem(Map.of("query","x","replace","y")));
    }

    @Test void filePatternsAreNamesOrProjectGlobs() {
        assertNull(AgentFindActions.filesProblem(Map.of("pattern","Main.java")));
        assertNull(AgentFindActions.filesProblem(Map.of("pattern","src/**/*.java")));
        assertNotNull(AgentFindActions.filesProblem(Map.of("pattern","../**")));
        assertNotNull(AgentFindActions.filesProblem(Map.of("pattern","/etc/*")));
        assertNotNull(AgentFindActions.filesProblem(Map.of("pattern"," ")));
        assertFalse(AgentFindActions.glob("Main.java"));
        assertTrue(AgentFindActions.glob("*.md"));
        assertTrue(AgentFindActions.glob("src/Main.java"));
    }

    @Test void globsMatchPathsAndBareGlobsMatchNamesAnywhere() {
        assertTrue(AgentFindActions.matches("src/**/*.java","src/main/java/shed/A.java"));
        assertFalse(AgentFindActions.matches("src/**/*.java","test/A.java"));
        assertTrue(AgentFindActions.matches("*.md","docs/guide/README.md"));
        assertFalse(AgentFindActions.matches("*.md","docs/guide/README.txt"));
        assertEquals("src/main",AgentFindActions.literalFolder("src/main/**/*.java"));
        assertEquals("",AgentFindActions.literalFolder("*.md"));
        assertEquals("docs",AgentFindActions.literalFolder("docs/guide.md"));
    }

    @Test void actionResultsAreListed24AtATime() throws Exception {
        SwingUtilities.invokeAndWait(()->{
            var found=new ArrayList<String>();for(int i=0;i<30;i++)found.add("src/F"+i+".java:"+(i+1)+":1: match");
            var target=new AgentUiTarget("action/search.text","Find in files",new JRootPane(),AgentUiPermission.NAVIGATE,v->{},null,()->found);
            assertEquals(30,target.metadata(true).get("count"));
            assertEquals(24,target.items(0).size());
            assertEquals("src/F24.java:25:1: match",target.items(24).getFirst().get("label"));
            assertEquals(6,target.items(24).size());
        });
    }

    @Test void ctlChecksSearchAndFilesArguments() {
        String missing=temporary.resolve("missing.json").toString();
        assertEquals(64,ctl("--connect",missing,"search"));
        assertEquals(64,ctl("--connect",missing,"search","x","--mode","fuzzy"));
        assertEquals(64,ctl("--connect",missing,"search","x","--match-case","maybe"));
        assertEquals(64,ctl("--connect",missing,"files","../**"));
        assertNotEquals(64,ctl("--connect",missing,"search","TODO","--include","src/**","--match-case","false"));
        assertNotEquals(64,ctl("--connect",missing,"files","src/**/*.java"));
    }

    private static int ctl(String... rest){
        var args=new String[rest.length+1];args[0]="ctl";System.arraycopy(rest,0,args,1,rest.length);
        return WorkspaceCli.run(args,InputStream.nullInputStream(),new ByteArrayOutputStream(),OutputStream.nullOutputStream());
    }
}
