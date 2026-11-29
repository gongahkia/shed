package shed;

import static org.junit.jupiter.api.Assertions.*;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class GitIgnoredFilesTest {
    @TempDir Path temporary;
    @Test void groupsOnlyLoadedEntriesByNearestRepositoryIncludingWorktrees() throws Exception {
        Path parent=Files.createDirectory(temporary.resolve("projects"));
        Path first=Files.createDirectory(parent.resolve("first"));Files.createDirectory(first.resolve(".git"));
        Path nested=Files.createDirectory(first.resolve("nested"));Files.writeString(nested.resolve(".git"),"gitdir: elsewhere");
        Path ignored=Files.writeString(first.resolve("a b.tmp"),"");
        Path second=Files.writeString(nested.resolve("two.tmp"),"");
        var roots=new ArrayList<Path>();
        var result=GitIgnoredFiles.collect(List.<File[]>of(new File[]{ignored.toFile(),second.toFile(),parent.resolve("normal").toFile()}),()->false,(root,paths)->{roots.add(root);return Set.copyOf(paths);});
        assertEquals(Set.of(first,nested),Set.copyOf(roots));assertEquals(Set.of(ignored,second),result);
        assertEquals(Set.of(),GitIgnoredFiles.collect(List.<File[]>of(new File[]{ignored.toFile()}),()->true,(root,paths)->{fail("cancelled checks must not run");return Set.of();}));
    }
    @Test void nulOutputPreservesSpacesUnicodeAndNewlinesAndRejectsUnrequestedPaths() {
        Path root=temporary;Path one=root.resolve("a b.tmp"),two=root.resolve("日本\n.tmp");
        byte[] output=("a b.tmp\0日本\n.tmp\0../escape\0unrequested\0").getBytes(StandardCharsets.UTF_8);
        assertEquals(Set.of(one,two),GitIgnoredFiles.parse(root,output,Set.of(one,two)));
    }
}
