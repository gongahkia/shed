package shed;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

/** Batched Git ignore checks for the loaded Explorer entries, never the paint path. */
final class GitIgnoredFiles {
    private GitIgnoredFiles() { }
    interface Checker { Set<Path> check(Path root,List<Path> paths); }
    static Set<Path> collect(Collection<File[]> listings, BooleanSupplier cancelled) {
        return collect(listings,cancelled,(root,paths)->check(root,paths,cancelled));
    }
    static Set<Path> collect(Collection<File[]> listings, BooleanSupplier cancelled,Checker checker) {
        var groups = new HashMap<Path, Set<Path>>();
        var roots = new HashMap<Path, Path>();
        for (File[] files : listings) for (File file : files) {
            Path path = file.toPath().toAbsolutePath().normalize();
            Path parent = path.getParent();
            if (parent == null || cancelled.getAsBoolean()) return Set.of();
            Path root = roots.computeIfAbsent(parent, GitIgnoredFiles::repository);
            if (root != null) groups.computeIfAbsent(root, key -> new HashSet<>()).add(path);
        }
        var result = new HashSet<Path>();
        for (var group : groups.entrySet()) {
            var paths = List.copyOf(group.getValue());
            for (int start = 0; start < paths.size(); start += 128) {
                if (cancelled.getAsBoolean()) return Set.of();
                result.addAll(checker.check(group.getKey(), paths.subList(start, Math.min(start + 128, paths.size()))));
            }
        }
        return Set.copyOf(result);
    }
    static Path repository(Path directory) {
        for (Path path = directory; path != null; path = path.getParent())
            if (Files.exists(path.resolve(".git"))) return path;
        return null;
    }
    private static Set<Path> check(Path root, List<Path> paths, BooleanSupplier cancelled) {
        Process process = null;
        java.util.concurrent.FutureTask<Set<Path>> exchange = null;
        try {
            process = new ProcessBuilder("git", "-C", root.toString(), "check-ignore", "-z", "--stdin")
                .redirectError(ProcessBuilder.Redirect.DISCARD).start();
            Process running = process;
            exchange = new java.util.concurrent.FutureTask<>(() -> {
                try (var output = running.getOutputStream(); var input = running.getInputStream()) {
                    // write concurrently: long path batches must not fill both process pipes
                    var writer = Thread.ofVirtual().start(() -> {
                        try {
                            for (Path path : paths) output.write((root.relativize(path).toString() + '\0').getBytes(StandardCharsets.UTF_8));
                            output.close();
                        } catch (IOException ignored) { }
                    });
                    byte[] bytes = input.readNBytes(2 * 1024 * 1024 + 1);
                    writer.join();
                    int exit = running.waitFor();
                    return bytes.length <= 2 * 1024 * 1024 && (exit == 0 || exit == 1) ? parse(root, bytes, Set.copyOf(paths)) : Set.of();
                }
            });
            Thread.ofVirtual().start(exchange);
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (!exchange.isDone() && !cancelled.getAsBoolean() && System.nanoTime() < deadline) {
                try { return exchange.get(100, TimeUnit.MILLISECONDS); }
                catch (java.util.concurrent.TimeoutException pending) { }
            }
            if (exchange.isDone() && !cancelled.getAsBoolean()) return exchange.get();
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
        } catch (IOException | java.util.concurrent.ExecutionException | SecurityException unavailable) {
            // repositories without a working Git executable retain the normal Explorer appearance
        } finally {
            if (process != null) process.destroyForcibly();
            if (exchange != null) exchange.cancel(true);
        }
        return Set.of();
    }
    static Set<Path> parse(Path root, byte[] bytes, Set<Path> candidates) {
        var result = new HashSet<Path>();
        for (String name : new String(bytes, StandardCharsets.UTF_8).split("\0")) {
            if (name.isEmpty()) continue;
            Path path = root.resolve(name).normalize();
            if (path.startsWith(root) && candidates.contains(path)) result.add(path);
        }
        return Set.copyOf(result);
    }
}
