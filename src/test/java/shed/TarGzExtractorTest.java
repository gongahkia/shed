package shed;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.GZIPOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class TarGzExtractorTest {
    @TempDir Path tempDir;

    @Test
    void extractsRegularFilesUnderTheManagedDestination() throws Exception {
        Path archive = writeArchive(new Entry("bin/jdtls", '0', "launcher"));
        Path destination = tempDir.resolve("runtime");

        TarGzExtractor.extract(archive, destination, () -> false);

        assertEquals("launcher", Files.readString(destination.resolve("bin/jdtls")));
    }

    @Test
    void rejectsPathTraversalBeforeWritingOutsideTheDestination() throws Exception {
        Path archive = writeArchive(new Entry("../escape", '0', "nope"));

        assertThrows(IOException.class, () -> TarGzExtractor.extract(archive, tempDir.resolve("runtime"), () -> false));
        assertEquals(false, Files.exists(tempDir.resolve("escape")));
    }

    @Test
    void skipsEclipsePaxOwnershipAndTimestampMetadataWithoutExtractingIt() throws Exception {
        Path archive = writeArchive(new Entry("./PaxHeaders.X/bin_jdtls", 'x',
            "18 uid=1001380000\n18 gid=1001380000\n28 mtime=1782513530.2240000\n"),
            new Entry("bin/jdtls", '0', "launcher"));
        Path destination = tempDir.resolve("runtime");

        TarGzExtractor.extract(archive, destination, () -> false);

        assertEquals("launcher", Files.readString(destination.resolve("bin/jdtls")));
        assertFalse(Files.exists(destination.resolve("PaxHeaders.X")));
    }

    @Test
    void rejectsPaxPathOverridesAndStillRejectsOtherEntryTypes() throws Exception {
        Path destination = tempDir.resolve("runtime");
        Path pax = writeArchive(new Entry("metadata", 'x', "12 path=alt\n"), new Entry("bin/jdtls", '0', "launcher"));
        assertThrows(IOException.class, () -> TarGzExtractor.extract(pax, destination, () -> false));
        assertFalse(Files.exists(destination.resolve("bin/jdtls")));

        Path link = writeArchive(new Entry("launcher-link", '2', ""));
        assertThrows(IOException.class, () -> TarGzExtractor.extract(link, destination, () -> false));
        assertFalse(Files.exists(destination.resolve("launcher-link")));
    }

    @Test
    void catalogsThePinnedOfficialJdtLanguageServerArchive() {
        ManagedLanguageDistributionCatalog.Distribution distribution =
            ManagedLanguageDistributionCatalog.forEntry(ManagedLanguageCatalog.java());

        assertEquals("java.eclipse-jdtls@1.60.0", distribution.artifact().coordinate().displayName());
        assertEquals("e94c303d8198f977930803582738771fd18c52c5492878410bf222b1aa81ef1d", distribution.artifact().sha256());
        assertEquals("bin/jdtls", distribution.launchPath(ManagedLanguageSupportTrust.Platform.MACOS));
    }

    private record Entry(String name, int type, String content) { }

    private Path writeArchive(Entry... entries) throws Exception {
        Path archive = tempDir.resolve("server.tar.gz");
        try (GZIPOutputStream output = new GZIPOutputStream(Files.newOutputStream(archive))) {
            for (var entry : entries) {
                byte[] payload = entry.content().getBytes(StandardCharsets.UTF_8);
                byte[] header = new byte[512];
                byte[] path = entry.name().getBytes(StandardCharsets.UTF_8);
                System.arraycopy(path, 0, header, 0, path.length);
                byte[] size = String.format("%011o", payload.length).getBytes(StandardCharsets.US_ASCII);
                System.arraycopy(size, 0, header, 124, size.length);
                header[156] = (byte) entry.type();
                output.write(header);
                output.write(payload);
                output.write(new byte[(512 - payload.length % 512) % 512]);
            }
            output.write(new byte[1024]);
        }
        return archive;
    }
}
