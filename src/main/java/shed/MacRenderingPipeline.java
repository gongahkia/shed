package shed;

import java.util.Locale;

/**
 * JDK 21's Metal pipeline can leave modal dialogs blank or stall the event thread on macOS
 * (docs/MACOS_METAL_PICKER_STALL.md), so Shed draws with OpenGL there unless the user opts back in
 * with SHED_JAVA2D_PIPELINE=metal or an explicit -Dsun.java2d.metal. Must run before any AWT use.
 */
final class MacRenderingPipeline {
    static final String PROPERTY = "sun.java2d.metal", ENVIRONMENT = "SHED_JAVA2D_PIPELINE";
    private MacRenderingPipeline() {}

    static void applyDefault() {
        String value = choose(System.getProperty("os.name", ""), System.getProperty(PROPERTY), System.getenv(ENVIRONMENT));
        if (value != null) System.setProperty(PROPERTY, value);
    }

    /** The value to set, or null to leave the JDK default alone. */
    static String choose(String osName, String explicit, String preference) {
        if (!osName.toLowerCase(Locale.ROOT).startsWith("mac") || explicit != null) return null;
        return "metal".equalsIgnoreCase(preference == null ? "" : preference.strip()) ? null : "false";
    }
}
