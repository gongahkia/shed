package shed;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Owns terminal tab identity, order, and selection independently of process lifetimes. */
final class TerminalTabModel<T> {
    record Tab<T>(long id, T session) { }

    private final List<Tab<T>> tabs = new ArrayList<>();
    private long nextId = 1;
    private long activeId;

    List<Tab<T>> tabs() { return List.copyOf(tabs); }

    Tab<T> active() { return find(activeId); }

    Tab<T> find(long id) {
        int index = indexOf(id);
        return index < 0 ? null : tabs.get(index);
    }

    Tab<T> add(T session) {
        var tab = new Tab<>(nextId++, Objects.requireNonNull(session));
        tabs.add(tab);
        activeId = tab.id();
        return tab;
    }

    boolean select(long id) {
        if (id == activeId || indexOf(id) < 0) return false;
        activeId = id;
        return true;
    }

    boolean move(long id, int target) {
        int index = indexOf(id);
        if (index < 0 || target < 0 || target >= tabs.size() || index == target) return false;
        tabs.add(target, tabs.remove(index));
        return true;
    }

    Tab<T> replace(Tab<T> expected, T session) {
        int index = indexOf(expected.id());
        if (index < 0 || tabs.get(index) != expected) return null;
        var replacement = new Tab<>(expected.id(), Objects.requireNonNull(session));
        tabs.set(index, replacement);
        return replacement;
    }

    boolean remove(Tab<T> expected) {
        int index = indexOf(expected.id());
        if (index < 0 || tabs.get(index) != expected) return false;
        tabs.remove(index);
        if (activeId == expected.id()) {
            activeId = tabs.isEmpty() ? 0 : tabs.get(Math.min(index, tabs.size() - 1)).id();
        }
        return true;
    }

    List<Tab<T>> clear() {
        var previous = tabs();
        tabs.clear();
        activeId = 0;
        return previous;
    }

    private int indexOf(long id) {
        for (int index = 0; index < tabs.size(); index++) if (tabs.get(index).id() == id) return index;
        return -1;
    }
}
