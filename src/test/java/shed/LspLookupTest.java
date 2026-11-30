package shed;

import static org.junit.jupiter.api.Assertions.*;
import java.io.IOException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/** Endpoint selection only; no server, transport, native window or filesystem access. */
class LspLookupTest {
    @Test void absentAndUnrelatedLanguagesDoNotDiscoverFilesystemRoots() throws Exception {
        LspController.RootLookup unavailable = () -> { throw new AssertionError("unexpected filesystem root lookup"); };
        assertNull(LspController.lookupExisting(Map.of(), "java", unavailable));
        assertNull(LspController.lookupExisting(Map.of(new LspServerKey("py", Path.of("python-project")), "python"), "java", unavailable));
    }

    @Test void matchingLanguageUsesExactCurrentRootAndObservesEndpointChanges() throws Exception {
        Path first=Path.of("first").toAbsolutePath(), second=Path.of("second").toAbsolutePath();
        var endpoints=new HashMap<LspServerKey,String>();
        endpoints.put(new LspServerKey("java",first),"first server");
        endpoints.put(new LspServerKey("java",second),"second server");
        AtomicInteger calls=new AtomicInteger();
        assertEquals("second server",LspController.lookupExisting(endpoints,"java",()->{calls.incrementAndGet();return second;}));
        assertEquals(1,calls.get());
        assertNull(LspController.lookupExisting(endpoints,"java",()->Path.of("third")));
        endpoints.remove(new LspServerKey("java",second));
        assertNull(LspController.lookupExisting(endpoints,"java",()->second));
        endpoints.put(new LspServerKey("java",second),"restarted server");
        assertEquals("restarted server",LspController.lookupExisting(endpoints,"java",()->second));
        assertThrows(IOException.class,()->LspController.lookupExisting(endpoints,"java",()->{throw new IOException("unavailable root");}));
    }
}
