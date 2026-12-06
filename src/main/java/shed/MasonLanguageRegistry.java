package shed;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.zip.ZipInputStream;

/** Discovery metadata only. Package sources and install recipes are never read by Shed. */
final class MasonLanguageRegistry {
    record Server(String name, String languages, String description) {
        @Override public String toString() { return languages.isBlank() ? name : name + " · " + languages; }
    }

    private static final URI RELEASE = URI.create("https://github.com/mason-org/mason-registry/releases/latest/download/registry.json.zip");
    private static final Set<String> HOSTS = Set.of("github.com", "release-assets.githubusercontent.com", "objects.githubusercontent.com");
    private static final int LIMIT = 1024 * 1024;
    private static final Map<String, String> CATALOG = Map.ofEntries(
        Map.entry("jdtls", "java"), Map.entry("pyright", "python"),
        Map.entry("typescript-language-server", "typescript-javascript"), Map.entry("gopls", "go"),
        Map.entry("rust-analyzer", "rust"), Map.entry("clangd", "c-cpp"), Map.entry("json-lsp", "json"),
        Map.entry("html-lsp", "html"), Map.entry("css-lsp", "css"), Map.entry("remark-language-server", "markdown"),
        Map.entry("kotlin-lsp", "kotlin"), Map.entry("csharp-language-server", "csharp"),
        Map.entry("intelephense", "php"), Map.entry("ruby-lsp", "ruby"));

    static ManagedLanguageCatalog.Entry catalogEntry(Server server) {
        String id = CATALOG.get(server.name());
        return ManagedLanguageCatalog.entries().stream().filter(entry -> entry.languageId().equals(id)).findFirst().orElse(null);
    }

    List<Server> load(AsyncJobService.JobToken token) throws IOException {
        URI uri = RELEASE;
        long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(20);
        for (int hop = 0; hop < 5; hop++) {
            if (!"https".equals(uri.getScheme()) || uri.getHost() == null || !HOSTS.contains(uri.getHost())
                || uri.getUserInfo() != null || uri.getPort() != -1) throw new IOException("Unexpected Mason Registry download host");
            if (token.isCancelled()) throw new IOException("Mason Registry request cancelled");
            var connection = (HttpURLConnection) uri.toURL().openConnection();
            connection.setConnectTimeout(4000);
            connection.setReadTimeout(4000);
            connection.setInstanceFollowRedirects(false);
            connection.setRequestProperty("User-Agent", "Shed/2 Language Services");
            token.onCancel(connection::disconnect);
            try {
                int status = connection.getResponseCode();
                if (status == 301 || status == 302 || status == 303 || status == 307 || status == 308) {
                    String destination = connection.getHeaderField("Location");
                    if (destination == null) throw new IOException("Mason Registry redirect lacks a destination");
                    uri = uri.resolve(destination);
                    continue;
                }
                if (status != 200) throw new IOException("Mason Registry returned HTTP " + status);
                try (var input = connection.getInputStream(); var output = new ByteArrayOutputStream()) {
                    byte[] chunk = new byte[8192];
                    int count;
                    while ((count = input.read(chunk)) != -1) {
                        if (token.isCancelled() || System.nanoTime() > deadline) throw new IOException("Mason Registry request interrupted");
                        if (count > LIMIT - output.size()) throw new IOException("Mason Registry download is too large");
                        output.write(chunk, 0, count);
                    }
                    return decode(output.toByteArray());
                }
            } finally {
                connection.disconnect();
            }
        }
        throw new IOException("Too many Mason Registry redirects");
    }

    static List<Server> decode(byte[] archive) throws IOException {
        try (var zip = new ZipInputStream(new ByteArrayInputStream(archive))) {
            var entry = zip.getNextEntry();
            if (entry == null || entry.isDirectory() || !"registry.json".equals(entry.getName())) throw new IOException("Mason Registry archive is missing registry.json");
            byte[] data = zip.readNBytes(LIMIT + 1);
            if (data.length > LIMIT || zip.getNextEntry() != null) throw new IOException("Unexpected Mason Registry archive contents");
            var records = MiniJson.asArray(MiniJson.parseStrict(new String(data, StandardCharsets.UTF_8)));
            if (records == null) throw new IOException("Expected a Mason Registry package list");
            var servers = new TreeMap<String, Server>();
            for (Object value : records) {
                var record = MiniJson.asObject(value);
                if (record == null || !(record.get("categories") instanceof List<?> categories) || !categories.contains("LSP")) continue;
                if (!(record.get("name") instanceof String name) || !name.matches("[a-z0-9][a-z0-9-]{0,127}")) continue;
                String languages = record.get("languages") instanceof List<?> values
                    ? String.join(", ", values.stream().filter(String.class::isInstance).map(String.class::cast).limit(12).toList()) : "";
                String description = record.get("description") instanceof String text ? text : "";
                servers.putIfAbsent(name, new Server(name, plain(languages, 200), plain(description, 800)));
            }
            if (servers.isEmpty()) throw new IOException("Mason Registry contains no language servers");
            return List.copyOf(servers.values());
        } catch (IllegalArgumentException error) {
            throw new IOException("Invalid Mason Registry data", error);
        }
    }

    private static String plain(String text, int limit) {
        return text.substring(0, Math.min(limit, text.length())).replaceAll("\\p{Cntrl}", " ").strip();
    }
}
