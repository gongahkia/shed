package shed;

import java.awt.GraphicsEnvironment;
import java.util.Comparator;
import java.util.List;

/** Resolves configured font-family names against the Java runtime's installed font catalog. */
final class FontFamilyCatalog {
    record Resolution(String family, boolean repaired) {
    }

    private FontFamilyCatalog() {
    }

    static String resolve(String requestedFamily) {
        if (requestedFamily == null || requestedFamily.isBlank()) {
            return null;
        }
        String requested = requestedFamily.trim();
        String logical = logicalFamily(requested);
        if (logical != null) return logical;
        if (BundledEditorFont.matches(requested) && BundledEditorFont.available()) return BundledEditorFont.FAMILY;
        for (String installed : GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames()) {
            if (installed.equalsIgnoreCase(requested)) {
                return installed;
            }
        }
        return null;
    }

    /**
     * Returns a canonical installed family only when the requested name has one
     * deterministic interpretation. This deliberately does not pick a nearest
     * match, because a visually similar font may change editor metrics.
     */
    static Resolution resolveRepair(String requestedFamily) {
        if (requestedFamily == null || requestedFamily.isBlank()) return null;
        String logical = logicalFamily(requestedFamily.trim());
        if (logical != null) return new Resolution(logical, !logical.equals(requestedFamily.trim()));
        if (BundledEditorFont.matches(requestedFamily) && BundledEditorFont.available())
            return new Resolution(BundledEditorFont.FAMILY, !BundledEditorFont.FAMILY.equals(requestedFamily.trim()));
        return resolveRepair(requestedFamily,
            List.of(GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames()));
    }

    private static String logicalFamily(String requested) {
        for (String family : List.of(java.awt.Font.DIALOG, java.awt.Font.DIALOG_INPUT,
                java.awt.Font.MONOSPACED, java.awt.Font.SERIF, java.awt.Font.SANS_SERIF)) {
            if (family.equalsIgnoreCase(requested)) return family;
        }
        return null;
    }

    static Resolution resolveRepair(String requestedFamily, List<String> installedFamilies) {
        if (requestedFamily == null || requestedFamily.isBlank() || installedFamilies == null) {
            return null;
        }
        String requested = requestedFamily.trim();
        for (String installed : installedFamilies) {
            if (installed != null && installed.equalsIgnoreCase(requested)) {
                return new Resolution(installed, !installed.equals(requested));
            }
        }
        String alias = normalizedAlias(requested);
        List<String> matches = installedFamilies.stream()
            .filter(family -> family != null && normalizedAlias(family).equals(alias))
            .distinct()
            .toList();
        return matches.size() == 1 ? new Resolution(matches.getFirst(), true) : null;
    }

    static List<String> closest(String requestedFamily, int limit) {
        if (requestedFamily == null || requestedFamily.isBlank() || limit <= 0) {
            return List.of();
        }
        String requested = normalized(requestedFamily);
        return java.util.Arrays.stream(GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames())
            .sorted(Comparator.comparingInt(family -> distance(requested, normalized(family))))
            .limit(limit)
            .toList();
    }

    private static String normalized(String value) {
        return value == null ? "" : value.replaceAll("[^A-Za-z0-9]", "").toLowerCase(java.util.Locale.ROOT);
    }

    private static String normalizedAlias(String value) {
        String normalized = normalized(value)
            .replace("nerdfontmono", "nfm")
            .replace("nerdfontpropo", "nfp")
            .replace("nerdfont", "nf");
        return normalized
            .replace("mononfm", "nfm")
            .replace("mononfp", "nfp")
            .replace("mononf", "nf");
    }

    private static int distance(String first, String second) {
        int[] previous = new int[second.length() + 1];
        int[] current = new int[second.length() + 1];
        for (int index = 0; index <= second.length(); index++) previous[index] = index;
        for (int firstIndex = 1; firstIndex <= first.length(); firstIndex++) {
            current[0] = firstIndex;
            for (int secondIndex = 1; secondIndex <= second.length(); secondIndex++) {
                int cost = first.charAt(firstIndex - 1) == second.charAt(secondIndex - 1) ? 0 : 1;
                current[secondIndex] = Math.min(Math.min(current[secondIndex - 1] + 1, previous[secondIndex] + 1), previous[secondIndex - 1] + cost);
            }
            int[] swap = previous;
            previous = current;
            current = swap;
        }
        return previous[second.length()];
    }
}
