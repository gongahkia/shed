package shed;

import org.tomlj.Toml;
import org.tomlj.TomlParseError;
import org.tomlj.TomlParseResult;
import org.tomlj.TomlPosition;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.charset.StandardCharsets;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.UserPrincipal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.awt.Color;
import java.awt.Toolkit;

public class ConfigManager {
    private record ConfigRepair(String key, String requested, String resolved) {
    }

    private final Map<String, String> config;
    private ThemePreviewLease themePreview;
    private Map<String, ImportedTheme> importedThemes = Map.of();
    private Map<String, ThemePalette> importedPalettes = Map.of();
    private String importedThemeFailure = "";
    private final Map<String, String> defaultConfig;
    private final Map<String, String> persistedConfig;
    private final Map<String, String> projectConfig;
    private final Map<String, String> projectPreviousValues;
    private final TypedSettings settings;
    private File activeProjectConfigFile;
    private final String shedDirectoryPath;
    private String configPath;
    private String lastWrittenConfigFingerprint;
    private String lastWrittenConfigText;
    private String configLoadReport;
    private boolean configLoadFailed;
    private final List<ConfigRepair> configRepairs;
    private Map<String, String> reloadFallbackConfig;
    private DebugAdapterRegistry.Validation debugConfiguration;

    // Default configuration values
    private static final String DEFAULT_THEME = "shed-light";
    private static final String DEFAULT_COLOR_NORMAL = "#282C34";
    private static final String DEFAULT_COLOR_INSERT = "#2C323C";
    private static final String DEFAULT_COLOR_COMMAND = "#3A3F4B";
    private static final String DEFAULT_COLOR_VISUAL = "#313A46";
    private static final String DEFAULT_COLOR_REPLACE = "#4B2F3A";
    private static final String DEFAULT_FONT_FAMILY = BundledEditorFont.FAMILY;
    private static final int DEFAULT_FONT_SIZE = 16;
    private static final String DEFAULT_UI_FONT_FAMILY = "";
    private static final int DEFAULT_UI_FONT_SIZE = 0;
    private static final double DEFAULT_UI_ZOOM = UiZoom.DEFAULT;
    private static final String DEFAULT_TERMINAL_FONT_FAMILY = "Monospaced";
    private static final int DEFAULT_TERMINAL_FONT_SIZE = 14;
    private static final String DEFAULT_TERMINAL_DEFAULT_PROFILE = "system";
    private static final int DEFAULT_TAB_SIZE = 4;
    private static final KeymapProfile DEFAULT_KEYMAP_PROFILE = KeymapProfile.PLAIN;
    private static final LineNumberMode DEFAULT_LINE_NUMBER_MODE = LineNumberMode.ABSOLUTE;
    private static final boolean DEFAULT_SHOW_CURRENT_LINE = true;
    private static final boolean DEFAULT_EXPAND_TAB = true;
    private static final boolean DEFAULT_AUTO_INDENT = true;
    private static final boolean DEFAULT_HIGHLIGHT_SEARCH = true;
    private static final int DEFAULT_ZEN_MODE_WIDTH = 80;
    private static final boolean DEFAULT_SESSION_RESTORE_ON_START = false;
    private static final String DEFAULT_SESSION_AUTOLOAD = "default";
    private static final boolean DEFAULT_TERMINAL_SESSION_RESTORE = false;
    private static final boolean DEFAULT_TERMINAL_SHELL_INTEGRATION = true;
    private static final boolean DEFAULT_WORKSPACE_INDEX_ENABLED = true;
    private static final long DEFAULT_LARGE_FILE_THRESHOLD_MB = 25L;
    private static final int DEFAULT_LARGE_FILE_LINE_THRESHOLD = 500000;
    private static final int DEFAULT_LARGE_FILE_PREVIEW_LINES = 1000;
    private static final int DEFAULT_RECOVERY_RETENTION_MAX_ENTRIES = RecoveryJournal.MAX_ENTRIES;
    private static final int DEFAULT_RECOVERY_RETENTION_MAX_CONTENT_BYTES = RecoveryJournal.MAX_CONTENT_BYTES;
    private static final boolean DEFAULT_RECOVERY_CLEANUP_ON_CLEAN_EXIT = true;
    private static final boolean DEFAULT_BACKUP_ENABLED = true;
    private static final String DEFAULT_BACKUP_MODE = "idle";
    private static final int DEFAULT_BACKUP_RETENTION_COUNT = BackupPolicy.DEFAULT_RETENTION_COUNT;
    private static final int DEFAULT_UNDO_HISTORY_MAX_ENTRIES = UndoHistoryPolicy.DEFAULT_MAX_ENTRIES;
    private static final long DEFAULT_UNDO_HISTORY_MAX_BYTES = UndoHistoryPolicy.DEFAULT_MAX_BYTES;
    private static final int DEFAULT_PROCESS_TIMEOUT_MS = 15000;
    private static final int DEFAULT_PROCESS_OUTPUT_MAX_BYTES = 1024 * 1024;
    private static final boolean DEFAULT_SHELL_COMMAND_ENABLED = true;
    private static final int DEFAULT_SHELL_COMMAND_MAX_LENGTH = 4096;
    private static final int DEFAULT_SCROLLOFF = 0;
    private static final boolean DEFAULT_EDITOR_SCROLLBARS_VISIBLE = true;
    private static final boolean DEFAULT_AUTO_PAIRS = true;
    private static final int DEFAULT_TEXTWIDTH = 0;
    private static final boolean DEFAULT_MINIMAP = false;
    private static final int DEFAULT_MINIMAP_WIDTH = 84;
    private static final double DEFAULT_LIMELIGHT_COEFFICIENT = 0.5;
    private static final int DEFAULT_LIMELIGHT_PARAGRAPH_SPAN = 0;
    private static final boolean DEFAULT_MULTI_SELECTION_ENABLED = true;
    private static final boolean DEFAULT_MARKDOWN_PREVIEW_SCROLL_SYNC = true;
    private static final boolean DEFAULT_MARKDOWN_PREVIEW_REMOTE_IMAGES = true;
    private static final boolean DEFAULT_LSP_SEMANTIC_TOKENS_INLINE = true;
    private static final boolean DEFAULT_LSP_INLAY_HINTS_INLINE = true;
    private static final boolean DEFAULT_LSP_COMPLETION_AUTO_SHOW = true;
    private static final int DEFAULT_LSP_COMPLETION_DELAY_MS = 90;
    private static final boolean DEFAULT_LSP_COMPLETION_TRIGGER_CHARACTERS = true;
    private static final boolean DEFAULT_LSP_COMPLETION_FUZZY_MATCHING = true;
    private static final boolean DEFAULT_LSP_COMPLETION_LOCAL_WORDS = true;
    private static final boolean DEFAULT_LSP_COMPLETION_COMMIT_CHARACTERS = true;
    private static final boolean DEFAULT_UI_WHICHKEY_HINTS = true;
    private static final boolean DEFAULT_PROJECT_CONFIG_ENABLED = true;
    private static final boolean DEFAULT_PROJECT_CONFIG_ALLOW_UNSAFE = false;
    private static final boolean DEFAULT_PROJECT_CONFIG_REQUIRE_TRUSTED_FILE = true;
    private static final boolean DEFAULT_PROJECT_REPLACE_ENABLED = false;
    private static final boolean DEFAULT_PROJECT_REPLACE_PREVIEW_REQUIRED = true;
    private static final boolean DEFAULT_PROJECT_REPLACE_CONFIRM_REQUIRED = true;
    private static final boolean DEFAULT_PROJECT_REPLACE_BACKUP_ENABLED = true;
    private static final String DEFAULT_PROJECT_REPLACE_SCOPE = "workspace";
    private static final boolean DEFAULT_TREE_DELETE_PROTECT_CRITICAL = true;
    private static final boolean DEFAULT_GIT_WORKBENCH_ENABLED = true;
    private static final boolean DEFAULT_GIT_CHANGES_ENABLED = true;
    private static final boolean DEFAULT_GIT_DIFFS_ENABLED = true;
    private static final boolean DEFAULT_GIT_STAGING_ENABLED = true;
    private static final boolean DEFAULT_GIT_CONFLICT_RESOLUTION_ENABLED = true;
    private static final boolean DEFAULT_GIT_HISTORY_ENABLED = true;
    private static final boolean DEFAULT_GIT_REMOTE_ACTIONS_ENABLED = true;
    private static final boolean DEFAULT_GIT_PANEL_PRESENTATION_ENABLED = true;
    private static final boolean DEFAULT_GIT_AUTO_REFRESH_ENABLED = true;
    private static final int DEFAULT_GIT_AUTO_REFRESH_INTERVAL_MS = 1500;
    private static final boolean DEFAULT_GITHUB_REVIEW_ENABLED = false;
    private static final boolean DEFAULT_GITHUB_REVIEW_CONSENT_GRANTED = false;
    private static final boolean DEFAULT_UPDATES_ENABLED = false;
    private static final boolean DEFAULT_UPDATES_CONSENT_GRANTED = false;
    private static final String DEFAULT_UPDATES_METADATA_URL = "";
    private static final String DEFAULT_UPDATES_METADATA_PUBLIC_KEY = "";
    private static final int DEFAULT_UPDATES_CHECK_TIMEOUT_MS = 5000;
    private static final boolean DEFAULT_DEBUG_OPEN_SOURCE_ON_STOP = true;
    private static final String SHED_DIRECTORY_NAME = ".shed";
    private static final String SHED_CONFIG_NAME = "config.toml";
    private static final String PROJECT_CONFIG_NAME = ".shed.toml";
    private static final String SHED_SESSIONS_NAME = "sessions";

    private static final Map<String, ThemePalette> THEMES = new LinkedHashMap<>();
    private static final Map<String, String> THEME_ALIASES = new HashMap<>();
    private static final String[] NIB_DARK_ANSI = {
        "#232622", "#C1777D", "#98A56C", "#B89A60", "#779BAF", "#A88FAF", "#669D97", "#B9BDB6",
        "#7C8580", "#D48A90", "#AEBB79", "#CDAE6C", "#8AAFC2", "#BBA0C1", "#76AEA7", "#DDDCD2"
    };
    private static final String[] NIB_LIGHT_ANSI = {
        "#1D2B36", "#8D3342", "#526126", "#76540B", "#285D7C", "#70446F", "#17666A", "#4F5960",
        "#5C686E", "#A22F42", "#62721F", "#8A5B00", "#176594", "#82487B", "#006E74", "#303F49"
    };

    static {
        registerTheme("shed-dark", "Shed Dark",
            "#17191D", "#17191D", "#17191D", "#17191D", "#17191D", "#DDE1EB", "#ADBEF2", "#A9C995");
        registerTheme("shed-light", "Shed Light",
            "#FAFAFC", "#FAFAFC", "#FAFAFC", "#FAFAFC", "#FAFAFC", "#303743", "#365FB5", "#407340");
        THEMES.get("shed-dark").setOverrides(shedOverrides(false));
        THEMES.get("shed-light").setOverrides(shedOverrides(true));
        // Nib palette roles from https://github.com/gongahkia/nib (MIT).
        registerTheme("nib-dark", "Nib Dark",
            "#181A19", "#20231F", "#272A25", "#2D302B", "#3A272D", "#DDDCD2", "#83A8BB", "#6FA8A0");
        registerTheme("nib-light", "Nib Light",
            "#F2F1EC", "#E7E8E4", "#FAFAF7", "#DDE1E0", "#ECD5D0", "#182A38", "#285D7C", "#17666A");
        THEME_ALIASES.put("nib", "nib-dark");
        THEMES.get("nib-dark").setOverrides(nibOverrides(false));
        THEMES.get("nib-light").setOverrides(nibOverrides(true));
        // ordered by requested popularity ranking style
        registerTheme("one-dark-pro", "One Dark Pro",
            "#282C34", "#2C323C", "#3A3F4B", "#313A46", "#4B2F3A", "#ABB2BF", "#61AFEF", "#98C379");
        registerTheme("dracula", "Dracula",
            "#282A36", "#2F3140", "#3A3D4D", "#39414F", "#4B2F40", "#F8F8F2", "#BD93F9", "#F1FA8C");
        registerTheme("material-theme", "Material Theme",
            "#263238", "#2F3B46", "#37474F", "#33424D", "#4E3B40", "#EEFFFF", "#82AAFF", "#C3E88D");
        registerTheme("night-owl", "Night Owl",
            "#011627", "#0B2942", "#0D314D", "#15324A", "#4A2B3A", "#D6DEEB", "#82AAFF", "#ECC48D");
        registerTheme("ayu-mirage", "Ayu Mirage",
            "#1F2430", "#232A39", "#2A3142", "#293347", "#443240", "#CBCCC6", "#73D0FF", "#D5FF80");
        registerTheme("monokai-pro", "Monokai Pro",
            "#2D2A2E", "#363337", "#403E41", "#3A3640", "#513A46", "#FCFCFA", "#78DCE8", "#FFD866");
        registerTheme("tokyo-night", "Tokyo Night",
            "#1A1B26", "#1F2335", "#24283B", "#2A2F45", "#4A3049", "#C0CAF5", "#7AA2F7", "#9ECE6A");
        registerTheme("nord", "Nord",
            "#2E3440", "#3B4252", "#434C5E", "#4C566A", "#5E3D4D", "#D8DEE9", "#88C0D0", "#A3BE8C");
        registerTheme("gruvbox-dark", "Gruvbox Dark",
            "#282828", "#32302F", "#3C3836", "#504945", "#5D3B3B", "#EBDBB2", "#83A598", "#B8BB26");
        registerTheme("shades-of-purple", "Shades of Purple",
            "#2D2B55", "#3A376A", "#4B4679", "#4F4A87", "#6B3F66", "#FFFFFF", "#9EFFFF", "#A5FF90");
        registerTheme("palenight", "Palenight",
            "#292D3E", "#2F3347", "#343A52", "#3A3F58", "#5A3F5E", "#A6ACCD", "#82AAFF", "#C3E88D");
        registerTheme("catppuccin-mocha", "Catppuccin Mocha",
            "#1E1E2E", "#232334", "#2B2B40", "#313244", "#4B3349", "#CDD6F4", "#89B4FA", "#A6E3A1");
        registerTheme("github-dark", "GitHub Dark",
            "#0D1117", "#161B22", "#1F2630", "#263040", "#3D2F42", "#C9D1D9", "#58A6FF", "#7EE787");
        registerTheme("rose-pine", "Rosé Pine",
            "#191724", "#1F1D2E", "#26233A", "#2A273F", "#4A3046", "#E0DEF4", "#9CCFD8", "#F6C177");
        registerTheme("synthwave-84", "Synthwave '84",
            "#262335", "#2F2B45", "#3B3657", "#433D66", "#5E3B63", "#F8F8F2", "#F92AAD", "#72F1B8");
        registerTheme("cobalt2", "Cobalt2",
            "#193549", "#1F3F58", "#224969", "#2A5677", "#4B3A5E", "#FFFFFF", "#FFC600", "#3AD900");
        registerTheme("andromeda", "Andromeda",
            "#23262E", "#2B2F3A", "#343A47", "#3B4252", "#523B4F", "#D5CED9", "#9F7EFE", "#96E072");
        registerTheme("everforest-dark", "Everforest Dark",
            "#2D353B", "#343F44", "#3D484D", "#475258", "#5A464D", "#D3C6AA", "#7FBBB3", "#A7C080");
        registerTheme("kanagawa", "Kanagawa",
            "#1F1F28", "#252530", "#2A2A37", "#313142", "#483B4F", "#DCD7BA", "#7E9CD8", "#98BB6C");
        registerTheme("poimandres", "Poimandres",
            "#1B1E28", "#222633", "#2B3040", "#32394B", "#4A3F55", "#E4F0FB", "#89DDFF", "#5DE4C7");
        registerTheme("solarized-dark", "Solarized Dark",
            "#002B36", "#073642", "#0A4958", "#114B5F", "#4A3946", "#839496", "#268BD2", "#859900");
        registerTheme("noctis", "Noctis",
            "#1B1F2B", "#22283A", "#2A3246", "#313B53", "#4A3F5A", "#C5CDD9", "#82AAFF", "#ECC48D");
        registerTheme("oxocarbon-dark", "Oxocarbon Dark",
            "#161616", "#1E1E1E", "#262626", "#2E2E2E", "#3A2E3A", "#DDE1E6", "#78A9FF", "#42BE65");
        registerTheme("vesper", "Vesper",
            "#101010", "#161616", "#1E1E1E", "#262626", "#39293A", "#D5D5D5", "#A1BDFC", "#99FFE4");
        registerTheme("sonokai", "Sonokai",
            "#2C2E34", "#33353B", "#3B3E48", "#454751", "#583B4D", "#E2E2E3", "#7FBBB3", "#B0E57C");
        registerTheme("doom-one", "Doom One",
            "#282C34", "#313640", "#3A3F4B", "#434852", "#5A3D4D", "#BBC2CF", "#51AFEF", "#98BE65");
        registerTheme("horizon", "Horizon",
            "#1C1E26", "#232530", "#2B2E3B", "#333748", "#4D3A4C", "#E0E0E0", "#E95678", "#09F7A0");
        registerTheme("papercolor-dark", "PaperColor Dark",
            "#1C1C1C", "#262626", "#303030", "#3A3A3A", "#4D3A42", "#D0D0D0", "#5FAFD7", "#87AF87");
        registerTheme("xcode-dark", "Xcode Dark",
            "#1F1F24", "#27272E", "#30303A", "#3A3A47", "#4C3A45", "#F8F8F2", "#9CDCFE", "#A6E22E");
        registerTheme("dimmed-monokai", "Dimmed Monokai",
            "#1E1E1E", "#252525", "#2C2C2C", "#333333", "#4A3843", "#B9BCBF", "#5E9CD3", "#93C763");
        registerTheme("fleet-dark", "Fleet Dark",
            "#1F2430", "#252B39", "#2D3444", "#353D50", "#4A3B4F", "#CDD3DE", "#7CC4FF", "#B8E36A");
        registerTheme("nightfox", "Nightfox",
            "#192330", "#1F2A38", "#263445", "#2E3D52", "#4A3E57", "#CDCECF", "#719CD6", "#81B29A");
        registerTheme("catppuccin-latte", "Catppuccin Latte",
            "#EFF1F5", "#E6E9EF", "#CCD0DA", "#BCC0CC", "#EBA0AC", "#4C4F69", "#1E66F5", "#40A02B");
        registerTheme("catppuccin-frappe", "Catppuccin Frappé",
            "#303446", "#292C3C", "#414559", "#51576D", "#5B3A4A", "#C6D0F5", "#8CAAEE", "#A6D189");
        registerTheme("catppuccin-macchiato", "Catppuccin Macchiato",
            "#24273A", "#1E2030", "#363A4F", "#494D64", "#5C3A4B", "#CAD3F5", "#8AADF4", "#A6DA95");
        registerTheme("github-light", "GitHub Light",
            "#FFFFFF", "#F6F8FA", "#EAEEF2", "#B6E3FF", "#FFCECB", "#1F2328", "#0969DA", "#1A7F37");
        registerTheme("github-dark-dimmed", "GitHub Dark Dimmed",
            "#22272E", "#2D333B", "#373E47", "#2D4C6F", "#5A3840", "#ADBAC7", "#539BF5", "#57AB5A");
        registerTheme("solarized-light", "Solarized Light",
            "#FDF6E3", "#EEE8D5", "#E5DDC4", "#D3E8F0", "#F2C6C6", "#526A73", "#268BD2", "#859900");
        registerTheme("gruvbox-light", "Gruvbox Light",
            "#FBF1C7", "#F2E5BC", "#EBDBB2", "#D5C4A1", "#F2C6B5", "#3C3836", "#458588", "#98971A");
        registerTheme("one-light", "One Light",
            "#FAFAFA", "#F0F0F0", "#E5E5E6", "#D7EAFE", "#F7D4D7", "#383A42", "#4078F2", "#50A14F");
        registerTheme("ayu-light", "Ayu Light",
            "#FAFAFA", "#F3F4F5", "#E7E8E9", "#D8EAF8", "#F8D8D8", "#575F66", "#399EE6", "#86B300");
        registerTheme("ayu-dark", "Ayu Dark",
            "#0A0E14", "#0D1017", "#11161D", "#173A5E", "#4B2932", "#B3B1AD", "#39BAE6", "#AAD94C");
        registerTheme("material-lighter", "Material Lighter",
            "#FAFAFA", "#F5F5F5", "#EEEEEE", "#D6EFFF", "#F7D4D8", "#546E7A", "#6182B8", "#91B859");
        registerTheme("material-ocean", "Material Ocean",
            "#0F111A", "#141824", "#1A1F2D", "#1D3B5C", "#4C3240", "#8F93A2", "#82AAFF", "#C3E88D");
        registerTheme("tokyo-night-storm", "Tokyo Night Storm",
            "#24283B", "#1F2335", "#292E42", "#33467C", "#5A3044", "#C0CAF5", "#7AA2F7", "#9ECE6A");
        registerTheme("tokyo-night-light", "Tokyo Night Light",
            "#CBCCD1", "#D5D6DB", "#C4C8DA", "#B6C9E5", "#E4B7C0", "#343B58", "#2E7DE9", "#587539");
        registerTheme("duskfox", "Duskfox",
            "#232136", "#2A273F", "#393552", "#44415A", "#4A3046", "#E0DEF4", "#C4A7E7", "#9CCFD8");
        registerTheme("carbonfox", "Carbonfox",
            "#161616", "#1E1E1E", "#262626", "#333333", "#49333A", "#F2F4F8", "#78A9FF", "#42BE65");
        registerTheme("dawnfox", "Dawnfox",
            "#F2E9DE", "#E9E0D5", "#DED3C6", "#C8E4F4", "#E9C2C4", "#575279", "#286983", "#618774");
        registerTheme("vscode-dark-modern", "VS Code Dark Modern",
            "#1F1F1F", "#181818", "#2B2B2B", "#264F78", "#5A3038", "#CCCCCC", "#0078D4", "#89D185");
        registerTheme("vscode-light-modern", "VS Code Light Modern",
            "#FFFFFF", "#F3F3F3", "#E8E8E8", "#ADD6FF", "#F7D4D7", "#3B3B3B", "#0067C0", "#107C10");
        registerTheme("jetbrains-darcula", "JetBrains Darcula",
            "#2B2B2B", "#313335", "#3C3F41", "#214283", "#5B3333", "#A9B7C6", "#589DF6", "#6A8759");
    }

    public ConfigManager() {
        this.config = new HashMap<>();
        this.defaultConfig = new HashMap<>();
        this.persistedConfig = new HashMap<>();
        this.projectConfig = new HashMap<>();
        this.projectPreviousValues = new HashMap<>();
        this.settings = new TypedSettings();
        this.activeProjectConfigFile = null;
        this.configLoadReport = "";
        this.configLoadFailed = false;
        this.configRepairs = new ArrayList<>();
        this.debugConfiguration = DebugAdapterRegistry.validate(Map.of());
        Path home = Path.of(System.getProperty("user.home"));
        this.shedDirectoryPath = home.resolve(SHED_DIRECTORY_NAME).toString();
        this.configPath = Path.of(shedDirectoryPath).resolve(SHED_CONFIG_NAME).toString();

        loadDefaults();
        loadConfig();
        try { replaceImportedThemes(importedThemeStore().load()); }
        catch (IOException | SecurityException error) { importedThemeFailure = "Installed themes could not be loaded; built-in themes remain available."; }
    }

    // Load default configuration
    private void loadDefaults() {
        config.clear();
        settings.clearDefaults();
        defineDefault("theme", DEFAULT_THEME);
        defineDefault("font.family", DEFAULT_FONT_FAMILY);
        defineDefault("font.size", DEFAULT_FONT_SIZE);
        defineDefault("ui.font.family", DEFAULT_UI_FONT_FAMILY);
        defineDefault("ui.font.size", DEFAULT_UI_FONT_SIZE);
        defineDefault("ui.zoom", DEFAULT_UI_ZOOM);
        defineDefault("ui.density", "default");
        defineDefault("ui.reduce.motion", false);
        defineDefault("agent.terminal.attach", true);
        defineDefault("agent.terminal.shed.only", false);
        defineDefault("terminal.font.family", DEFAULT_TERMINAL_FONT_FAMILY);
        defineDefault("terminal.font.size", DEFAULT_TERMINAL_FONT_SIZE);
        defineDefault("terminal.default.profile", DEFAULT_TERMINAL_DEFAULT_PROFILE);
        defineDefault("tab.size", DEFAULT_TAB_SIZE);
        defineDefault(KeymapProfile.CONFIG_KEY, DEFAULT_KEYMAP_PROFILE.configValue());
        defineDefault("line.numbers", DEFAULT_LINE_NUMBER_MODE.toConfigValue());
        defineDefault("show.current.line", DEFAULT_SHOW_CURRENT_LINE);
        defineDefault("expand.tab", DEFAULT_EXPAND_TAB);
        defineDefault("auto.indent", DEFAULT_AUTO_INDENT);
        defineDefault("highlight.search", DEFAULT_HIGHLIGHT_SEARCH);
        defineDefault("zen.mode.width", DEFAULT_ZEN_MODE_WIDTH);
        defineDefault("ruler.column", 0);
        defineDefault("list", false);
        defineDefault("session.restore.on.start", DEFAULT_SESSION_RESTORE_ON_START);
        defineDefault("session.autoload", DEFAULT_SESSION_AUTOLOAD);
        defineDefault("session.dir", defaultSessionDirectoryPath());
        defineDefault("terminal.session.restore", DEFAULT_TERMINAL_SESSION_RESTORE);
        defineDefault("terminal.shell.integration", DEFAULT_TERMINAL_SHELL_INTEGRATION);
        defineDefault("snippets.directory", defaultSnippetsDirectoryPath());
        defineDefault("workspace.index.enabled", DEFAULT_WORKSPACE_INDEX_ENABLED);
        defineDefault("large.file.threshold.mb", DEFAULT_LARGE_FILE_THRESHOLD_MB);
        defineDefault("large.file.line.threshold", DEFAULT_LARGE_FILE_LINE_THRESHOLD);
        defineDefault("large.file.preview.lines", DEFAULT_LARGE_FILE_PREVIEW_LINES);
        defineDefault("recovery.retention.max.entries", DEFAULT_RECOVERY_RETENTION_MAX_ENTRIES);
        defineDefault("recovery.retention.max.content.bytes", DEFAULT_RECOVERY_RETENTION_MAX_CONTENT_BYTES);
        defineDefault("recovery.cleanup.on.clean.exit", DEFAULT_RECOVERY_CLEANUP_ON_CLEAN_EXIT);
        defineDefault("backup.enabled", DEFAULT_BACKUP_ENABLED);
        defineDefault("backup.mode", DEFAULT_BACKUP_MODE);
        defineDefault("backup.directory", Path.of(shedDirectoryPath).resolve("backups").toString());
        defineDefault("backup.retention.count", DEFAULT_BACKUP_RETENTION_COUNT);
        defineDefault("undo.history.max.entries", DEFAULT_UNDO_HISTORY_MAX_ENTRIES);
        defineDefault("undo.history.max.bytes", DEFAULT_UNDO_HISTORY_MAX_BYTES);
        defineDefault("process.timeout.ms", DEFAULT_PROCESS_TIMEOUT_MS);
        defineDefault("process.output.max.bytes", DEFAULT_PROCESS_OUTPUT_MAX_BYTES);
        defineDefault("shell.command.enabled", DEFAULT_SHELL_COMMAND_ENABLED);
        defineDefault("shell.command.max.length", DEFAULT_SHELL_COMMAND_MAX_LENGTH);
        defineDefault("scrolloff", DEFAULT_SCROLLOFF);
        defineDefault("editor.scrollbars.visible", DEFAULT_EDITOR_SCROLLBARS_VISIBLE);
        defineDefault("ui.open_editors.visible", true);
        defineDefault("history.local.enabled", true);
        defineDefault("ui.outline.visible", false);
        defineDefault("auto.pairs", DEFAULT_AUTO_PAIRS);
        defineDefault("textwidth", DEFAULT_TEXTWIDTH);
        defineDefault("minimap", DEFAULT_MINIMAP);
        defineDefault("minimap.width", DEFAULT_MINIMAP_WIDTH);
        defineDefault("limelight.coefficient", DEFAULT_LIMELIGHT_COEFFICIENT);
        defineDefault("limelight.paragraph.span", DEFAULT_LIMELIGHT_PARAGRAPH_SPAN);
        defineDefault("multi.selection.enabled", DEFAULT_MULTI_SELECTION_ENABLED);
        defineDefault("multi.selection.max.cursors", MultiSelectionPolicy.DEFAULT_MAX_CURSORS);
        defineDefault("markdown.preview.scroll.sync", DEFAULT_MARKDOWN_PREVIEW_SCROLL_SYNC);
        defineDefault("markdown.preview.remote.images", DEFAULT_MARKDOWN_PREVIEW_REMOTE_IMAGES);
        defineDefault("ai.completion.enabled", false);
        defineDefault("agent.opencode.command", "opencode");
        defineDefault("agent.opencode.args", "acp");
        defineDefault("agent.opencode.model", "");
        defineDefault("agent.context.instructions", "AGENTS.md,AGENT.md");
        defineDefault("agent.context.rules", ".agents/skills,.shed/rules");
        defineDefault("ai.completion.delay.ms", 250);
        defineDefault("ai.completion.timeout.ms", 10000);
        LspFeatureSettings lspFeatures = LspFeatureSettings.defaults();
        defineDefault("lsp.completion.enabled", lspFeatures.completion());
        defineDefault("lsp.snippets.enabled", lspFeatures.snippets());
        defineDefault("lsp.completion.auto.show", DEFAULT_LSP_COMPLETION_AUTO_SHOW);
        defineDefault("lsp.completion.delay.ms", DEFAULT_LSP_COMPLETION_DELAY_MS);
        defineDefault("lsp.completion.trigger.characters", DEFAULT_LSP_COMPLETION_TRIGGER_CHARACTERS);
        defineDefault("lsp.completion.fuzzy.matching", DEFAULT_LSP_COMPLETION_FUZZY_MATCHING);
        defineDefault("lsp.completion.local.words", DEFAULT_LSP_COMPLETION_LOCAL_WORDS);
        defineDefault("lsp.completion.commit.characters", DEFAULT_LSP_COMPLETION_COMMIT_CHARACTERS);
        defineDefault("lsp.signature.help.enabled", lspFeatures.signatureHelp());
        defineDefault("lsp.hover.enabled", lspFeatures.hover());
        defineDefault("lsp.semantic.tokens.enabled", lspFeatures.semanticTokens());
        defineDefault("lsp.inlay.hints.enabled", lspFeatures.inlayHints());
        defineDefault("lsp.code.lens.enabled", lspFeatures.codeLens());
        defineDefault("lsp.selection.ranges.enabled", lspFeatures.selectionRanges());
        defineDefault("lsp.document.links.enabled", lspFeatures.documentLinks());
        defineDefault("lsp.document.colors.enabled", lspFeatures.documentColors());
        defineDefault("lsp.pull.diagnostics.enabled", lspFeatures.pullDiagnostics());
        defineDefault("lsp.workspace.diagnostics.enabled", lspFeatures.workspaceDiagnostics());
        defineDefault("lsp.folding.ranges.enabled", lspFeatures.foldingRanges());
        defineDefault("lsp.semantic.tokens.inline", DEFAULT_LSP_SEMANTIC_TOKENS_INLINE);
        defineDefault("lsp.inlay.hints.inline", DEFAULT_LSP_INLAY_HINTS_INLINE);
        defineDefault("lsp.definition.enabled", lspFeatures.definition());
        defineDefault("lsp.type.definition.enabled", lspFeatures.typeDefinition());
        defineDefault("lsp.implementation.enabled", lspFeatures.implementation());
        defineDefault("lsp.document.highlights.enabled", lspFeatures.documentHighlights());
        defineDefault("lsp.call.hierarchy.enabled", lspFeatures.callHierarchy());
        defineDefault("lsp.type.hierarchy.enabled", lspFeatures.typeHierarchy());
        defineDefault("lsp.references.enabled", lspFeatures.references());
        defineDefault("lsp.rename.enabled", lspFeatures.rename());
        defineDefault("lsp.code.actions.enabled", lspFeatures.codeActions());
        defineDefault("lsp.command.execution.enabled", lspFeatures.commandExecution());
        defineDefault("lsp.formatting.enabled", lspFeatures.formatting());
        defineDefault("lsp.format.on.save.enabled", false);
        defineDefault("remote.lsp.enabled", false);
        defineDefault("ui.whichkey.hints", DEFAULT_UI_WHICHKEY_HINTS);
        defineDefault("project.config.enabled", DEFAULT_PROJECT_CONFIG_ENABLED);
        defineDefault("project.config.allow.unsafe", DEFAULT_PROJECT_CONFIG_ALLOW_UNSAFE);
        defineDefault("project.config.require.trusted.file", DEFAULT_PROJECT_CONFIG_REQUIRE_TRUSTED_FILE);
        defineDefault("project.replace.enabled", DEFAULT_PROJECT_REPLACE_ENABLED);
        defineDefault("project.replace.preview.required", DEFAULT_PROJECT_REPLACE_PREVIEW_REQUIRED);
        defineDefault("project.replace.confirm.required", DEFAULT_PROJECT_REPLACE_CONFIRM_REQUIRED);
        defineDefault("project.replace.backup.enabled", DEFAULT_PROJECT_REPLACE_BACKUP_ENABLED);
        defineDefault("project.replace.backup.directory", Path.of(shedDirectoryPath).resolve("project-replace-backups").toString());
        defineDefault("project.replace.scope", DEFAULT_PROJECT_REPLACE_SCOPE);
        defineDefault("tree.delete.protect.critical", DEFAULT_TREE_DELETE_PROTECT_CRITICAL);
        defineDefault("git.workbench.enabled", DEFAULT_GIT_WORKBENCH_ENABLED);
        defineDefault("git.changes.enabled", DEFAULT_GIT_CHANGES_ENABLED);
        defineDefault("git.diffs.enabled", DEFAULT_GIT_DIFFS_ENABLED);
        defineDefault(DiffStyle.KEY, DiffStyle.AMP.value);
        defineDefault("git.staging.enabled", DEFAULT_GIT_STAGING_ENABLED);
        defineDefault("git.conflict.resolution.enabled", DEFAULT_GIT_CONFLICT_RESOLUTION_ENABLED);
        defineDefault("git.history.enabled", DEFAULT_GIT_HISTORY_ENABLED);
        defineDefault("git.remote.actions.enabled", DEFAULT_GIT_REMOTE_ACTIONS_ENABLED);
        defineDefault("git.panel.presentation.enabled", DEFAULT_GIT_PANEL_PRESENTATION_ENABLED);
        defineDefault("git.auto.refresh.enabled", DEFAULT_GIT_AUTO_REFRESH_ENABLED);
        defineDefault("git.auto.refresh.interval.ms", DEFAULT_GIT_AUTO_REFRESH_INTERVAL_MS);
        defineDefault("github.review.enabled", DEFAULT_GITHUB_REVIEW_ENABLED);
        defineDefault("github.review.consent.granted", DEFAULT_GITHUB_REVIEW_CONSENT_GRANTED);
        defineDefault("updates.enabled", DEFAULT_UPDATES_ENABLED);
        defineDefault("updates.consent.granted", DEFAULT_UPDATES_CONSENT_GRANTED);
        defineDefault("updates.metadata.url", DEFAULT_UPDATES_METADATA_URL);
        defineDefault("updates.metadata.public.key", DEFAULT_UPDATES_METADATA_PUBLIC_KEY);
        defineDefault("updates.check.timeout.ms", DEFAULT_UPDATES_CHECK_TIMEOUT_MS);
        DebugFeatureSettings debugFeatures = DebugFeatureSettings.defaults();
        defineDefault("debug.enabled", debugFeatures.enabled());
        defineDefault("debug.breakpoints.enabled", debugFeatures.breakpoints());
        defineDefault("debug.threads.enabled", debugFeatures.threads());
        defineDefault("debug.stacktrace.enabled", debugFeatures.stackTrace());
        defineDefault("debug.scopes.enabled", debugFeatures.scopes());
        defineDefault("debug.variables.enabled", debugFeatures.variables());
        defineDefault("debug.evaluate.enabled", debugFeatures.evaluate());
        defineDefault("debug.attach.enabled", debugFeatures.attach());
        defineDefault("debug.open.source.on.stop", DEFAULT_DEBUG_OPEN_SOURCE_ON_STOP);
        settings.reset();
        defaultConfig.clear();
        defaultConfig.putAll(config);
    }

    private void defineDefault(String key, Object value) {
        settings.define(key, value, settingDescription(key));
        config.put(key, settings.stringify(value));
    }

    private String settingDescription(String key) {
        return switch (key) {
            case "theme" -> "Built-in theme identifier";
            case "font.family" -> "Editor font family";
            case "font.size" -> "Editor font size";
            case "ui.font.family" -> "Application UI font family; empty uses the shared sans-serif interface font";
            case "ui.font.size" -> "Application UI font size; zero uses the shared 13-point interface size";
            case "ui.reduce.motion" -> "Reduce optional cursor, scrolling and agent motion while keeping state feedback visible";
            case "agent.terminal.attach" -> "Let a coding CLI in Shed's terminal ask to control this window (shed ctl attach); you still approve each session. Applies to new terminals";
            case "agent.terminal.shed.only" -> "Start claude and codex in Shed's terminals without their own file editing and shell tools, so they work through shed ctl where you can see it. Applies to new terminals";
            case "ui.zoom" -> "Application interface scale; Ctrl/Cmd + and Ctrl/Cmd - adjust it live; Ctrl/Cmd 0 resets it";
            case "ui.density" -> "Workbench spacing preset; independent of editor fonts and interface zoom";
            case "terminal.font.family" -> "Terminal font family";
            case "terminal.font.size" -> "Terminal font size";
            case "terminal.default.profile" -> "Default profile for newly opened terminals";
            case "tab.size" -> "Tab width in spaces";
            case "keymap.profile" -> "Input keymap profile";
            case "line.numbers" -> "Line number display mode";
            case "show.current.line" -> "Highlight the active line";
            case "expand.tab" -> "Insert spaces for tab input";
            case "auto.indent" -> "Continue indentation on new lines";
            case "highlight.search" -> "Highlight search results";
            case "zen.mode.width" -> "Preferred zen-mode content width";
            case "ruler.column" -> "Vertical ruler column, zero disables it";
            case "list" -> "Show whitespace markers";
            case "session.restore.on.start" -> "Restore the saved session at startup";
            case "session.autoload" -> "Session name loaded at startup";
            case "session.dir" -> "Directory for saved sessions";
            case "terminal.session.restore" -> "Persist terminal panel working directories and restore fresh shells";
            case "snippets.directory" -> "Directory containing VS Code-compatible JSON snippet files";
            case "workspace.index.enabled" -> "Enable persisted Git-ignore-aware workspace indexing";
            case "large.file.threshold.mb" -> "Large-file size threshold in megabytes";
            case "large.file.line.threshold" -> "Large-file line-count threshold";
            case "large.file.preview.lines" -> "Lines shown in a large-file preview";
            case "recovery.retention.max.entries" -> "Maximum retained recovery journal entries";
            case "recovery.retention.max.content.bytes" -> "Maximum retained recovery journal UTF-8 bytes";
            case "recovery.cleanup.on.clean.exit" -> "Remove recovery data only after a clean exit";
            case "backup.enabled" -> "Create local versioned backups while editing";
            case "backup.mode" -> "Backup timing: idle or save-only";
            case "backup.directory" -> "Directory for local versioned backups";
            case "backup.retention.count" -> "Maximum retained backups per source file";
            case "undo.history.max.entries" -> "Maximum retained undo and redo edits per buffer";
            case "undo.history.max.bytes" -> "Maximum estimated retained undo and redo payload bytes per buffer";
            case "process.timeout.ms" -> "Timeout for helper processes";
            case "process.output.max.bytes" -> "Maximum captured helper-process output";
            case "shell.command.enabled" -> "Enable shell command execution";
            case "shell.command.max.length" -> "Maximum accepted shell command length";
            case "scrolloff" -> "Context lines retained while scrolling";
            case "history.local.enabled" -> "Retain bounded owner-private saved source versions; disabling stops future captures";
            case "ui.outline.visible" -> "Open the Outline popup when Shed starts";
            case "ui.open_editors.visible" -> "Show the open document strip with unsaved indicators and close controls";
            case "editor.scrollbars.visible" -> "Show horizontal and vertical scrollbars in editor windows";
            case "auto.pairs" -> "Insert matching brackets and quotes";
            case "textwidth" -> "Paragraph width, zero disables wrapping";
            case "minimap" -> "Persisted minimap visibility setting";
            case "minimap.width" -> "Minimap width in pixels";
            case "limelight.coefficient" -> "Background blend strength for unfocused paragraphs";
            case "limelight.paragraph.span" -> "Adjacent paragraphs retained at full brightness";
            case "multi.selection.enabled" -> "Enable multi-selection editing";
            case "multi.selection.max.cursors" -> "Maximum total cursors for multi-selection";
            case "markdown.preview.scroll.sync" -> "Synchronize Markdown preview position with its source cursor and scroll position";
            case "markdown.preview.remote.images" -> "Load bounded HTTPS images after a Markdown preview is explicitly opened";
            case "ai.completion.enabled" -> "Send bounded editor context through OpenCode for inline suggestions";
            case "agent.opencode.command" -> "Installed OpenCode executable; launched only when Connect is pressed";
            case "agent.opencode.args" -> "OpenCode ACP arguments (default: acp)";
            case "agent.context.instructions" -> "Comma-separated project instruction filenames, loaded from workspace root to active file";
            case "agent.context.rules" -> "Comma-separated skill directories for #rule references; absolute paths explicitly share external rules";
            case "agent.opencode.model" -> "Optional OpenCode provider/model; empty uses your OpenCode configuration";
            case "ai.completion.delay.ms" -> "Idle delay before an inline AI suggestion (100–5000 ms)";
            case "ai.completion.timeout.ms" -> "Deadline for an inline AI suggestion (100–30000 ms)";
            case "lsp.completion.enabled" -> "Enable LSP completion requests";
            case "lsp.snippets.enabled" -> "Advertise LSP snippet-completion support";
            case "lsp.completion.auto.show" -> "Show completion suggestions while typing";
            case "lsp.completion.delay.ms" -> "Idle delay before automatic completion requests";
            case "lsp.completion.trigger.characters" -> "Request completion after server-advertised trigger characters";
            case "lsp.completion.fuzzy.matching" -> "Fuzzy-filter and rank completion labels";
            case "lsp.completion.local.words" -> "Include cached words from open buffers when LSP results are unavailable";
            case "lsp.completion.commit.characters" -> "Accept a completion when its server-provided commit character is typed";
            case "lsp.signature.help.enabled" -> "Enable LSP signature-help requests";
            case "lsp.hover.enabled" -> "Enable LSP hover requests";
            case "lsp.semantic.tokens.enabled" -> "Enable LSP semantic-token requests";
            case "lsp.inlay.hints.enabled" -> "Enable LSP inlay-hint requests";
            case "lsp.semantic.tokens.inline" -> "Render available LSP semantic tokens in the editor";
            case "lsp.inlay.hints.inline" -> "Render available LSP inlay hints in the editor";
            case "lsp.definition.enabled" -> "Enable LSP definition requests";
            case "lsp.type.definition.enabled" -> "Enable LSP type-definition requests";
            case "lsp.implementation.enabled" -> "Enable LSP implementation requests";
            case "lsp.document.highlights.enabled" -> "Enable LSP document-highlight requests";
            case "lsp.call.hierarchy.enabled" -> "Enable LSP call-hierarchy requests";
            case "lsp.type.hierarchy.enabled" -> "Enable LSP type-hierarchy requests";
            case "lsp.references.enabled" -> "Enable LSP reference requests";
            case "lsp.rename.enabled" -> "Enable LSP rename requests";
            case "lsp.code.actions.enabled" -> "Enable LSP code-action requests";
            case "lsp.command.execution.enabled" -> "Enable LSP execute-command requests";
            case "lsp.formatting.enabled" -> "Enable LSP document-formatting requests";
            case "lsp.format.on.save.enabled" -> "Format with LSP before saving; failed formatting leaves the buffer unsaved";
            case "remote.lsp.enabled" -> "Run explicitly configured LSP servers through connected SSH/container/WSL workspaces or an already running Dev Container";
            case "ui.whichkey.hints" -> "Show prefix-key hint overlays";
            case "project.config.enabled" -> "Enable project-local configuration";
            case "project.config.allow.unsafe" -> "Allow unsafe project-local keys";
            case "project.config.require.trusted.file" -> "Require trusted project configuration files";
            case "project.replace.enabled" -> "Enable project-wide replacement commands";
            case "project.replace.preview.required" -> "Require an in-memory preview before project replacement";
            case "project.replace.confirm.required" -> "Require the explicit apply confirm argument";
            case "project.replace.backup.enabled" -> "Create retained backups before project replacement";
            case "project.replace.backup.directory" -> "Directory for project replacement backups";
            case "project.replace.scope" -> "Project replacement scope";
            case "tree.delete.protect.critical" -> "Protect critical paths from tree deletion";
            case "git.workbench.enabled" -> "Enable the graphical read-only Git changes workbench";
            case "git.changes.enabled" -> "Enable the graphical Git changes document";
            case "git.diffs.enabled" -> "Enable graphical Git diff and hunk navigation";
            case DiffStyle.KEY -> "Choose how Local History, Live Changes, and Git diffs align repeated lines";
            case "git.staging.enabled" -> "Enable Git index staging and unstaging commands";
            case "git.conflict.resolution.enabled" -> "Enable the graphical Git conflict-resolution document";
            case "git.history.enabled" -> "Enable the graphical Git history document";
            case "git.remote.actions.enabled" -> "Enable explicit Fetch, Pull, and Push controls in Git history";
            case "git.panel.presentation.enabled" -> "Enable graphical Git workbench documents";
            case "git.auto.refresh.enabled" -> "Refresh the visible Git Changes panel when the repository state changes";
            case "git.auto.refresh.interval.ms" -> "Git Changes panel polling interval while visible";
            case "github.review.enabled" -> "Enable explicit GitHub review integration actions";
            case "github.review.consent.granted" -> "Record explicit GitHub review integration consent";
            case "updates.enabled" -> "Enable automatic signed update metadata checks only with consent";
            case "updates.consent.granted" -> "Record explicit consent for automatic update metadata checks";
            case "updates.metadata.url" -> "HTTPS endpoint for signed update metadata; empty disables checks";
            case "updates.metadata.public.key" -> "Base64 Ed25519 SubjectPublicKeyInfo used to verify update metadata";
            case "updates.check.timeout.ms" -> "Connect and request timeout for an explicit update metadata check";
            case "debug.enabled" -> "Enable explicit debug-session planning";
            case "debug.breakpoints.enabled" -> "Enable debug breakpoint configuration";
            case "debug.threads.enabled" -> "Enable debug thread presentation";
            case "debug.stacktrace.enabled" -> "Enable debug stack-trace presentation";
            case "debug.scopes.enabled" -> "Enable debug scope presentation";
            case "debug.variables.enabled" -> "Enable debug variable presentation";
            case "debug.evaluate.enabled" -> "Enable debug expression evaluation";
            case "debug.attach.enabled" -> "Enable debug attach planning";
            case "debug.open.source.on.stop" -> "Open the selected local source frame when debugging pauses";
            default -> key;
        };
    }

    private void loadConfig() {
        persistedConfig.clear();
        configLoadFailed = false;
        configRepairs.clear();
        Path path = Path.of(configPath);
        List<String> errors = new ArrayList<>();
        Map<String, Object> parsed;
        try {
            parsed = parseTomlConfig(path, errors, true, configRepairs);
        } catch (java.nio.file.NoSuchFileException error) {
            configLoadReport = "Configuration not found: " + path
                + "\nSafe defaults are active. Run :config save to create it.";
            return;
        } catch (IOException | SecurityException error) {
            errors.add("read failed: " + loadErrorMessage(error));
            parsed = Map.of();
        }
        if (!errors.isEmpty()) {
            configLoadFailed = true;
            configLoadReport = configRecoveryReport(path, errors);
            return;
        }
        debugConfiguration = DebugAdapterRegistry.validate(parsed);
        for (Map.Entry<String, Object> entry : parsed.entrySet()) {
            settings.apply(entry.getKey(), entry.getValue());
            String value = settings.stringify(entry.getValue());
            persistedConfig.put(entry.getKey(), value);
            config.put(entry.getKey(), value);
        }
        configLoadReport = configRepairs.isEmpty() ? "Configuration loaded: " + path : configRepairReport(path);
    }

    private Map<String, Object> parseTomlConfig(Path path, List<String> errors, boolean validateDebug) throws IOException {
        return parseTomlConfig(path, errors, validateDebug, null);
    }

    private Map<String, Object> parseTomlConfig(Path path, List<String> errors, boolean validateDebug,
                                                  List<ConfigRepair> repairs) throws IOException {
        TomlParseResult result = Toml.parse(path);
        for (TomlParseError error : result.errors()) {
            errors.add(tomlLocation(error.position()) + error.getMessage());
        }
        if (!errors.isEmpty()) {
            return Map.of();
        }
        String versionError = ConfigSchema.versionError(result);
        if (versionError != null) {
            errors.add(tomlLocation(result.inputPositionOf(ConfigSchema.VERSION_KEY)) + versionError);
        }
        if (!errors.isEmpty()) {
            return Map.of();
        }
        Map<String, Object> parsed = new LinkedHashMap<>();
        for (Map.Entry<List<String>, Object> entry : result.entryPathSet()) {
            if (ConfigSchema.isVersionEntry(entry.getKey())) {
                continue;
            }
            String key = String.join(".", entry.getKey());
            Object value = entry.getValue();
            if (key.equals("ui.density") && (!(value instanceof String density) || UiDensity.parse(density) == null)) {
                if (repairs != null) repairs.add(new ConfigRepair(key,
                    value instanceof String || value instanceof Number || value instanceof Boolean ? String.valueOf(value) : "unsupported value", "default"));
                value = "default";
            }
            if (!(value instanceof String || value instanceof Long || value instanceof Double || value instanceof Boolean)) {
                errors.add(tomlLocation(result.inputPositionOf(entry.getKey()))
                    + "unsupported TOML value for " + key + fallbackDescription(key));
                continue;
            }
            String validationError = settings.validateToml(key, value);
            if (validationError == null && value instanceof String fontFamily) {
                FontFamilyCatalog.Resolution repair = fontFamilyRepair(key, fontFamily);
                if (repair != null && repair.repaired()) {
                    value = repair.family();
                    if (repairs != null) {
                        repairs.add(new ConfigRepair(key, fontFamily.trim(), repair.family()));
                    }
                }
            }
            if (validationError == null) {
                validationError = fontFamilyValidationError(key, value instanceof String ? (String) value : null);
            }
            if (key.startsWith("formatter.") && key.endsWith(".format.on.save")) {
                validationError = value instanceof Boolean ? FormatterPolicy.validateConfig(key, Boolean.toString((Boolean) value)) : key + " must be a TOML boolean";
            } else if (validationError == null && key.startsWith("formatter.")) {
                validationError = value instanceof String ? FormatterPolicy.validateConfig(key, (String) value) : key + " must be a TOML string";
            }
            if (validationError == null && KeymapOverlay.isKeybindKey(key)) {
                validationError = value instanceof String ? KeymapOverlay.validate(key, (String) value) : key + " must be a TOML string";
            }
            if (validationError != null) {
                errors.add(tomlLocation(result.inputPositionOf(entry.getKey())) + validationError + fallbackDescription(key));
                continue;
            }
            try {
                parsed.put(normalizePersistedKey(key), value);
            } catch (IOException error) {
                errors.add(tomlLocation(result.inputPositionOf(entry.getKey())) + error.getMessage() + fallbackDescription(key));
            }
        }
        // A local-provider opt-in must not silently become an OpenCode opt-in.
        // Remove obsolete keys before persistence so enabling completion again survives reload.
        boolean legacyCompletion = false;
        for (String key : List.of("ai.completion.endpoint", "ai.completion.model")) {
            if (parsed.remove(key) != null) {
                legacyCompletion = true;
                if (repairs != null) {
                    repairs.add(new ConfigRepair(key, "legacy local completion setting",
                        "removed; enable ai.completion.enabled explicitly to use OpenCode"));
                }
            }
        }
        if (legacyCompletion) parsed.put("ai.completion.enabled", false);
        if (validateDebug) {
            DebugAdapterRegistry.Validation debug = DebugAdapterRegistry.validate(parsed);
            for (DebugAdapterRegistry.Error error : debug.errors()) {
                errors.add(tomlLocation(debugTomlPosition(result, error.key())) + error.message() + fallbackDescription(error.key()));
            }
        }
        return parsed;
    }

    private TomlPosition debugTomlPosition(TomlParseResult result, String key) {
        for (Map.Entry<List<String>, Object> entry : result.entryPathSet()) {
            if (key.equals(String.join(".", entry.getKey()))) return result.inputPositionOf(entry.getKey());
        }
        return null;
    }

    private String fallbackDescription(String key) {
        if (reloadFallbackConfig != null) {
            String retained = reloadFallbackConfig.get(key);
            return retained == null ? " (active fallback: no override)" : " (active fallback: " + retained + ")";
        }
        Object typedValue = settings.activeValue(key);
        if (typedValue != null) {
            return " (active fallback: " + settings.stringify(typedValue) + ")";
        }
        String value = config.get(key);
        return value == null ? " (active fallback: no override)" : " (active fallback: " + value + ")";
    }

    private String tomlLocation(TomlPosition position) {
        return position == null ? "" : "line " + position.line() + ", column " + position.column() + ": ";
    }

    private String loadErrorMessage(Exception error) {
        String message = error.getMessage();
        return (message == null || message.isBlank()) ? error.getClass().getSimpleName() : message;
    }

    private String configRecoveryReport(Path path, List<String> errors) {
        StringBuilder report = new StringBuilder("Configuration recovery: ").append(path)
            .append("\nInvalid configuration was preserved unchanged.\nSafe defaults are active.\n\nValidation:");
        for (String error : errors) {
            report.append("\n- ").append(error);
        }
        return report.append("\n\nRemediation: correct the listed line(s), then run :reload.").toString();
    }

    private String configRepairReport(Path path) {
        StringBuilder report = new StringBuilder("Configuration self-healed: ").append(path)
            .append("\nThe file remains unchanged. Runtime corrections:");
        for (ConfigRepair repair : configRepairs) {
            report.append("\n- ").append(repair.key()).append(": \"").append(repair.requested())
                .append("\" -> \"").append(repair.resolved()).append("\"");
        }
        return report.append("\n\nRemediation: review the corrections, then run :config heal to write them to disk. ")
            .append("Edit the file and run :reload to choose a different value.").toString();
    }

    // Get color setting
    public Color getColor(String mode) {
        String key = "color." + mode.toLowerCase();
        if (config.containsKey(key)) {
            return decodeColor(config.get(key), colorForMode(activeTheme(), mode));
        }
        return colorForMode(activeTheme(), mode);
    }

    private Color colorForMode(ThemePalette theme, String mode) {
        switch (mode.toLowerCase()) {
            case "insert":
                return theme.insert;
            case "command":
            case "search":
                return theme.command;
            case "visual":
            case "visual_line":
            case "visual_block":
                return theme.visual;
            case "replace":
                return theme.replace;
            case "normal":
            default:
                return theme.normal;
        }
    }

    // Get normal mode color
    public Color getNormalColor() {
        return getColor("normal");
    }

    // Get insert mode color
    public Color getInsertColor() {
        return getColor("insert");
    }

    // Get command mode color
    public Color getCommandColor() {
        return getColor("command");
    }

    // Get visual mode color
    public Color getVisualColor() {
        ThemePalette theme = activeTheme();
        String key = "color.visual";
        if (config.containsKey(key)) {
            return decodeColor(config.get(key), theme.visual);
        }
        return theme.visual;
    }

    // Get replace mode color
    public Color getReplaceColor() {
        return getColor("replace");
    }

    public Color getEditorForeground() {
        return getUiColor("ui.foreground", activeTheme().foreground);
    }

    Color getRaisedSurfaceColor() {
        ThemePalette theme = activeTheme();
        return theme.overrides.getOrDefault("theme.surface.elevated", blend(theme.normal, theme.foreground, 0.07));
    }

    Color getFloatingSurfaceColor() {
        ThemePalette theme = activeTheme();
        return theme.overrides.getOrDefault("theme.surface.floating", getCommandBarBackground());
    }

    Color getExplorerSurfaceColor() {
        return activeTheme().overrides.getOrDefault("theme.surface.explorer", getNormalColor());
    }

    Color getSubtleBorderColor() {
        ThemePalette theme = activeTheme();
        return theme.overrides.getOrDefault("theme.border.subtle", blend(theme.normal, theme.foreground, 0.18));
    }

    Color getMutedForegroundColor() {
        ThemePalette theme = activeTheme();
        return theme.overrides.getOrDefault("theme.foreground.muted",
            AccessibilitySupport.readableText(blend(theme.foreground, theme.normal, 0.42), theme.normal));
    }

    Color getFocusColor() {
        ThemePalette theme = activeTheme();
        return theme.overrides.getOrDefault("theme.focus", getCaretColor());
    }

    Color[] getThemeAnsiColors() {
        String[] source = switch (getThemeId()) {
            case "nib-dark" -> NIB_DARK_ANSI;
            case "nib-light" -> NIB_LIGHT_ANSI;
            default -> null;
        };
        if (source == null) return null;
        Color[] colors = new Color[source.length];
        for (int index = 0; index < source.length; index++) colors[index] = Color.decode(source[index]);
        return colors;
    }

    public Color getCaretColor() {
        return getUiColor("ui.caret", activeTheme().accent);
    }

    public Color getSelectionColor() {
        ThemePalette theme = activeTheme();
        return getUiColor("ui.selection", blend(theme.normal, theme.accent, 0.33));
    }

    public Color getSelectionTextColor() {
        if (config.containsKey("ui.selection.text")) {
            return getUiColor("ui.selection.text", activeTheme().foreground);
        }
        return getUiColor("ui.selection.text",
            AccessibilitySupport.readableText(activeTheme().foreground, getSelectionColor()));
    }

    public Color getStatusBarBackground() {
        ThemePalette theme = activeTheme();
        return getUiColor("ui.status.background", blend(theme.normal, Color.BLACK, 0.26));
    }

    public Color getStatusBarForeground() {
        return getUiColor("ui.status.foreground", activeTheme().foreground);
    }

    public Color getCommandBarBackground() {
        ThemePalette theme = activeTheme();
        return getUiColor("ui.command.background", blend(theme.command, Color.BLACK, 0.30));
    }

    public Color getCommandBarForeground() {
        return getUiColor("ui.command.foreground", activeTheme().foreground);
    }

    public Color getLineNumberBackground() {
        ThemePalette theme = activeTheme();
        return getUiColor("ui.linenumber.background", blend(theme.normal, Color.BLACK, 0.20));
    }

    public Color getLineNumberForeground() {
        ThemePalette theme = activeTheme();
        if (config.containsKey("ui.linenumber.foreground")) {
            return getUiColor("ui.linenumber.foreground", theme.foreground);
        }
        return getUiColor("ui.linenumber.foreground",
            AccessibilitySupport.readableText(blend(theme.foreground, theme.normal, 0.40), getLineNumberBackground()));
    }

    public Color getLineNumberActiveForeground() {
        return getUiColor("ui.linenumber.active", activeTheme().foreground);
    }

    public Color getCurrentLineHighlightColor() {
        ThemePalette theme = activeTheme();
        return getUiColor("ui.currentline", blend(theme.normal, theme.foreground, 0.14));
    }

    public Color getSearchHighlightColor() {
        return getUiColor("ui.search.background", new Color(0x5B8C2A));
    }

    public Color getCurrentSearchHighlightColor() {
        return getUiColor("ui.search.current.background", new Color(0xE07A5F));
    }

    public Color getSubstitutePreviewColor() {
        ThemePalette theme = activeTheme();
        return getUiColor("ui.substitute.preview", blend(theme.command, theme.accent, 0.28));
    }

    public Color getSyntaxKeywordColor() {
        return getUiColor("ui.syntax.keyword", activeTheme().accent);
    }

    public Color getSyntaxStringColor() {
        return getUiColor("ui.syntax.string", activeTheme().stringAccent);
    }

    public Color getSyntaxCommentColor() {
        ThemePalette theme = activeTheme();
        return getUiColor("ui.syntax.comment", blend(theme.foreground, theme.normal, 0.52));
    }

    public Color getSyntaxTypeColor() {
        ThemePalette theme = activeTheme();
        return getUiColor("ui.syntax.type", blend(theme.accent, theme.foreground, 0.35));
    }
    public Color getSyntaxFunctionColor() {
        ThemePalette theme = activeTheme();
        return getUiColor("ui.syntax.function", blend(theme.accent, theme.stringAccent, 0.55));
    }
    public Color getSyntaxConstantColor() {
        ThemePalette theme = activeTheme();
        return getUiColor("ui.syntax.constant", blend(theme.stringAccent, theme.foreground, 0.40));
    }
    public Color getSyntaxAnnotationColor() {
        ThemePalette theme = activeTheme();
        return getUiColor("ui.syntax.annotation", blend(theme.accent, theme.foreground, 0.50));
    }
    public Color getSyntaxNumberColor() {
        ThemePalette theme = activeTheme();
        return getUiColor("ui.syntax.number", blend(theme.accent, theme.stringAccent, 0.42));
    }

    public String getThemeId() {
        ThemePalette theme = activeTheme();
        return theme == null ? DEFAULT_THEME : theme.id;
    }

    public String getThemeDisplayName() {
        ThemePalette theme = activeTheme();
        return theme == null ? "Shed Light" : theme.displayName;
    }

    String getAuthoritativeThemeId() {
        return resolveTheme(getString("theme", DEFAULT_THEME)).id;
    }

    ThemePreviewLease previewTheme(String requestedTheme) {
        String alias = themeAlias(requestedTheme);
        if (themePreview != null || alias == null) return null;
        themePreview = new ThemePreviewLease(alias);
        return themePreview;
    }

    // A preview changes palette resolution only, never the serializable settings layers.
    final class ThemePreviewLease implements AutoCloseable {
        private String theme;

        private ThemePreviewLease(String theme) { this.theme = theme; }

        boolean select(String requestedTheme) {
            String alias = themeAlias(requestedTheme);
            if (themePreview != this || alias == null) return false;
            theme = alias;
            return true;
        }

        int acceptAndPersist() throws IOException {
            if (themePreview != this) throw new IOException("Theme preview is no longer active");
            String previous = config.get("theme");
            Map<String, String> persistedBefore = new HashMap<>(persistedConfig);
            setTheme(theme);
            try {
                int count = persistCurrentConfig();
                close();
                return count;
            } catch (IOException error) {
                config.put("theme", previous);
                settings.applyRuntime("theme", previous);
                persistedConfig.clear();
                persistedConfig.putAll(persistedBefore);
                throw error;
            }
        }

        @Override public void close() {
            if (themePreview == this) themePreview = null;
        }
    }

    public String setTheme(String requestedTheme) {
        if (requestedTheme == null || requestedTheme.trim().isEmpty()) {
            return null;
        }
        String alias = themeAlias(requestedTheme);
        if (alias == null) {
            return null;
        }
        config.put("theme", alias);
        settings.applyRuntime("theme", alias);
        return alias;
    }

    public List<String> getThemeIds() {
        List<String> ids = new ArrayList<>(THEMES.keySet());
        ids.addAll(importedPalettes.keySet());
        return ids;
    }

    /** Built-ins retain their ordering; installed palettes follow them. */
    List<ThemePreview> getThemePreviews() {
        List<ThemePreview> previews = new ArrayList<>(THEMES.values().stream().map(ThemePalette::preview).toList());
        previews.addAll(importedPalettes.values().stream().map(ThemePalette::preview).toList());
        return List.copyOf(previews);
    }

    ImportedThemeStore importedThemeStore() { return new ImportedThemeStore(Path.of(shedDirectoryPath)); }
    ImportedTheme importedTheme(String id) { return importedThemes.get(id); }
    String importedThemeFailure() { return importedThemeFailure; }

    void replaceImportedThemes(List<ImportedTheme> themes) {
        Map<String, ImportedTheme> definitions = new LinkedHashMap<>();
        Map<String, ThemePalette> palettes = new LinkedHashMap<>();
        for (ImportedTheme theme : themes) {
            String background = theme.colors().get("normal");
            ThemePalette palette = new ThemePalette(theme.id(), theme.displayName(), background, background, background,
                background, background, theme.colors().get("foreground"), theme.colors().get("accent"), theme.colors().get("string"));
            Map<String, Color> overrides = new HashMap<>();
            theme.colors().forEach((key, value) -> { if (key.startsWith("ui.") || key.startsWith("theme.")) overrides.put(key, Color.decode(value)); });
            palette.setOverrides(overrides);
            definitions.put(theme.id(), theme);
            palettes.put(theme.id(), palette);
        }
        importedThemes = Collections.unmodifiableMap(definitions);
        importedPalettes = Collections.unmodifiableMap(palettes);
        importedThemeFailure = "";
    }

    boolean usesImportedPackage(String packageId) {
        for (String id : List.of(getThemeId(), getAuthoritativeThemeId(), resolveTheme(persistedConfig.getOrDefault("theme", "")).id)) {
            ImportedTheme theme = importedThemes.get(id);
            if (theme != null && theme.packageId().equals(packageId)) return true;
        }
        return false;
    }

    public String getThemeListText() {
        StringBuilder builder = new StringBuilder();
        builder.append("Themes\n\n");
        int index = 1;
        for (ThemePreview palette : getThemePreviews()) {
            builder.append(index++).append(". ").append(palette.id());
            if (palette.id().equals(getThemeId())) {
                builder.append("  (active)");
            }
            builder.append("\n");
        }
        builder.append("\nUse :set theme=<name> to apply.");
        return builder.toString();
    }

    // Get font family
    public String getFontFamily() {
        return getString("font.family", DEFAULT_FONT_FAMILY);
    }

    // Get font size
    public int getFontSize() {
        return getInt("font.size", DEFAULT_FONT_SIZE);
    }

    public String getUiFontFamily() {
        return getString("ui.font.family", DEFAULT_UI_FONT_FAMILY);
    }

    public int getUiFontSize() {
        return getInt("ui.font.size", DEFAULT_UI_FONT_SIZE);
    }

    public boolean getOpenEditorsVisible() { return getBoolean("ui.open_editors.visible", true); }

    public boolean getUiReduceMotion() { return getBoolean("ui.reduce.motion", false); }
    public boolean getAgentTerminalAttach() { return getBoolean("agent.terminal.attach", true); }
    public boolean getAgentTerminalShedOnly() { return getBoolean("agent.terminal.shed.only", false); }

    public double getUiZoom() {
        return UiZoom.clamp(getDouble("ui.zoom", DEFAULT_UI_ZOOM));
    }

    UiDensity getUiDensity() {
        UiDensity density = UiDensity.parse(getString("ui.density", "default"));
        return density == null ? UiDensity.DEFAULT : density;
    }

    void applyUiDensityFrom(ConfigManager source) {
        if (!shedDirectoryPath.equals(source.shedDirectoryPath)) return;
        String density = source.getUiDensity().id;
        set("ui.density", density);
        if (!density.equals(source.persistedConfig.getOrDefault("ui.density", "default"))) return;
        // Acknowledge only an already-applied density-only write, preserving local unsaved settings.
        int ours = persistedConfig.size() - (persistedConfig.containsKey("ui.density") ? 1 : 0);
        int theirs = source.persistedConfig.size() - (source.persistedConfig.containsKey("ui.density") ? 1 : 0);
        if (ours != theirs) return;
        for (Map.Entry<String, String> entry : source.persistedConfig.entrySet()) {
            if (!entry.getKey().equals("ui.density") && !java.util.Objects.equals(entry.getValue(), persistedConfig.get(entry.getKey()))) return;
        }
        String fingerprint = source.configFileFingerprint();
        if (!source.isOwnConfigFileWrite(fingerprint)) return;
        if (source.persistedConfig.containsKey("ui.density")) persistedConfig.put("ui.density", source.persistedConfig.get("ui.density"));
        else persistedConfig.remove("ui.density");
        lastWrittenConfigFingerprint = fingerprint;
        lastWrittenConfigText = source.lastWrittenConfigText;
    }

    public String getTerminalFontFamily() {
        return getString("terminal.font.family", DEFAULT_TERMINAL_FONT_FAMILY);
    }

    public int getTerminalFontSize() {
        return getInt("terminal.font.size", DEFAULT_TERMINAL_FONT_SIZE);
    }

    public String getTerminalDefaultProfile() {
        String configured = getString("terminal.default.profile", DEFAULT_TERMINAL_DEFAULT_PROFILE);
        return configured == null || configured.isBlank() ? DEFAULT_TERMINAL_DEFAULT_PROFILE : configured.trim();
    }

    public String getSnippetsDirectory() {
        String configured = getString("snippets.directory", defaultSnippetsDirectoryPath());
        String value = configured == null || configured.isBlank() ? defaultSnippetsDirectoryPath() : configured.trim();
        if (value.equals("~")) return System.getProperty("user.home");
        if (value.startsWith("~/") || value.startsWith("~\\")) return Path.of(System.getProperty("user.home"), value.substring(2)).toString();
        return value;
    }

    // Get tab size
    public int getTabSize() {
        return getInt("tab.size", DEFAULT_TAB_SIZE);
    }

    // Get line numbers preference
    public boolean getLineNumbers() {
        return getLineNumberMode() != LineNumberMode.NONE;
    }

    public LineNumberMode getLineNumberMode() {
        return LineNumberMode.fromConfigValue(getString("line.numbers", DEFAULT_LINE_NUMBER_MODE.toConfigValue()));
    }

    public void setLineNumberMode(LineNumberMode mode) {
        config.put("line.numbers", mode.toConfigValue());
        settings.applyRuntime("line.numbers", mode.toConfigValue());
    }

    public boolean getShowCurrentLine() {
        return getBoolean("show.current.line", DEFAULT_SHOW_CURRENT_LINE);
    }

    public boolean getExpandTab() {
        return getBoolean("expand.tab", DEFAULT_EXPAND_TAB);
    }

    public boolean getAutoIndent() {
        return getBoolean("auto.indent", DEFAULT_AUTO_INDENT);
    }

    public boolean getHighlightSearch() {
        return getBoolean("highlight.search", DEFAULT_HIGHLIGHT_SEARCH);
    }

    public int getZenModeWidth() {
        return getInt("zen.mode.width", DEFAULT_ZEN_MODE_WIDTH);
    }

    public int getRulerColumn() {
        return getInt("ruler.column", 0);
    }

    public boolean getShowWhitespace() {
        return getBoolean("list", false);
    }

    public boolean getSessionRestoreOnStart() {
        return getBoolean("session.restore.on.start", DEFAULT_SESSION_RESTORE_ON_START);
    }

    public String getSessionAutoloadName() {
        String configured = getString("session.autoload", DEFAULT_SESSION_AUTOLOAD);
        String trimmed = configured == null ? "" : configured.trim();
        return trimmed.isEmpty() ? DEFAULT_SESSION_AUTOLOAD : trimmed;
    }

    public String getSessionDirectory() {
        String configured = getString("session.dir", "");
        if (configured == null || configured.isBlank()) {
            return defaultSessionDirectoryPath();
        }
        return configured.trim();
    }

    public boolean getTerminalSessionRestoreEnabled() {
        return getBoolean("terminal.session.restore", DEFAULT_TERMINAL_SESSION_RESTORE);
    }

    public boolean getTerminalShellIntegrationEnabled() {
        return getBoolean("terminal.shell.integration", DEFAULT_TERMINAL_SHELL_INTEGRATION);
    }

    public boolean getWorkspaceIndexEnabled() {
        return getBoolean("workspace.index.enabled", DEFAULT_WORKSPACE_INDEX_ENABLED);
    }

    public ProjectReplacePolicy getProjectReplacePolicy() {
        return new ProjectReplacePolicy(
            getBoolean("project.replace.enabled", DEFAULT_PROJECT_REPLACE_ENABLED),
            getBoolean("project.replace.preview.required", DEFAULT_PROJECT_REPLACE_PREVIEW_REQUIRED),
            getBoolean("project.replace.confirm.required", DEFAULT_PROJECT_REPLACE_CONFIRM_REQUIRED),
            getBoolean("project.replace.backup.enabled", DEFAULT_PROJECT_REPLACE_BACKUP_ENABLED),
            getString("project.replace.backup.directory", Path.of(shedDirectoryPath).resolve("project-replace-backups").toString()),
            getString("project.replace.scope", DEFAULT_PROJECT_REPLACE_SCOPE)
        );
    }

    public long getLargeFileThresholdMb() {
        return getLong("large.file.threshold.mb", DEFAULT_LARGE_FILE_THRESHOLD_MB);
    }

    public int getLargeFileLineThreshold() {
        return getInt("large.file.line.threshold", DEFAULT_LARGE_FILE_LINE_THRESHOLD);
    }

    public int getLargeFilePreviewLines() {
        return getInt("large.file.preview.lines", DEFAULT_LARGE_FILE_PREVIEW_LINES);
    }

    public RecoveryJournal.RetentionPolicy getRecoveryRetentionPolicy() {
        return new RecoveryJournal.RetentionPolicy(
            getInt("recovery.retention.max.entries", DEFAULT_RECOVERY_RETENTION_MAX_ENTRIES),
            getInt("recovery.retention.max.content.bytes", DEFAULT_RECOVERY_RETENTION_MAX_CONTENT_BYTES)
        );
    }

    public boolean getRecoveryCleanupOnCleanExit() {
        return getBoolean("recovery.cleanup.on.clean.exit", DEFAULT_RECOVERY_CLEANUP_ON_CLEAN_EXIT);
    }

    public BackupPolicy getBackupPolicy() {
        String directory = getString("backup.directory", Path.of(shedDirectoryPath).resolve("backups").toString());
        return new BackupPolicy(getBoolean("backup.enabled", DEFAULT_BACKUP_ENABLED), directory,
            getInt("backup.retention.count", DEFAULT_BACKUP_RETENTION_COUNT),
            BackupPolicy.BackupMode.parse(getString("backup.mode", DEFAULT_BACKUP_MODE)));
    }

    public UndoHistoryPolicy getUndoHistoryPolicy() {
        return new UndoHistoryPolicy(
            getInt("undo.history.max.entries", DEFAULT_UNDO_HISTORY_MAX_ENTRIES),
            getLong("undo.history.max.bytes", DEFAULT_UNDO_HISTORY_MAX_BYTES)
        );
    }

    public int getProcessTimeoutMs() {
        return getInt("process.timeout.ms", DEFAULT_PROCESS_TIMEOUT_MS);
    }

    public int getProcessOutputMaxBytes() {
        return getInt("process.output.max.bytes", DEFAULT_PROCESS_OUTPUT_MAX_BYTES);
    }

    public int getShellCommandMaxLength() {
        return getInt("shell.command.max.length", DEFAULT_SHELL_COMMAND_MAX_LENGTH);
    }
    public boolean getShellCommandEnabled() {
        return getBoolean("shell.command.enabled", DEFAULT_SHELL_COMMAND_ENABLED);
    }
    public int getScrolloff() {
        return getInt("scrolloff", DEFAULT_SCROLLOFF);
    }
    public boolean getEditorScrollbarsVisible() {
        return getBoolean("editor.scrollbars.visible", DEFAULT_EDITOR_SCROLLBARS_VISIBLE);
    }
    public boolean getAutoPairs() {
        return getBoolean("auto.pairs", DEFAULT_AUTO_PAIRS);
    }

    public boolean getMarkdownPreviewScrollSync() {
        return getBoolean("markdown.preview.scroll.sync", DEFAULT_MARKDOWN_PREVIEW_SCROLL_SYNC);
    }

    public boolean getMarkdownPreviewRemoteImages() {
        return getBoolean("markdown.preview.remote.images", DEFAULT_MARKDOWN_PREVIEW_REMOTE_IMAGES);
    }
    public int getTextWidth() {
        return getInt("textwidth", DEFAULT_TEXTWIDTH);
    }
    public boolean getMinimap() {
        return getBoolean("minimap", DEFAULT_MINIMAP);
    }

    public MultiSelectionPolicy getMultiSelectionPolicy() {
        return new MultiSelectionPolicy(
            getBoolean("multi.selection.enabled", DEFAULT_MULTI_SELECTION_ENABLED),
            getInt("multi.selection.max.cursors", MultiSelectionPolicy.DEFAULT_MAX_CURSORS)
        );
    }

    public KeymapProfile getKeymapProfile() {
        return KeymapProfile.fromConfig(getString(KeymapProfile.CONFIG_KEY, DEFAULT_KEYMAP_PROFILE.configValue()));
    }

    public LspFeatureSettings getLspFeatureSettings() {
        LspFeatureSettings defaults = LspFeatureSettings.defaults();
        return new LspFeatureSettings(
            getBoolean("lsp.completion.enabled", defaults.completion()),
            getBoolean("lsp.snippets.enabled", defaults.snippets()),
            getBoolean("lsp.signature.help.enabled", defaults.signatureHelp()),
            getBoolean("lsp.hover.enabled", defaults.hover()),
            getBoolean("lsp.semantic.tokens.enabled", defaults.semanticTokens()),
            getBoolean("lsp.inlay.hints.enabled", defaults.inlayHints()),
            getBoolean("lsp.code.lens.enabled", defaults.codeLens()),
            getBoolean("lsp.selection.ranges.enabled", defaults.selectionRanges()),
            getBoolean("lsp.document.links.enabled", defaults.documentLinks()),
            getBoolean("lsp.document.colors.enabled", defaults.documentColors()),
            getBoolean("lsp.pull.diagnostics.enabled", defaults.pullDiagnostics()),
            getBoolean("lsp.workspace.diagnostics.enabled", defaults.workspaceDiagnostics()),
            getBoolean("lsp.folding.ranges.enabled", defaults.foldingRanges()),
            getBoolean("lsp.definition.enabled", defaults.definition()),
            getBoolean("lsp.type.definition.enabled", defaults.typeDefinition()),
            getBoolean("lsp.implementation.enabled", defaults.implementation()),
            getBoolean("lsp.document.highlights.enabled", defaults.documentHighlights()),
            getBoolean("lsp.call.hierarchy.enabled", defaults.callHierarchy()),
            getBoolean("lsp.type.hierarchy.enabled", defaults.typeHierarchy()),
            getBoolean("lsp.references.enabled", defaults.references()),
            getBoolean("lsp.rename.enabled", defaults.rename()),
            getBoolean("lsp.code.actions.enabled", defaults.codeActions()),
            getBoolean("lsp.command.execution.enabled", defaults.commandExecution()),
            getBoolean("lsp.formatting.enabled", defaults.formatting())
        );
    }

    public boolean getLspFormatOnSaveEnabled() {
        return getBoolean("lsp.format.on.save.enabled", false);
    }

    public boolean getRemoteLspEnabled() {
        return getBoolean("remote.lsp.enabled", false);
    }

    public boolean getLspSemanticTokensInline() {
        return getBoolean("lsp.semantic.tokens.inline", DEFAULT_LSP_SEMANTIC_TOKENS_INLINE);
    }

    public boolean getLspCompletionAutoShow() {
        return getBoolean("lsp.completion.auto.show", DEFAULT_LSP_COMPLETION_AUTO_SHOW);
    }

    public int getLspCompletionDelayMs() {
        return Math.max(0, Math.min(1000, getInt("lsp.completion.delay.ms", DEFAULT_LSP_COMPLETION_DELAY_MS)));
    }

    public boolean getLspCompletionTriggerCharacters() {
        return getBoolean("lsp.completion.trigger.characters", DEFAULT_LSP_COMPLETION_TRIGGER_CHARACTERS);
    }

    public boolean getLspCompletionFuzzyMatching() {
        return getBoolean("lsp.completion.fuzzy.matching", DEFAULT_LSP_COMPLETION_FUZZY_MATCHING);
    }

    public boolean getLspCompletionLocalWords() {
        return getBoolean("lsp.completion.local.words", DEFAULT_LSP_COMPLETION_LOCAL_WORDS);
    }

    public boolean getLspCompletionCommitCharacters() {
        return getBoolean("lsp.completion.commit.characters", DEFAULT_LSP_COMPLETION_COMMIT_CHARACTERS);
    }

    public boolean getLspInlayHintsInline() {
        return getBoolean("lsp.inlay.hints.inline", DEFAULT_LSP_INLAY_HINTS_INLINE);
    }

    public int getMinimapWidth() {
        return Math.max(40, getInt("minimap.width", DEFAULT_MINIMAP_WIDTH));
    }

    public double getLimelightCoefficient() {
        return Math.max(0.0, Math.min(1.0, getDouble("limelight.coefficient", DEFAULT_LIMELIGHT_COEFFICIENT)));
    }

    public int getLimelightParagraphSpan() {
        return Math.max(0, getInt("limelight.paragraph.span", DEFAULT_LIMELIGHT_PARAGRAPH_SPAN));
    }

    public boolean getWhichKeyHintsEnabled() {
        return getBoolean("ui.whichkey.hints", DEFAULT_UI_WHICHKEY_HINTS);
    }

    public boolean getProjectConfigEnabled() {
        return getBoolean("project.config.enabled", DEFAULT_PROJECT_CONFIG_ENABLED);
    }

    public boolean getProjectConfigAllowUnsafe() {
        return getBoolean("project.config.allow.unsafe", DEFAULT_PROJECT_CONFIG_ALLOW_UNSAFE);
    }

    public boolean getProjectConfigRequireTrustedFile() {
        return getBoolean("project.config.require.trusted.file", DEFAULT_PROJECT_CONFIG_REQUIRE_TRUSTED_FILE);
    }

    public boolean getTreeDeleteProtectCritical() {
        return getBoolean("tree.delete.protect.critical", DEFAULT_TREE_DELETE_PROTECT_CRITICAL);
    }

    public boolean getGitWorkbenchEnabled() {
        return getBoolean("git.workbench.enabled", DEFAULT_GIT_WORKBENCH_ENABLED);
    }

    public boolean getGitChangesEnabled() {
        return getBoolean("git.changes.enabled", DEFAULT_GIT_CHANGES_ENABLED);
    }

    public boolean getGitDiffsEnabled() {
        return getBoolean("git.diffs.enabled", DEFAULT_GIT_DIFFS_ENABLED);
    }

    DiffStyle getDiffStyle() {
        var style = DiffStyle.parse(getString(DiffStyle.KEY, DiffStyle.AMP.value));
        return style == null ? DiffStyle.AMP : style;
    }

    public boolean getGitStagingEnabled() {
        return getBoolean("git.staging.enabled", DEFAULT_GIT_STAGING_ENABLED);
    }

    public boolean getGitConflictResolutionEnabled() {
        return getBoolean("git.conflict.resolution.enabled", DEFAULT_GIT_CONFLICT_RESOLUTION_ENABLED);
    }

    public boolean getGitHistoryEnabled() {
        return getBoolean("git.history.enabled", DEFAULT_GIT_HISTORY_ENABLED);
    }

    public boolean getGitRemoteActionsEnabled() {
        return getBoolean("git.remote.actions.enabled", DEFAULT_GIT_REMOTE_ACTIONS_ENABLED);
    }

    public boolean getGitPanelPresentationEnabled() {
        return getBoolean("git.panel.presentation.enabled", DEFAULT_GIT_PANEL_PRESENTATION_ENABLED);
    }

    public boolean getGitAutoRefreshEnabled() {
        return getBoolean("git.auto.refresh.enabled", DEFAULT_GIT_AUTO_REFRESH_ENABLED);
    }

    public int getGitAutoRefreshIntervalMs() {
        return Math.max(500, Math.min(60000, getInt("git.auto.refresh.interval.ms", DEFAULT_GIT_AUTO_REFRESH_INTERVAL_MS)));
    }

    public boolean getGitHubReviewEnabled() {
        return getGitHubReviewConsent().enabled();
    }

    public boolean getGitHubReviewConsentGranted() {
        return getBoolean("github.review.consent.granted", DEFAULT_GITHUB_REVIEW_CONSENT_GRANTED);
    }

    public GitHubReviewConsent.State getGitHubReviewConsent() {
        return GitHubReviewConsent.from(getBoolean("github.review.enabled", DEFAULT_GITHUB_REVIEW_ENABLED), getGitHubReviewConsentGranted());
    }

    void grantGitHubReviewConsent() throws IOException {
        persistValidatedSettings(Map.of("github.review.enabled", "true", "github.review.consent.granted", "true"));
    }

    void saveFormatterPolicy(String extension, FormatterPolicy.Mode mode, String command, String args, boolean onSave) throws IOException {
        String prefix = "formatter." + FormatterPolicy.normalizeExtension(extension) + ".";
        var changes = new LinkedHashMap<String, String>();
        changes.put(prefix + "mode", mode.name().toLowerCase(Locale.ROOT));
        changes.put(prefix + "format.on.save", Boolean.toString(onSave));
        if (mode == FormatterPolicy.Mode.EXTERNAL) {
            if (command.isBlank()) throw new IOException("Enter the formatter executable.");
            changes.put(prefix + "command", command);
            changes.put(prefix + "args", args);
        }
        for (var entry : changes.entrySet()) {
            String error = validateSettingValue(entry.getKey(), entry.getValue());
            if (error != null) throw new IOException(error);
        }
        persistValidatedSettings(changes);
    }

    private void persistValidatedSettings(Map<String, String> values) throws IOException {
        var previous = new HashMap<String, String>();
        values.forEach((key, value) -> previous.put(key, persistedConfig.put(key, value)));
        try {
            writeConfigFile();
        } catch (IOException error) {
            previous.forEach((key, value) -> {
                if (value == null) persistedConfig.remove(key);
                else persistedConfig.put(key, value);
            });
            throw error;
        }
        values.forEach((key, value) -> {
            config.put(key, value);
            settings.applyRuntime(key, value);
        });
    }

    public boolean getUpdatesEnabled() {
        return getUpdateConsent().enabled();
    }

    public boolean getUpdateConsentGranted() {
        return getBoolean("updates.consent.granted", DEFAULT_UPDATES_CONSENT_GRANTED);
    }

    public UpdateConsent.State getUpdateConsent() {
        return UpdateConsent.from(getBoolean("updates.enabled", DEFAULT_UPDATES_ENABLED), getUpdateConsentGranted());
    }

    public String getUpdateMetadataUrl() {
        return getString("updates.metadata.url", DEFAULT_UPDATES_METADATA_URL).trim();
    }

    public String getUpdateMetadataPublicKey() {
        return getString("updates.metadata.public.key", DEFAULT_UPDATES_METADATA_PUBLIC_KEY).trim();
    }

    public int getUpdateCheckTimeoutMs() {
        return getInt("updates.check.timeout.ms", DEFAULT_UPDATES_CHECK_TIMEOUT_MS);
    }

    public DebugFeatureSettings getDebugFeatureSettings() {
        DebugFeatureSettings defaults = DebugFeatureSettings.defaults();
        return new DebugFeatureSettings(getBoolean("debug.enabled", defaults.enabled()), getBoolean("debug.breakpoints.enabled", defaults.breakpoints()),
            getBoolean("debug.threads.enabled", defaults.threads()), getBoolean("debug.stacktrace.enabled", defaults.stackTrace()),
            getBoolean("debug.scopes.enabled", defaults.scopes()), getBoolean("debug.variables.enabled", defaults.variables()),
            getBoolean("debug.evaluate.enabled", defaults.evaluate()), getBoolean("debug.attach.enabled", defaults.attach()));
    }

    DebugFeatureSettings getDebugFeatureSettingsForWorkspace(Path workspace) {
        return debugFeatureSettings(debugValuesForWorkspaceOrGlobal(workspace));
    }

    public boolean getDebugOpenSourceOnStop() {
        return getBoolean("debug.open.source.on.stop", DEFAULT_DEBUG_OPEN_SOURCE_ON_STOP);
    }

    boolean getDebugOpenSourceOnStopForWorkspace(Path workspace) {
        return debugBoolean(debugValuesForWorkspaceOrGlobal(workspace), "debug.open.source.on.stop", DEFAULT_DEBUG_OPEN_SOURCE_ON_STOP);
    }

    DebugAdapterRegistry.Validation getDebugConfiguration() {
        return debugConfiguration;
    }

    /**
     * Resolves DAP declarations for exactly one workspace root without changing
     * the active editor configuration. Project declarations are executable
     * configuration, so they remain behind the existing unsafe-and-trusted
     * project-config gate.
     */
    DebugAdapterRegistry.Validation getDebugConfigurationForWorkspace(Path workspace) {
        try {
            return DebugAdapterRegistry.validate(debugValuesForWorkspace(workspace));
        } catch (IOException | RuntimeException error) {
            String detail = error.getMessage();
            if (detail == null || detail.isBlank()) detail = error.getClass().getSimpleName();
            return new DebugAdapterRegistry.Validation(debugConfiguration.registry(), debugConfiguration.configurations(), List.of(
                new DebugAdapterRegistry.Error("project", "Project debug configuration is invalid: " + detail.replace('\n', ' ').replace('\r', ' '))));
        }
    }

    public boolean isProjectConfigKeyAllowed(String key) {
        if (key == null || key.isBlank()) {
            return false;
        }
        if ("ui.density".equalsIgnoreCase(key.trim())) return false;
        if (getProjectConfigAllowUnsafe()) {
            return true;
        }
        String normalized = key.trim().toLowerCase(Locale.ROOT);
        return normalized.equals("theme")
            || normalized.equals("tab.size")
            || normalized.equals("line.numbers")
            || normalized.equals("show.current.line")
            || normalized.equals("expand.tab")
            || normalized.equals("auto.indent")
            || normalized.equals("highlight.search")
            || normalized.equals("scrolloff")
            || normalized.equals("textwidth")
            || normalized.equals("list")
            || normalized.equals("conceallevel")
            || normalized.equals("ruler.column")
            || normalized.equals("minimap")
            || normalized.startsWith("ui.")
            || normalized.startsWith("color.")
            || normalized.startsWith("font.");
    }

    public void set(String key, String value) {
        if (isSchemaVersionKey(key)) {
            return;
        }
        String normalizedKey;
        try {
            normalizedKey = normalizePersistedKey(key);
        } catch (IOException error) {
            return;
        }
        String normalizedValue = selfHealedSettingValue(normalizedKey, value == null ? "" : value);
        if (validateSettingValue(normalizedKey, normalizedValue) != null) {
            return;
        }
        config.put(normalizedKey, normalizedValue);
        settings.applyRuntime(normalizedKey, normalizedValue);
    }

    public void setAndPersist(String key, String value) throws IOException {
        if (isSchemaVersionKey(key)) {
            throw new IOException(ConfigSchema.VERSION_KEY + " is managed by Shed");
        }
        String normalizedKey = normalizePersistedKey(key);
        String normalizedValue = selfHealedSettingValue(normalizedKey, normalizePersistedValue(value == null ? "" : value));
        String validationError = validateSettingValue(normalizedKey, normalizedValue);
        if (validationError != null) {
            throw new IOException(validationError);
        }
        if ("ui.density".equals(normalizedKey)) {
            persistDensity(normalizedValue, false);
            return;
        }
        config.put(normalizedKey, normalizedValue);
        settings.applyRuntime(normalizedKey, normalizedValue);
        persistedConfig.put(normalizedKey, normalizedValue);
        writeConfigFile();
    }

    public void resetAndPersist(String key) throws IOException {
        if (isSchemaVersionKey(key)) {
            throw new IOException(ConfigSchema.VERSION_KEY + " is managed by Shed");
        }
        String normalizedKey = normalizePersistedKey(key);
        String defaultValue = settings.defaultValue(normalizedKey);
        if (defaultValue == null) {
            throw new IOException("no canonical default for " + normalizedKey);
        }
        if ("ui.density".equals(normalizedKey)) {
            persistDensity(defaultValue, true);
            return;
        }
        config.put(normalizedKey, defaultValue);
        settings.applyRuntime(normalizedKey, defaultValue);
        persistedConfig.remove(normalizedKey);
        writeConfigFile();
    }

    private void persistDensity(String value, boolean reset) throws IOException {
        String previous = persistedConfig.get("ui.density");
        if (reset) persistedConfig.remove("ui.density");
        else persistedConfig.put("ui.density", value);
        try {
            writeConfigFile();
        } catch (IOException error) {
            if (previous == null) persistedConfig.remove("ui.density");
            else persistedConfig.put("ui.density", previous);
            throw error;
        }
        config.put("ui.density", value);
        settings.applyRuntime("ui.density", value);
    }

    public void resetKeybindingAndPersist(String scope, String lhs) throws IOException {
        String key = KeymapOverlay.normalizeKey("keybind." + (scope == null ? "" : scope) + "." + (lhs == null ? "" : lhs));
        config.remove(key);
        persistedConfig.remove(key);
        writeConfigFile();
    }

    public int persistCurrentConfig() throws IOException {
        persistedConfig.clear();
        List<String> keys = new ArrayList<>(config.keySet());
        Collections.sort(keys);
        for (String key : keys) {
            if (ConfigSchema.VERSION_KEY.equals(key)) {
                continue;
            }
            String value = config.get(key);
            if (value == null) {
                continue;
            }
            String normalizedKey;
            String normalizedValue;
            try {
                normalizedKey = normalizePersistedKey(key);
                normalizedValue = normalizePersistedValue(value);
            } catch (IOException ignored) {
                continue;
            }
            if (ConfigSchema.VERSION_KEY.equals(normalizedKey)) {
                continue;
            }
            String defaultValue = defaultConfig.get(normalizedKey);
            if (defaultValue == null || !defaultValue.equals(normalizedValue)) {
                persistedConfig.put(normalizedKey, normalizedValue);
            }
        }
        writeConfigFile();
        return persistedConfig.size();
    }

    public int persistSuggestedRepairs() throws IOException {
        if (configRepairs.isEmpty()) {
            return 0;
        }
        int repaired = configRepairs.size();
        writeConfigFile();
        configRepairs.clear();
        configLoadReport = "Configuration repairs saved: " + configPath;
        return repaired;
    }

    public void reload() {
        Map<String, String> configBeforeReload = new HashMap<>(config);
        Map<String, String> defaultsBeforeReload = new HashMap<>(defaultConfig);
        Map<String, String> persistedBeforeReload = new HashMap<>(persistedConfig);
        Map<String, String> projectBeforeReload = new HashMap<>(projectConfig);
        Map<String, String> projectPreviousBeforeReload = new HashMap<>(projectPreviousValues);
        Map<String, Object> settingsBeforeReload = settings.copyValues();
        File activeProjectBeforeReload = activeProjectConfigFile;
        DebugAdapterRegistry.Validation debugBeforeReload = debugConfiguration;
        List<ConfigRepair> repairsBeforeReload = List.copyOf(configRepairs);
        reloadFallbackConfig = configBeforeReload;
        try {
            config.clear();
            projectConfig.clear();
            projectPreviousValues.clear();
            activeProjectConfigFile = null;
            loadDefaults();
            loadConfig();
        } finally {
            reloadFallbackConfig = null;
        }
        if (!configLoadFailed) {
            return;
        }
        config.clear();
        config.putAll(configBeforeReload);
        defaultConfig.clear();
        defaultConfig.putAll(defaultsBeforeReload);
        persistedConfig.clear();
        persistedConfig.putAll(persistedBeforeReload);
        projectConfig.clear();
        projectConfig.putAll(projectBeforeReload);
        projectPreviousValues.clear();
        projectPreviousValues.putAll(projectPreviousBeforeReload);
        settings.restoreValues(settingsBeforeReload);
        activeProjectConfigFile = activeProjectBeforeReload;
        debugConfiguration = debugBeforeReload;
        configRepairs.clear();
        configRepairs.addAll(repairsBeforeReload);
        configLoadReport = configLoadReport.replace("Safe defaults are active.", "Last-known-good configuration remains active.");
    }

    public String applyProjectConfigForFile(File file) {
        if (!getProjectConfigEnabled()) {
            if (activeProjectConfigFile == null) {
                return "";
            }
            restoreProjectOverrides();
            projectConfig.clear();
            projectPreviousValues.clear();
            activeProjectConfigFile = null;
            return "Project config disabled";
        }

        File localConfig = findProjectConfig(file);
        try {
            if (localConfig != null) {
                localConfig = localConfig.getCanonicalFile();
            }
        } catch (IOException ignored) {
            if (localConfig != null) {
                localConfig = localConfig.getAbsoluteFile();
            }
        }

        if ((activeProjectConfigFile == null && localConfig == null)
                || (activeProjectConfigFile != null && activeProjectConfigFile.equals(localConfig))) {
            return "";
        }

        restoreProjectOverrides();
        projectConfig.clear();
        projectPreviousValues.clear();
        activeProjectConfigFile = null;

        if (localConfig == null) {
            return "Project config cleared";
        }

        if (getProjectConfigRequireTrustedFile() && !isTrustedProjectConfigFile(localConfig)) {
            return "Project config blocked (untrusted file): " + localConfig.getAbsolutePath();
        }

        try {
            Map<String, String> parsed = parseConfigFile(localConfig);
            Map<String, String> allowed = new LinkedHashMap<>();
            int skipped = 0;
            for (Map.Entry<String, String> entry : parsed.entrySet()) {
                if (isProjectConfigKeyAllowed(entry.getKey())) {
                    allowed.put(entry.getKey(), entry.getValue());
                } else {
                    skipped++;
                }
            }
            if (parsed.isEmpty()) {
                activeProjectConfigFile = localConfig;
                return "Project config loaded: " + localConfig.getAbsolutePath() + " (no overrides)";
            }
            for (Map.Entry<String, String> entry : allowed.entrySet()) {
                String key = entry.getKey();
                if (!projectPreviousValues.containsKey(key)) {
                    projectPreviousValues.put(key, config.get(key));
                }
                projectConfig.put(key, entry.getValue());
                config.put(key, entry.getValue());
                settings.applyRuntime(key, entry.getValue());
            }
            activeProjectConfigFile = localConfig;
            if (allowed.isEmpty()) {
                return "Project config loaded: " + localConfig.getAbsolutePath() + " (all overrides blocked)";
            }
            if (skipped > 0) {
                return "Project config loaded: " + localConfig.getAbsolutePath()
                    + " (" + skipped + " key" + (skipped == 1 ? "" : "s") + " blocked)";
            }
            return "Project config loaded: " + localConfig.getAbsolutePath();
        } catch (IOException e) {
            return "Project config load failed: " + e.getMessage();
        }
    }

    public String getActiveProjectConfigPath() {
        return activeProjectConfigFile == null ? null : activeProjectConfigFile.getAbsolutePath();
    }

    private boolean getBoolean(String key, boolean defaultValue) {
        return settings.booleanValue(key, defaultValue);
    }

    private int getInt(String key, int defaultValue) {
        return settings.intValue(key, defaultValue);
    }

    private long getLong(String key, long defaultValue) {
        return settings.longValue(key, defaultValue);
    }

    private double getDouble(String key, double defaultValue) {
        return settings.doubleValue(key, defaultValue);
    }

    private String getString(String key, String defaultValue) {
        return settings.stringValue(key, defaultValue);
    }

    // Get any config value by key
    public String get(String key) {
        return config.get(key);
    }

    // Get config value with default
    public String get(String key, String defaultValue) {
        return config.getOrDefault(key, defaultValue);
    }

    public String getLspCommand(String extension) {
        return config.get("lsp." + extension + ".command");
    }

    public List<String> getAgentProviderNames() {
        return config.keySet().stream().filter(key -> key.matches("agent\\.[A-Za-z0-9_-]{1,64}\\.command"))
            .filter(key -> !config.get(key).isBlank()).map(key -> key.substring(6, key.length() - 8)).sorted().toList();
    }

    public String[] getLspArgs(String extension) {
        String raw = config.get("lsp." + extension + ".args");
        if (raw == null || raw.isBlank()) {
            return new String[0];
        }
        return ShellCommand.directCommand(raw).toArray(String[]::new);
    }

    public FormatterPolicy getFormatterPolicy(String extension) {
        return FormatterPolicy.resolve(this, extension);
    }

    List<String> getConfiguredFormatterExtensions() {
        return config.keySet().stream().filter(key -> key.startsWith("formatter."))
            .map(key -> key.split("\\.", 3)).filter(parts -> parts.length == 3)
            .map(parts -> FormatterPolicy.normalizeExtension(parts[1])).distinct().toList();
    }

    public String resolveCommandAlias(String command) {
        if (command == null || command.isBlank()) {
            return "";
        }
        String resolved = command.trim().toLowerCase(Locale.ROOT);
        Set<String> seen = new HashSet<>();
        while (seen.add(resolved)) {
            String aliased = config.get("command.alias." + resolved);
            if (aliased == null || aliased.isBlank()) {
                break;
            }
            String normalized = aliased.trim().toLowerCase(Locale.ROOT);
            int separator = normalized.indexOf(' ');
            resolved = separator >= 0 ? normalized.substring(0, separator) : normalized;
        }
        return resolved;
    }

    public List<String> getConfiguredCommandAliases() {
        List<String> aliases = new ArrayList<>();
        String prefix = "command.alias.";
        for (String key : config.keySet()) {
            if (key.startsWith(prefix) && key.length() > prefix.length()) {
                aliases.add(key.substring(prefix.length()));
            }
        }
        Collections.sort(aliases);
        return aliases;
    }

    public Map<String, String> getUserCommands() {
        Map<String, String> commands = new java.util.LinkedHashMap<>();
        String prefix = "command.user.";
        for (String key : config.keySet()) {
            if (key.startsWith(prefix) && key.length() > prefix.length()) {
                commands.put(key.substring(prefix.length()), config.get(key));
            }
        }
        return commands;
    }

    public Map<String, String> getConfiguredLspServers() {
        Map<String, String> servers = new java.util.LinkedHashMap<>();
        String prefix = "lsp.";
        String suffix = ".command";
        for (String key : config.keySet()) {
            if (key.startsWith(prefix) && key.endsWith(suffix) && key.length() > prefix.length() + suffix.length()) {
                String ext = key.substring(prefix.length(), key.length() - suffix.length());
                String cmd = config.get(key);
                String full;
                try {
                    String[] args = getLspArgs(ext);
                    full = cmd + (args.length > 0 ? " " + String.join(" ", args) : "");
                } catch (IllegalArgumentException error) {
                    full = cmd + " <invalid arguments: " + error.getMessage() + ">";
                }
                servers.put(ext, full);
            }
        }
        return servers;
    }

    String actionKeybinding(String mode, java.awt.event.KeyEvent event) {
        return KeymapOverlay.resolveAction(config, getKeymapProfile(), mode, event);
    }

    public String getKeybinding(String mode, String keySpec) {
        if (keySpec == null || keySpec.isEmpty()) {
            return null;
        }
        String normalizedMode = mode == null ? "normal" : mode.toLowerCase(Locale.ROOT);
        String normalizedKeySpec;
        try {
            normalizedKeySpec = KeymapOverlay.parseKey("keybind.normal." + keySpec).lhs();
        } catch (IllegalArgumentException error) {
            return null;
        }
        String modeSpecific = config.get("keybind." + normalizedMode + "." + normalizedKeySpec);
        if (modeSpecific != null) {
            return modeSpecific.trim();
        }
        String global = config.get("keybind.global." + normalizedKeySpec);
        if (global != null) {
            return global.trim();
        }
        return null;
    }

    // Get config file path
    public String getConfigPath() {
        return configPath;
    }

    public boolean isSchemaVersionKey(String key) {
        return ConfigSchema.VERSION_KEY.equals(key == null ? "" : key.trim());
    }

    public String validateSettingValue(String key, String value) {
        String normalizedKey = key == null ? "" : key.trim();
        String normalizedValue = selfHealedSettingValue(normalizedKey, value == null ? "" : value);
        String typedError = settings.validateRuntime(normalizedKey, normalizedValue);
        if (typedError != null) {
            return typedError;
        }
        String fontError = fontFamilyValidationError(normalizedKey, normalizedValue);
        if (fontError != null) {
            return fontError;
        }
        String formatterError = FormatterPolicy.validateConfig(normalizedKey, normalizedValue);
        if (formatterError != null) return formatterError;
        return KeymapOverlay.isKeybindKey(normalizedKey) ? KeymapOverlay.validate(normalizedKey, normalizedValue) : null;
    }

    private String fontFamilyValidationError(String key, String value) {
        if (!"font.family".equals(key) && !"ui.font.family".equals(key) && !"terminal.font.family".equals(key)) {
            return null;
        }
        if ("ui.font.family".equals(key) && (value == null || value.isBlank())) {
            return null;
        }
        if (value == null || value.isBlank()) {
            return key + " must name an installed font family";
        }
        try {
            if (FontFamilyCatalog.resolve(value) != null) {
                return null;
            }
            List<String> suggestions = FontFamilyCatalog.closest(value, 3);
            String hint = suggestions.isEmpty() ? "" : ". Closest installed families: " + String.join(", ", suggestions);
            return key + " names no installed font family: " + value.trim() + hint;
        } catch (SecurityException | java.awt.HeadlessException error) {
            return key + " could not inspect installed font families: " + loadErrorMessage(error);
        }
    }

    private FontFamilyCatalog.Resolution fontFamilyRepair(String key, String value) {
        String normalizedKey = key == null ? "" : key.trim().toLowerCase(Locale.ROOT);
        if (!"font.family".equals(normalizedKey) && !"ui.font.family".equals(normalizedKey) && !"terminal.font.family".equals(normalizedKey)) {
            return null;
        }
        if ("ui.font.family".equals(normalizedKey) && (value == null || value.isBlank())) {
            return null;
        }
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return FontFamilyCatalog.resolveRepair(value);
        } catch (SecurityException | java.awt.HeadlessException error) {
            return null;
        }
    }

    String selfHealedSettingValue(String key, String value) {
        FontFamilyCatalog.Resolution repair = fontFamilyRepair(key, value);
        return repair == null ? value : repair.family();
    }

    Set<String> typedSettingKeys() {
        return settings.keys();
    }

    List<TypedSettings.Descriptor> typedSettingDescriptors() {
        return settings.descriptors();
    }

    List<TypedSettings.Descriptor> searchTypedSettings(String query) {
        return settings.search(query);
    }

    List<KeymapOverlay.Binding> effectiveKeybindings() {
        return KeymapOverlay.effectiveBindings(config, getKeymapProfile());
    }

    String effectiveKeybindingsText(String query) {
        return KeymapOverlay.formatBindings(effectiveKeybindings(), query);
    }

    String typedSettingsReference() {
        StringBuilder reference = new StringBuilder("Shed typed settings reference\n");
        for (TypedSettings.Descriptor descriptor : settings.descriptors()) {
            reference.append("\n").append(descriptor.key()).append("\n")
                .append("Description: ").append(descriptor.description()).append("\n")
                .append("Allowed: ").append(descriptor.allowedValues()).append("\n")
                .append("Default: ").append(descriptor.defaultValue()).append("\n")
                .append("Behavior: ").append(descriptor.applyBehavior()).append("\n");
        }
        return reference.toString();
    }

    public boolean hasConfigLoadFailure() {
        return configLoadFailed;
    }

    public boolean hasConfigRepairs() {
        return !configRepairs.isEmpty();
    }

    public String getConfigLoadReport() {
        return configLoadReport;
    }

    public String getShedDirectoryPath() {
        return shedDirectoryPath;
    }



    private String defaultSnippetsDirectoryPath() {
        return Path.of(shedDirectoryPath, "snippets").toString();
    }

    // Check if config file exists
    public boolean configExists() {
        return new File(configPath).exists();
    }

    public String defaultConfigTemplate() {
        StringBuilder template = new StringBuilder("# Shed configuration (TOML)\n")
            .append("# Core defaults are listed below; see docs/CONFIG.md for descriptions and dynamic namespaces.\n")
            .append("# Remove or change any key; unspecified keys use built-in defaults.\n\n")
            .append(ConfigSchema.VERSION_KEY).append(" = ").append(ConfigSchema.VERSION).append("\n\n");
        List<String> keys = new ArrayList<>(defaultConfig.keySet());
        Collections.sort(keys);
        for (String key : keys) {
            template.append(tomlKey(key)).append(" = ").append(tomlValue(key, defaultConfig.get(key))).append("\n");
        }
        return template.append("\n# Per-project override: .shed.toml\n")
            .append("# Command alias example: \"command.alias.ww\" = \"w\"\n")
            .append("# Keybind example: \"keybind.normal.H\" = \"^\"\n")
            .append("# LSP example: \"lsp.py.command\" = \"pyright-langserver\"\n")
            .toString();
    }

    public void materializeDefaultConfig(boolean overwrite) throws IOException {
        Path path = Path.of(configPath);
        Path parent = path.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        if (overwrite) {
            Files.writeString(path, defaultConfigTemplate(), StandardCharsets.UTF_8,
                StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE);
            return;
        }
        try {
            Files.writeString(path, defaultConfigTemplate(), StandardCharsets.UTF_8,
                StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
        } catch (java.nio.file.FileAlreadyExistsException error) {
            throw new IOException("configuration exists; use :config! defaults to overwrite", error);
        }
    }

    private String defaultSessionDirectoryPath() {
        return Path.of(shedDirectoryPath).resolve(SHED_SESSIONS_NAME).toString();
    }

    private void restoreProjectOverrides() {
        for (Map.Entry<String, String> entry : projectPreviousValues.entrySet()) {
            String key = entry.getKey();
            String previous = entry.getValue();
            if (previous == null) {
                config.remove(key);
            } else {
                config.put(key, previous);
            }
        }
        syncTypedSettings();
    }

    private void syncTypedSettings() {
        settings.reset();
        for (Map.Entry<String, String> entry : config.entrySet()) {
            if (settings.knows(entry.getKey())) {
                settings.applyRuntime(entry.getKey(), entry.getValue());
            }
        }
    }

    private File findProjectConfig(File file) {
        if (file == null) {
            return null;
        }
        File cursor = file.isDirectory() ? file : file.getParentFile();
        while (cursor != null) {
            File candidate = new File(cursor, PROJECT_CONFIG_NAME);
            if (candidate.isFile()) {
                return candidate;
            }
            cursor = cursor.getParentFile();
        }
        return null;
    }

    private Map<String, String> parseConfigFile(File file) throws IOException {
        List<String> errors = new ArrayList<>();
        Map<String, Object> typed = parseTomlConfig(file.toPath(), errors, false);
        if (!errors.isEmpty()) {
            throw new IOException(String.join("; ", errors));
        }
        Map<String, String> parsed = new LinkedHashMap<>();
        for (Map.Entry<String, Object> entry : typed.entrySet()) {
            parsed.put(entry.getKey(), settings.stringify(entry.getValue()));
        }
        return parsed;
    }

    private Map<String, Object> globalDebugValues() {
        Map<String, Object> values = new LinkedHashMap<>();
        for (Map.Entry<String, String> entry : persistedConfig.entrySet()) {
            if (entry.getKey().startsWith("debug.")) values.put(entry.getKey(), entry.getValue());
        }
        return values;
    }

    private Map<String, Object> debugValuesForWorkspaceOrGlobal(Path workspace) {
        try {
            return debugValuesForWorkspace(workspace);
        } catch (IOException | RuntimeException error) {
            return globalDebugValues();
        }
    }

    private Map<String, Object> debugValuesForWorkspace(Path workspace) throws IOException {
        Map<String, Object> effective = globalDebugValues();
        if (!globalProjectConfigEnabled() || !globalProjectConfigAllowsUnsafe()) return effective;
        File projectConfigFile = workspaceDebugConfigFile(workspace);
        if (projectConfigFile == null) return effective;
        if (globalProjectConfigRequiresTrustedFile() && !isTrustedProjectConfigFile(projectConfigFile)) return effective;
        for (Map.Entry<String, String> entry : parseConfigFile(projectConfigFile).entrySet()) {
            if (entry.getKey().startsWith("debug.")) effective.put(entry.getKey(), entry.getValue());
        }
        return effective;
    }

    private static DebugFeatureSettings debugFeatureSettings(Map<String, Object> values) {
        DebugFeatureSettings defaults = DebugFeatureSettings.defaults();
        return new DebugFeatureSettings(debugBoolean(values, "debug.enabled", defaults.enabled()),
            debugBoolean(values, "debug.breakpoints.enabled", defaults.breakpoints()),
            debugBoolean(values, "debug.threads.enabled", defaults.threads()),
            debugBoolean(values, "debug.stacktrace.enabled", defaults.stackTrace()),
            debugBoolean(values, "debug.scopes.enabled", defaults.scopes()),
            debugBoolean(values, "debug.variables.enabled", defaults.variables()),
            debugBoolean(values, "debug.evaluate.enabled", defaults.evaluate()),
            debugBoolean(values, "debug.attach.enabled", defaults.attach()));
    }

    private static boolean debugBoolean(Map<String, Object> values, String key, boolean fallback) {
        Object value = values == null ? null : values.get(key);
        if (value instanceof Boolean) return (Boolean) value;
        if (value instanceof String && "true".equalsIgnoreCase((String) value)) return true;
        if (value instanceof String && "false".equalsIgnoreCase((String) value)) return false;
        return fallback;
    }

    private File workspaceDebugConfigFile(Path workspace) {
        if (workspace == null) return null;
        try {
            Path root = workspace.toAbsolutePath().normalize();
            if (!Files.isDirectory(root)) return null;
            File file = root.resolve(PROJECT_CONFIG_NAME).toFile();
            return file.isFile() ? file.getCanonicalFile() : null;
        } catch (IOException | RuntimeException error) {
            return null;
        }
    }

    private boolean globalProjectConfigEnabled() {
        return globalBoolean("project.config.enabled", DEFAULT_PROJECT_CONFIG_ENABLED);
    }

    private boolean globalProjectConfigAllowsUnsafe() {
        return globalBoolean("project.config.allow.unsafe", DEFAULT_PROJECT_CONFIG_ALLOW_UNSAFE);
    }

    private boolean globalProjectConfigRequiresTrustedFile() {
        return globalBoolean("project.config.require.trusted.file", DEFAULT_PROJECT_CONFIG_REQUIRE_TRUSTED_FILE);
    }

    private boolean globalBoolean(String key, boolean fallback) {
        String value = projectPreviousValues.containsKey(key) ? projectPreviousValues.get(key) : config.get(key);
        return value == null ? fallback : Boolean.parseBoolean(value);
    }

    private String normalizePersistedKey(String rawKey) throws IOException {
        String key = rawKey == null ? "" : rawKey.trim();
        if (key.isEmpty()) {
            throw new IOException("config key required");
        }
        if (key.indexOf('\0') >= 0 || key.indexOf('\n') >= 0 || key.indexOf('\r') >= 0 || key.indexOf('=') >= 0) {
            throw new IOException("invalid config key: " + key);
        }
        if (KeymapOverlay.isKeybindKey(key)) {
            try {
                return KeymapOverlay.normalizeKey(key);
            } catch (IllegalArgumentException error) {
                throw new IOException(error.getMessage(), error);
            }
        }
        return key;
    }

    private String normalizePersistedValue(String rawValue) throws IOException {
        String value = rawValue == null ? "" : rawValue;
        if (value.indexOf('\0') >= 0) {
            throw new IOException("config value contains null byte");
        }
        return value.replace('\r', ' ').replace('\n', ' ');
    }

    private boolean isTrustedProjectConfigFile(File file) {
        if (file == null || !file.isFile()) {
            return false;
        }
        Path path = file.toPath();
        if (!supportsPosixAttributes(path)) {
            return true;
        }
        String expectedUser = System.getProperty("user.name");
        try {
            UserPrincipal owner = Files.getOwner(path);
            if (owner != null && expectedUser != null && !expectedUser.isBlank()) {
                if (!matchesLocalUsername(owner.getName(), expectedUser)) {
                    return false;
                }
            }
        } catch (IOException | UnsupportedOperationException | SecurityException ignored) {
        }
        try {
            java.util.Set<PosixFilePermission> permissions = Files.getPosixFilePermissions(path);
            if (permissions.contains(PosixFilePermission.OTHERS_WRITE)) {
                return false;
            }
        } catch (IOException | UnsupportedOperationException | SecurityException ignored) {
        }
        return true;
    }

    private boolean supportsPosixAttributes(Path path) {
        return Files.getFileAttributeView(path, PosixFileAttributeView.class) != null;
    }

    private boolean matchesLocalUsername(String ownerName, String expectedUser) {
        if (ownerName == null || expectedUser == null) {
            return false;
        }
        String normalizedOwner = ownerName.trim().toLowerCase(Locale.ROOT);
        String normalizedExpected = expectedUser.trim().toLowerCase(Locale.ROOT);
        return normalizedOwner.equals(normalizedExpected)
            || normalizedOwner.endsWith("\\" + normalizedExpected)
            || normalizedOwner.endsWith("/" + normalizedExpected);
    }

    private void writeConfigFile() throws IOException {
        File configFile = new File(configPath);
        File parent = configFile.getParentFile();
        if (parent != null && !parent.exists()) {
            Files.createDirectories(parent.toPath());
        }
        List<String> lines = new ArrayList<>();
        lines.add("# Shed configuration (TOML)");
        lines.add("# Auto-generated by :set!, :config save, and :config heal");
        lines.add("");
        lines.add(ConfigSchema.VERSION_KEY + " = " + ConfigSchema.VERSION);
        lines.add("");
        List<String> keys = new ArrayList<>(persistedConfig.keySet());
        Collections.sort(keys);
        for (String key : keys) {
            String value = persistedConfig.get(key);
            if (value == null) {
                continue;
            }
            lines.add(tomlKey(key) + " = " + tomlValue(key, value));
        }
        Files.write(
            configFile.toPath(),
            lines,
            StandardCharsets.UTF_8,
            StandardOpenOption.CREATE,
            StandardOpenOption.TRUNCATE_EXISTING,
            StandardOpenOption.WRITE
        );
        lastWrittenConfigText = String.join(System.lineSeparator(), lines) + System.lineSeparator();
        lastWrittenConfigFingerprint = configFileFingerprint();
        if (!configRepairs.isEmpty()) {
            configRepairs.clear();
            configLoadReport = "Configuration repairs saved: " + configPath;
        }
    }

    String configFileFingerprint() {
        Path path = Path.of(configPath);
        if (!Files.isRegularFile(path)) return "missing";
        try {
            return Files.size(path) + ":" + Files.getLastModifiedTime(path);
        } catch (IOException | SecurityException error) {
            return error.getClass().getSimpleName() + ":" + String.valueOf(error.getMessage());
        }
    }

    /** A local write has already been applied; do not replay it over session runtime values. */
    boolean isOwnConfigFileWrite(String fingerprint) {
        if (!fingerprint.equals(lastWrittenConfigFingerprint) || lastWrittenConfigText == null) return false;
        try {
            // Confirm content too: an external writer may race the post-write metadata read.
            return lastWrittenConfigText.equals(Files.readString(Path.of(configPath), StandardCharsets.UTF_8));
        } catch (IOException | SecurityException error) {
            return false;
        }
    }

    private String tomlKey(String key) {
        return tomlString(key);
    }

    private String tomlValue(String key, String value) {
        String defaultValue = defaultConfig.get(key);
        if (key != null && key.startsWith("formatter.") && key.endsWith(".format.on.save")
            && ("true".equalsIgnoreCase(value) || "false".equalsIgnoreCase(value))) {
            return value.toLowerCase(Locale.ROOT);
        }
        if (defaultValue != null && ("true".equals(defaultValue) || "false".equals(defaultValue))
            && ("true".equalsIgnoreCase(value) || "false".equalsIgnoreCase(value))) {
            return value.toLowerCase(Locale.ROOT);
        }
        if (defaultValue != null && defaultValue.matches("-?\\d+") && value.matches("-?\\d+")) {
            return value;
        }
        if (defaultValue != null && defaultValue.matches("-?\\d+\\.\\d+") && value.matches("-?\\d+\\.\\d+")) {
            return value;
        }
        return tomlString(value);
    }

    private String tomlString(String value) {
        String source = value == null ? "" : value;
        StringBuilder escaped = new StringBuilder(source.length() + 2).append('"');
        for (int index = 0; index < source.length(); index++) {
            char current = source.charAt(index);
            switch (current) {
                case '\\':
                    escaped.append("\\\\");
                    break;
                case '"':
                    escaped.append("\\\"");
                    break;
                case '\b':
                    escaped.append("\\b");
                    break;
                case '\f':
                    escaped.append("\\f");
                    break;
                case '\t':
                    escaped.append("\\t");
                    break;
                default:
                    if (current < 0x20 || current == 0x7f) {
                        escaped.append(String.format("\\u%04x", (int) current));
                    } else {
                        escaped.append(current);
                    }
            }
        }
        return escaped.append('"').toString();
    }

    private Color getUiColor(String key, Color fallback) {
        String value = config.get(key);
        if (value == null || value.isBlank()) {
            return activeTheme().overrides.getOrDefault(key, fallback);
        }
        return decodeColor(value, fallback);
    }

    private static Map<String, Color> shedOverrides(boolean light) {
        String[] keys = {
            "ui.status.background", "ui.command.background", "ui.linenumber.background", "ui.linenumber.foreground",
            "ui.currentline", "ui.selection", "ui.search.background", "ui.search.current.background",
            "theme.surface.elevated", "theme.surface.floating", "theme.border.subtle", "theme.foreground.muted", "theme.surface.explorer",
            "ui.syntax.keyword", "ui.syntax.string", "ui.syntax.comment", "ui.syntax.type", "ui.syntax.function",
            "ui.syntax.constant", "ui.syntax.annotation", "ui.syntax.number"
        };
        String[] values = light ? new String[] {
            "#EFF0F4", "#F5F6F9", "#FAFAFC", "#626B7B", "#F0F2F7", "#DCE6FA", "#E7EACB", "#EBD799",
            "#EFF0F4", "#FFFFFF", "#D5D9E2", "#626B7B", "#F3F4F7",
            "#8054A3", "#407340", "#6F7888", "#91672B", "#365FB5", "#AB5447", "#8054A3", "#98622C"
        } : new String[] {
            "#1C1E23", "#202329", "#17191D", "#9BA4B6", "#232730", "#394661", "#414B35", "#625431",
            "#262932", "#1F2229", "#30343D", "#A2AABA", "#1C1E23",
            "#C5A7ED", "#A9C995", "#A2AABA", "#E3C18B", "#ADBEF2", "#E2A08D", "#C5A7ED", "#E7B58C"
        };
        Map<String, Color> overrides = new HashMap<>();
        for (int index = 0; index < keys.length; index++) overrides.put(keys[index], Color.decode(values[index]));
        return Map.copyOf(overrides);
    }

    private static Map<String, Color> nibOverrides(boolean light) {
        String[] roles = light ? new String[] {
            "#244D68", "#AFC9C3", "#172A38", "#E7E8E4", "#182A38", "#FAFAF7", "#182A38",
            "#E7E8E4", "#59656A", "#182A38", "#E4E7E4", "#DEC06C",
            "#173B59", "#17666A", "#59656A", "#536126", "#1F668E", "#77560F", "#684873", "#77560F"
        } : new String[] {
            "#C9BE83", "#3A5550", "#E5E2D8", "#20231F", "#DDDCD2", "#272A25", "#DDDCD2",
            "#20231F", "#969C97", "#DDDCD2", "#222620", "#55502F",
            "#7795A7", "#6FA8A0", "#969C97", "#A3AE72", "#95B7C8", "#C5A667", "#AF97B7", "#C5A667"
        };
        String[] keys = {
            "ui.caret", "ui.selection", "ui.selection.text", "ui.status.background", "ui.status.foreground",
            "ui.command.background", "ui.command.foreground", "ui.linenumber.background", "ui.linenumber.foreground",
            "ui.linenumber.active", "ui.currentline", "ui.substitute.preview", "ui.syntax.keyword", "ui.syntax.string",
            "ui.syntax.comment", "ui.syntax.type", "ui.syntax.function", "ui.syntax.constant", "ui.syntax.annotation",
            "ui.syntax.number"
        };
        Map<String, Color> overrides = new HashMap<>();
        for (int index = 0; index < keys.length; index++) {
            overrides.put(keys[index], Color.decode(roles[index]));
        }
        overrides.put("theme.surface.elevated", Color.decode(light ? "#E7E8E4" : "#20231F"));
        overrides.put("theme.surface.floating", Color.decode(light ? "#FAFAF7" : "#272A25"));
        overrides.put("theme.border.subtle", Color.decode(light ? "#AAA18D" : "#424A44"));
        overrides.put("theme.foreground.muted", Color.decode(light ? "#59656A" : "#969C97"));
        overrides.put("theme.focus", Color.decode(light ? "#315D78" : "#82A6B6"));
        // Swing's highlight painter keeps the editor foreground, so use Nib's
        // match and search surfaces that remain readable with that foreground.
        overrides.put("ui.search.background", Color.decode(light ? "#CAD7B4" : "#394835"));
        overrides.put("ui.search.current.background", Color.decode(light ? "#DEC06C" : "#55502F"));
        return Map.copyOf(overrides);
    }

    private ThemePalette activeTheme() {
        return resolveTheme(themePreview == null ? getString("theme", DEFAULT_THEME) : themePreview.theme);
    }

    private ThemePalette resolveTheme(String raw) {
        String alias = themeAlias(raw);
        if (alias == null) {
            alias = DEFAULT_THEME;
        }
        ThemePalette palette = importedPalettes.getOrDefault(alias, THEMES.get(alias));
        if (palette == null) {
            palette = THEMES.get(DEFAULT_THEME);
        }
        return palette;
    }

    private String themeAlias(String requested) {
        if (requested == null) return null;
        if (importedPalettes.containsKey(requested)) return requested;
        String normalized = normalizeThemeName(requested);
        String builtin = THEME_ALIASES.get(normalized);
        if (builtin != null) return builtin;
        for (ImportedTheme theme : importedThemes.values()) {
            if (normalizeThemeName(theme.displayName()).equals(normalized)) return theme.id();
        }
        return null;
    }

    private static String normalizeThemeName(String raw) {
        if (raw == null) {
            return "";
        }
        String lower = raw.toLowerCase(Locale.ROOT).trim();
        StringBuilder normalized = new StringBuilder(lower.length());
        for (int i = 0; i < lower.length(); i++) {
            char c = lower.charAt(i);
            if ((c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')) {
                normalized.append(c);
            }
        }
        return normalized.toString();
    }

    private static Color decodeColor(String hex, Color fallback) {
        if (hex == null || hex.isBlank()) {
            return fallback;
        }
        try {
            return Color.decode(hex.trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private static Color blend(Color base, Color overlay, double ratio) {
        double clampedRatio = Math.max(0.0, Math.min(1.0, ratio));
        int r = (int) Math.round(base.getRed() * (1.0 - clampedRatio) + overlay.getRed() * clampedRatio);
        int g = (int) Math.round(base.getGreen() * (1.0 - clampedRatio) + overlay.getGreen() * clampedRatio);
        int b = (int) Math.round(base.getBlue() * (1.0 - clampedRatio) + overlay.getBlue() * clampedRatio);
        return new Color(r, g, b);
    }

    private static void registerTheme(
        String id,
        String displayName,
        String normal,
        String insert,
        String command,
        String visual,
        String replace,
        String foreground,
        String accent,
        String stringAccent
    ) {
        ThemePalette palette = new ThemePalette(id, displayName, normal, insert, command, visual, replace, foreground, accent, stringAccent);
        THEMES.put(id, palette);

        THEME_ALIASES.put(normalizeThemeName(id), id);
        THEME_ALIASES.put(normalizeThemeName(displayName), id);
        THEME_ALIASES.put(normalizeThemeName(displayName.replace("'", "")), id);
    }

    private static final class ThemePalette {
        private final String id;
        private final String displayName;
        private final Color normal;
        private final Color insert;
        private final Color command;
        private final Color visual;
        private final Color replace;
        private final Color foreground;
        private final Color accent;
        private final Color stringAccent;
        private Map<String, Color> overrides = Map.of();

        private ThemePalette(
            String id,
            String displayName,
            String normal,
            String insert,
            String command,
            String visual,
            String replace,
            String foreground,
            String accent,
            String stringAccent
        ) {
            this.id = id;
            this.displayName = displayName;
            this.normal = decodeColor(normal, Color.decode(DEFAULT_COLOR_NORMAL));
            this.insert = decodeColor(insert, Color.decode(DEFAULT_COLOR_INSERT));
            this.command = decodeColor(command, Color.decode(DEFAULT_COLOR_COMMAND));
            this.visual = decodeColor(visual, Color.decode(DEFAULT_COLOR_VISUAL));
            this.replace = decodeColor(replace, Color.decode(DEFAULT_COLOR_REPLACE));
            this.foreground = decodeColor(foreground, Color.decode("#E6EDF3"));
            this.accent = decodeColor(accent, Color.decode("#58A6FF"));
            this.stringAccent = decodeColor(stringAccent, Color.decode("#7EE787"));
        }

        private void setOverrides(Map<String, Color> overrides) {
            this.overrides = Map.copyOf(overrides);
        }

        private ThemePreview preview() {
            return new ThemePreview(id, displayName, normal, insert, command, visual, replace, foreground, accent, stringAccent);
        }
    }
}

/** Immutable built-in theme colors used by the Theme Gallery. */
record ThemePreview(
    String id,
    String displayName,
    Color normal,
    Color insert,
    Color command,
    Color visual,
    Color replace,
    Color foreground,
    Color accent,
    Color stringAccent
) { }
