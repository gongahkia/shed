package shed;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Set;
import java.util.stream.Collectors;

/** Read-only Git integration probe. The caller provides a disposable fixture and expected paths. */
public final class ExplorerIgnoreProbe {
    public static void main(String[] args) throws Exception {
        Path root=Path.of(args[0]).toRealPath();
        var listings=new ArrayList<java.io.File[]>();
        try(var directories=Files.walk(root,3)) {
            for(Path directory:directories.filter(Files::isDirectory).filter(p->!p.toString().contains("/.git")).toList())listings.add(directory.toFile().listFiles());
        }
        Set<String> actual=GitIgnoredFiles.collect(listings,()->false).stream().map(p->root.relativize(p).toString()).collect(Collectors.toSet());
        Set<String> expected=Files.readAllLines(Path.of(args[1])).stream().collect(Collectors.toSet());
        if(!actual.equals(expected))throw new AssertionError("expected="+expected+" actual="+actual);
        System.out.println("PASS: "+actual.size()+" ignored entries; tracked exceptions, nested repositories, info/global excludes");
    }
}
