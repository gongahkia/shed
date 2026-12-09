package shed;

import java.awt.Font;
import java.awt.FontFormatException;
import java.awt.GraphicsEnvironment;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

/**
 * Physical macOS font files let the editor, menus and footer paint before Java scans installed fonts.
 *
 * <p>On macOS the first by-name font lookup, even for a logical font such as {@code Dialog}, makes the
 * JDK's {@code CFontManager} open a native font for every installed face. With thousands of user fonts
 * that takes many seconds, so staged startup only uses fonts created from files until the scan ends.
 */
final class StagedStartupFont {
    private static final Path MAC_MONO_FONT = Path.of("/System/Library/Fonts/SFNSMono.ttf");
    private static final Path MAC_UI_FONT = Path.of("/System/Library/Fonts/SFNS.ttf");

    private StagedStartupFont() {
    }

    static Font forConfiguration(ConfigManager config) {
        if (!GraphicsEnvironment.isHeadless() && System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("mac")
            && BundledEditorFont.matches(config.getFontFamily()) && config.getUiFontFamily().isBlank() && config.getUiFontSize() == 0)
            return BundledEditorFont.atSize(config.getFontSize());
        if (GraphicsEnvironment.isHeadless()
            || !System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("mac")
            || !"Monospaced".equalsIgnoreCase(config.getFontFamily())
            || !config.getUiFontFamily().isBlank()
            || config.getUiFontSize() != 0
            || !Files.isReadable(MAC_MONO_FONT)) {
            return null;
        }
        try {
            return Font.createFont(Font.TRUETYPE_FONT, MAC_MONO_FONT.toFile());
        } catch (FontFormatException | IOException | RuntimeException ignored) {
            return null;
        }
    }

    /** The macOS system UI face, read from its file; falls back to the editor's staged font. */
    static Font interfaceFont(Font stagedEditorFont) {
        if (stagedEditorFont == null) return null;
        if (!Files.isReadable(MAC_UI_FONT)) return stagedEditorFont;
        try {
            return Font.createFont(Font.TRUETYPE_FONT, MAC_UI_FONT.toFile());
        } catch (FontFormatException | IOException | RuntimeException ignored) {
            return stagedEditorFont;
        }
    }

    static void loadSystemFonts() {
        try {
            GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames();
        } finally {
            BundledEditorFont.registerDeferred();
        }
    }
}
