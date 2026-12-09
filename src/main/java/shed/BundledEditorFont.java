package shed;

import java.awt.Font;
import java.awt.GraphicsEnvironment;
import java.io.InputStream;

/** One lazily loaded physical font; no dependency on a system font installation. */
final class BundledEditorFont {
    static final String FAMILY = "JetBrains Mono";
    private static final String RESOURCE = "/assets/fonts/JetBrainsMono-Regular.ttf";

    private static volatile boolean registrationDeferred;

    private BundledEditorFont() { }

    static boolean matches(String family) {
        return family != null && (FAMILY.equalsIgnoreCase(family.trim()) || "JetBrainsMono".equalsIgnoreCase(family.trim()));
    }

    static boolean available() { return BundledEditorFont.class.getResource(RESOURCE) != null; }

    static Font atSize(float size) {
        return Holder.FONT == null ? null : Holder.FONT.deriveFont(Font.PLAIN, size);
    }

    static String familyForLookup(Font font) {
        // A logical font's family is its name; getFamily() would make macOS load every installed font.
        if (isLogical(font.getName())) return font.getName();
        String family = font.getFamily();
        if (!FAMILY.equals(family)) return family;
        // Registering scans installed fonts; staged startup registers on its font thread instead.
        return registrationDeferred ? FAMILY : NamedFamily.VALUE;
    }

    /** Lets the startup font thread take over registration, so the event thread never waits for it. */
    static void deferRegistration() {
        registrationDeferred = true;
    }

    /** Registers the family by name; called off the event thread after the system font scan. */
    static void registerDeferred() {
        String ignored = NamedFamily.VALUE;
        registrationDeferred = false;
    }

    private static boolean isLogical(String name) {
        for (String logical : new String[] {Font.DIALOG, Font.DIALOG_INPUT, Font.MONOSPACED, Font.SERIF, Font.SANS_SERIF})
            if (logical.equals(name)) return true;
        return false;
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
