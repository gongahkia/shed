package shed;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/**
 * Commands a person has allowed an agent to run in a project without asking again, such as {@code make test}.
 * A command matches only with exactly the same arguments in the same project-relative folder. The list lives in
 * Shed's own settings folder, never in the project, so a repository cannot approve its own commands.
 */
final class AgentCommandAllowList {
    record Entry(List<String> argv, String directory) {
        Entry { argv = List.copyOf(argv); directory = directory.isEmpty() ? "." : directory; }
        String display() { return (directory.equals(".") ? "" : directory + ": ") + String.join(" ", argv); }
    }
    static final int MAX_PER_PROJECT = 64;
    private final Path store;

    AgentCommandAllowList(Path store) { this.store = store; }

    static Entry entry(Path root, AgentCommandPlan.Command command) {
        String relative = root.relativize(command.directory()).toString().replace('\\', '/');
        return new Entry(command.argv(), relative.isEmpty() ? "." : relative);
    }

    synchronized boolean allows(Path root, AgentCommandPlan plan) {
        var allowed = entries(root);
        return !allowed.isEmpty() && plan.commands().stream().allMatch(command -> allowed.contains(entry(root, command)));
    }

    synchronized List<Entry> entries(Path root) {
        var value = read().get(key(root));
        var result = new ArrayList<Entry>();
        if (MiniJson.asArray(value) instanceof List<?> list) for (Object raw : list) {
            var item = MiniJson.asObject(raw);
            if (item == null || !(item.get("directory") instanceof String directory) || !(MiniJson.asArray(item.get("argv")) instanceof List<?> argv)
                || argv.isEmpty() || argv.stream().anyMatch(a -> !(a instanceof String))) continue;
            result.add(new Entry(argv.stream().map(String.class::cast).toList(), directory));
        }
        return result;
    }

    synchronized void add(Path root, Collection<Entry> added) throws IOException {
        var entries = new LinkedHashSet<>(entries(root));
        entries.addAll(added);
        if (entries.size() > MAX_PER_PROJECT) throw new IOException("A project can allow at most " + MAX_PER_PROJECT + " commands; remove some first");
        write(root, List.copyOf(entries));
    }

    synchronized void remove(Path root, Entry entry) throws IOException {
        var entries = new ArrayList<>(entries(root));
        if (entries.remove(entry)) write(root, entries);
    }

    private void write(Path root, List<Entry> entries) throws IOException {
        var all = new TreeMap<String, Object>(read());
        if (entries.isEmpty()) all.remove(key(root));
        else all.put(key(root), entries.stream().map(e -> Map.<String, Object>of("argv", e.argv(), "directory", e.directory())).toList());
        Files.createDirectories(store.getParent());
        Path temporary = store.resolveSibling(store.getFileName() + ".tmp");
        Files.writeString(temporary, MiniJson.stringify(all) + "\n", StandardCharsets.UTF_8);
        Files.move(temporary, store, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    }

    private Map<String, Object> read() {
        try {
            if (!Files.isRegularFile(store) || Files.size(store) > 1_048_576) return Map.of();
            var value = MiniJson.asObject(MiniJson.parseStrict(Files.readString(store, StandardCharsets.UTF_8)));
            return value == null ? Map.of() : value;
        } catch (IOException | RuntimeException unreadable) {
            return Map.of();
        }
    }

    private static String key(Path root) {
        try { return root.toRealPath().toString(); } catch (IOException missing) { return root.toAbsolutePath().normalize().toString(); }
    }
}
