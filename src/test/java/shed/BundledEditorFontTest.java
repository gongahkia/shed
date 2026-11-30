package shed;

import static org.junit.jupiter.api.Assertions.*;
import java.awt.Font;
import org.junit.jupiter.api.Test;

class BundledEditorFontTest {
    @Test void logicalFamiliesResolveCanonicallyWithoutChangingExplicitCatalogSemantics() {
        for (String family : new String[]{Font.DIALOG,Font.DIALOG_INPUT,Font.MONOSPACED,Font.SERIF,Font.SANS_SERIF}) {
            String lower=family.toLowerCase(java.util.Locale.ROOT);
            assertEquals(family,FontFamilyCatalog.resolve(" "+lower+" "));
            assertEquals(new FontFamilyCatalog.Resolution(family,!family.equals(lower)),FontFamilyCatalog.resolveRepair(lower));
            assertNull(FontFamilyCatalog.resolveRepair(family,java.util.List.of("unrelated font")));
        }
        assertNull(FontFamilyCatalog.resolveRepair((String)null));assertNull(FontFamilyCatalog.resolveRepair(" "));
    }
    @Test void bundledFaceLoadsWithoutAUserFontInstallationAndDerivesEditorSizes() {
        assertTrue(BundledEditorFont.available());
        Font regular = BundledEditorFont.atSize(16);
        assertNotNull(regular); assertEquals("JetBrains Mono", regular.getFamily()); assertEquals(16, regular.getSize());
        assertEquals(24, BundledEditorFont.atSize(24).getSize());
        assertEquals(regular.getFamily(), regular.deriveFont(Font.BOLD).getFamily());
        assertTrue(regular.canDisplay('a')); assertTrue(regular.canDisplay('é'));
    }

    @Test void canonicalFamilyAndAliasValidateWhileOtherConfiguredFontsKeepTheirIdentity() {
        assertEquals("JetBrains Mono", FontFamilyCatalog.resolve("JetBrains Mono"));
        assertEquals("JetBrains Mono", FontFamilyCatalog.resolve("jetbrainsmono"));
        assertEquals(new FontFamilyCatalog.Resolution("JetBrains Mono", true), FontFamilyCatalog.resolveRepair("jetbrainsmono"));
        assertEquals("Monospaced", FontFamilyCatalog.resolve("Monospaced"));
        assertFalse(BundledEditorFont.matches("JetBrains Mono Nerd Font"));
    }

    @Test void nameBasedSwingTextCanResolveTheBundledFaceOnDemand() {
        Font direct = BundledEditorFont.atSize(16);
        assertNotNull(direct);
        String family = BundledEditorFont.familyForLookup(direct);
        assertEquals(BundledEditorFont.FAMILY, new Font(family, Font.PLAIN, 16).getFamily());
        assertEquals(BundledEditorFont.FAMILY, new Font(family, Font.BOLD, 16).getFamily());
        assertEquals(Font.DIALOG, BundledEditorFont.familyForLookup(new Font(Font.DIALOG, Font.PLAIN, 13)));
    }
}
