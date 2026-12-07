package shed;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class FormatterPolicyTest {
    @Test
    void validatesDirectFormatterNamespaceAndParsesQuotedArgv() {
        assertNull(FormatterPolicy.validateConfig("formatter.py.mode", "external"));
        assertNull(FormatterPolicy.validateConfig("formatter.py.command", "ruff"));
        assertNull(FormatterPolicy.validateConfig("formatter.py.args", "format --stdin-filename '${file}'"));
        assertNull(FormatterPolicy.validateConfig("formatter.py.format.on.save", "true"));
        assertTrue(FormatterPolicy.validateConfig("formatter.py.mode", "shell") != null);
        assertTrue(FormatterPolicy.validateConfig("formatter.py.unknown", "x") != null);
        assertEquals(List.of("format", "--stdin-filename", "${file}"), FormatterPolicy.parseArguments("format --stdin-filename '${file}'"));
    }

    @Test
    void savesTheWholePolicyAndKeepsExternalSettingsAcrossModeChanges(@TempDir Path home) throws IOException {
        String previousHome = System.getProperty("user.home");
        try {
            System.setProperty("user.home", home.toString());
            var config = new ConfigManager();
            String arguments = "--stdin-filename '${file}' 'two words'";
            config.saveFormatterPolicy(".py", FormatterPolicy.Mode.EXTERNAL, "fixture-fmt", arguments, true);
            var external = new FormatterPolicy("py", FormatterPolicy.Mode.EXTERNAL, "fixture-fmt",
                List.of("--stdin-filename", "${file}", "two words"), true);
            assertEquals(external, config.getFormatterPolicy("py"));
            assertEquals(external, new ConfigManager().getFormatterPolicy("py"));

            var path = Path.of(config.getConfigPath());
            String saved = Files.readString(path);
            assertThrows(IOException.class, () -> config.saveFormatterPolicy("py", FormatterPolicy.Mode.EXTERNAL,
                "another-fmt", "'unfinished", false));
            assertEquals(saved, Files.readString(path));
            assertEquals(external, config.getFormatterPolicy("py"));

            config.saveFormatterPolicy("py", FormatterPolicy.Mode.DISABLED, "unsaved", "'unfinished", true);
            var reloaded = new ConfigManager();
            assertEquals(FormatterPolicy.Mode.DISABLED, reloaded.getFormatterPolicy("py").mode());
            assertEquals("fixture-fmt", reloaded.getFormatterPolicy("py").command());
            assertEquals(arguments, reloaded.get("formatter.py.args"));
        } finally {
            System.setProperty("user.home", previousHome);
        }
    }
}
