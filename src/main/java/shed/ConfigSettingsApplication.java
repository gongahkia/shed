package shed;

import java.io.IOException;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

/** Canonical validation/persistence use case; presentation is supplied by the composition root. */
final class ConfigSettingsApplication implements SettingsApplication {
    private final ConfigManager config;
    private final Consumer<String> applied;

    ConfigSettingsApplication(ConfigManager config, Runnable applied) {
        this.config = Objects.requireNonNull(config);
        Objects.requireNonNull(applied);
        this.applied = key -> applied.run();
    }

    ConfigSettingsApplication(ConfigManager config, Consumer<String> applied) {
        this.config = Objects.requireNonNull(config);
        this.applied = Objects.requireNonNull(applied);
    }

    /**
     * Whether an agent with appearance permission may change this setting. Settings that choose programs to run,
     * loosen a protection, grant consent or govern agents themselves stay with the person.
     */
    static boolean agentMayChange(String key) {
        if (key == null) return false;
        String k = key.toLowerCase(java.util.Locale.ROOT);
        if (k.startsWith("agent.") || k.startsWith("process.") || k.startsWith("shell.command") || k.startsWith("updates.")) return false;
        for (String risky : List.of("command", ".args", "profile", "path", "executable", "url", "token", "secret", "key", "trust", "consent", "protect", "remote"))
            if (k.contains(risky)) return false;
        return true;
    }

    @Override public List<Setting> search(String query) {
        return config.searchTypedSettings(query).stream().map(d -> new Setting(d.key(), d.category(), d.type(),
            d.currentValue(), d.defaultValue(), d.description(), d.allowedValues(), d.applyBehavior())).toList();
    }

    @Override public String update(String key, String value) {
        if (key == null || key.isEmpty()) return "Error: Missing config key";
        if (config.isSchemaVersionKey(key)) return "Error: schema_version is managed by Shed";
        String requested = value == null ? "" : value;
        String repaired = config.selfHealedSettingValue(key, requested);
        String error = config.validateSettingValue(key, repaired);
        if (error != null) return "Error: " + error;
        try {
            config.setAndPersist(key, repaired);
        } catch (IOException failure) {
            return "Error saving config: " + failure.getMessage();
        }
        applied.accept(key);
        return "Set and saved " + key + (Objects.equals(requested, repaired) ? ""
            : " (self-healed \"" + requested + "\" -> \"" + repaired + "\")");
    }
}
