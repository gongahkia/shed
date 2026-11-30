package shed;

import java.awt.Font;
import java.awt.GraphicsEnvironment;
import java.io.InputStream;

/** One lazily loaded physical font; no dependency on a system font installation. */
final class BundledEditorFont {
    static final String FAMILY = "JetBrains Mono";
    private static final String RESOURCE = "/assets/fonts/JetBrainsMono-Regular.ttf";

    private BundledEditorFont() { }

    static boolean matches(String family) {
        return family != null && (FAMILY.equalsIgnoreCase(family.trim()) || "JetBrainsMono".equalsIgnoreCase(family.trim()));
    }

    static boolean available() { return BundledEditorFont.class.getResource(RESOURCE) != null; }

    static Font atSize(float size) {
        return Holder.FONT == null ? null : Holder.FONT.deriveFont(Font.PLAIN, size);
    }

    static String familyForLookup(Font font) {
        String family = font.getFamily();
        return FAMILY.equals(family) ? NamedFamily.VALUE : family;
    }

    private static final class NamedFamily {
        static final String VALUE = register();

        private static String register() {
            // Swing styled text and HTML resolve fonts by name. Direct painting
            // can use the created font without scanning installed families.
            if (Holder.FONT != null) {
                GraphicsEnvironment.getLocalGraphicsEnvironment().registerFont(Holder.FONT);
            }
            return FAMILY;
        }
    }

    private static final class Holder {
        static final Font FONT = load();
        private static Font load() {
            try (InputStream source = BundledEditorFont.class.getResourceAsStream(RESOURCE)) {
                if (source == null) return null;
                return Font.createFont(Font.TRUETYPE_FONT, source);
            } catch (java.io.IOException | java.awt.FontFormatException | RuntimeException unavailable) {
                return null;
            }
        }
    }
}
