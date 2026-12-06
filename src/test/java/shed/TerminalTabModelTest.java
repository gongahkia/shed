package shed;

import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class TerminalTabModelTest {
    @Test void newTabsSelectTheNewSessionAndOldIdsStillSelectTheirSessions() {
        var tabs = new TerminalTabModel<String>();
        var first = tabs.add("Bash");
        var second = tabs.add("Zsh");
        assertSame(second, tabs.active());
        assertTrue(tabs.select(first.id()));
        assertSame(first, tabs.active());
        assertFalse(tabs.select(-1));
        assertSame(first, tabs.active());
    }

    @Test void movingTabsKeepsTheSameSelectionAndRejectsInvalidDestinations() {
        var tabs = new TerminalTabModel<String>();
        var first = tabs.add("Bash");
        var second = tabs.add("Zsh");
        var third = tabs.add("Fish");
        assertTrue(tabs.move(third.id(), 0));
        assertEquals(List.of(third, first, second), tabs.tabs());
        assertSame(third, tabs.active());
        assertFalse(tabs.move(third.id(), 3));
        assertFalse(tabs.move(third.id(), 0));
    }

    @Test void closingChoosesTheNextNeighborThenThePreviousOneAtTheEnd() {
        var tabs = new TerminalTabModel<String>();
        var first = tabs.add("Bash");
        var middle = tabs.add("Zsh");
        var last = tabs.add("Fish");
        tabs.select(middle.id());
        assertTrue(tabs.remove(middle));
        assertSame(last, tabs.active());
        assertTrue(tabs.remove(last));
        assertSame(first, tabs.active());
        assertTrue(tabs.remove(first));
        assertNull(tabs.active());
    }

    @Test void shellReplacementKeepsTabIdentityAndRejectsStaleProcessExit() {
        var tabs = new TerminalTabModel<String>();
        var first = tabs.add("Bash");
        var second = tabs.add("Zsh");
        var replacement = tabs.replace(first, "Nushell");
        assertEquals(first.id(), replacement.id());
        assertEquals(List.of(replacement, second), tabs.tabs());
        assertSame(second, tabs.active());
        assertFalse(tabs.remove(first));
        assertNull(tabs.replace(first, "Fish"));
        assertEquals(List.of(replacement, second), tabs.clear());
        assertTrue(tabs.tabs().isEmpty());
        assertNull(tabs.active());
        assertTrue(tabs.add("Fish").id() > second.id());
    }
}
