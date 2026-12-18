package rkcc.studio.settings;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;

/**
 * Persists and restores user-local RKCC Studio session state without touching repository files.
 */
public final class SessionPersistenceService {

    private static final String DELIM = "\t";
    private final Path sessionFilePath;

    public SessionPersistenceService() {
        this(defaultSessionPath());
    }

    public SessionPersistenceService(Path sessionFilePath) {
        this.sessionFilePath = Objects.requireNonNull(sessionFilePath, "sessionFilePath must not be null");
    }

    public static Path defaultSessionPath() {
        return Path.of(System.getProperty("user.home"), ".rkcc-studio", "session.properties");
    }

    public Path sessionFilePath() {
        return sessionFilePath;
    }

    public SessionState load(StudioSettings defaults) {
        SessionState fallback = SessionState.defaults(defaults);
        if (!Files.isRegularFile(sessionFilePath)) {
            return fallback;
        }
        Properties props = new Properties();
        try (Reader reader = Files.newBufferedReader(sessionFilePath, StandardCharsets.UTF_8)) {
            props.load(reader);
        } catch (IOException ex) {
            return fallback;
        }

        List<Path> workspaces = parsePaths(props.getProperty("workspace.roots", ""));
        List<Path> openFiles = parsePaths(props.getProperty("open.files", ""));
        String activeRaw = props.getProperty("active.file", "").trim();
        Path activeFile = activeRaw.isEmpty() ? null : Path.of(activeRaw).toAbsolutePath().normalize();

        Map<String, Integer> cursors = new LinkedHashMap<>();
        for (String key : props.stringPropertyNames()) {
            if (key.startsWith("cursor.")) {
                String pathKey = key.substring("cursor.".length());
                try {
                    cursors.put(pathKey, Math.max(0, Integer.parseInt(props.getProperty(key))));
                } catch (NumberFormatException ignored) {
                }
            }
        }

        SessionState.EditorPreferenceSnapshot advDefaults = SessionState.EditorPreferenceSnapshot.defaults();
        EditorPreferences.WhitespaceMode wsMode;
        try {
            wsMode = EditorPreferences.WhitespaceMode.valueOf(
                props.getProperty("pref.whitespaceMode", advDefaults.whitespaceMode().name()));
        } catch (IllegalArgumentException ex) {
            wsMode = advDefaults.whitespaceMode();
        }
        String fontFamily = props.getProperty("pref.fontFamily", advDefaults.fontFamily());
        if (fontFamily == null || fontFamily.isBlank()) {
            fontFamily = advDefaults.fontFamily();
        }

        SessionState.EditorPreferenceSnapshot editorPrefs = new SessionState.EditorPreferenceSnapshot(
            fontFamily.trim(),
            parseDouble(props.getProperty("pref.lineSpacing"), advDefaults.lineSpacing(), 1.0, 1.8),
            Boolean.parseBoolean(props.getProperty("pref.showLineNumbers", String.valueOf(advDefaults.showLineNumbers()))),
            Boolean.parseBoolean(props.getProperty("pref.relativeLineNumbers", String.valueOf(advDefaults.relativeLineNumbers()))),
            Boolean.parseBoolean(props.getProperty("pref.highlightCurrentLine", String.valueOf(advDefaults.highlightCurrentLine()))),
            (int) parseDouble(props.getProperty("pref.columnRuler"), advDefaults.columnRuler(), 0, 200),
            Boolean.parseBoolean(props.getProperty("pref.minimapEnabled", String.valueOf(advDefaults.minimapEnabled()))),
            (int) parseDouble(props.getProperty("pref.minimapWidth"), advDefaults.minimapWidth(), 72, 180),
            Boolean.parseBoolean(props.getProperty("pref.codeFolding", String.valueOf(advDefaults.codeFoldingEnabled()))),
            Boolean.parseBoolean(props.getProperty("pref.bracketMatching", String.valueOf(advDefaults.bracketMatchingEnabled()))),
            Boolean.parseBoolean(props.getProperty("pref.bracketColorization", String.valueOf(advDefaults.bracketColorizationEnabled()))),
            Boolean.parseBoolean(props.getProperty("pref.autoCloseBrackets", String.valueOf(advDefaults.autoCloseBracketsEnabled()))),
            Boolean.parseBoolean(props.getProperty("pref.autoIndent", String.valueOf(advDefaults.autoIndentEnabled()))),
            wsMode,
            Boolean.parseBoolean(props.getProperty("pref.indentGuides", String.valueOf(advDefaults.indentGuidesEnabled()))),
            Boolean.parseBoolean(props.getProperty("pref.stickyScroll", String.valueOf(advDefaults.stickyScrollEnabled()))),
            Boolean.parseBoolean(props.getProperty("pref.snippetsEnabled", String.valueOf(advDefaults.snippetSuggestionsEnabled()))),
            props.getProperty("pref.selectedThemeId", advDefaults.selectedThemeId()),
            Boolean.parseBoolean(props.getProperty("pref.extensionNotifications", String.valueOf(advDefaults.extensionNotificationsEnabled()))),
            Boolean.parseBoolean(props.getProperty("pref.extensionCompatWarnings", String.valueOf(advDefaults.extensionCompatibilityWarningsEnabled()))),
            props.getProperty("pref.marketplaceRegistryUrl", advDefaults.marketplaceRegistryUrl()),
            (int) parseDouble(props.getProperty("pref.marketplaceCacheTtlHours"), advDefaults.marketplaceCacheTtlHours(), 1, 168),
            Boolean.parseBoolean(props.getProperty("pref.marketplaceIncludePreReleases", String.valueOf(advDefaults.marketplaceIncludePreReleases()))),
            Boolean.parseBoolean(props.getProperty("pref.marketplaceAutoCheckUpdates", String.valueOf(advDefaults.marketplaceAutoCheckUpdates())))
        );

        return new SessionState(
            workspaces,
            openFiles,
            activeFile,
            cursors,
            Boolean.parseBoolean(props.getProperty("sidebar.visible", String.valueOf(fallback.sidebarVisible()))),
            parseDouble(props.getProperty("sidebar.width"), fallback.sidebarWidth(), 180.0, 600.0),
            Boolean.parseBoolean(props.getProperty("dock.visible", String.valueOf(fallback.dockVisible()))),
            parseDouble(props.getProperty("window.width"), fallback.windowWidth(), defaults.minimumWidth(), 4096.0),
            parseDouble(props.getProperty("window.height"), fallback.windowHeight(), defaults.minimumHeight(), 2160.0),
            Boolean.parseBoolean(props.getProperty("window.maximized", "false")),
            parseDouble(props.getProperty("pref.fontSize"), fallback.fontSize(),
                EditorPreferences.MIN_FONT_SIZE, EditorPreferences.MAX_FONT_SIZE),
            Boolean.parseBoolean(props.getProperty("pref.wordWrap", "false")),
            (int) parseDouble(props.getProperty("pref.tabWidth"), fallback.tabWidth(), 2, 8),
            Boolean.parseBoolean(props.getProperty("pref.insertSpaces", "true")),
            Boolean.parseBoolean(props.getProperty("pref.autoSave", "false")),
            Boolean.parseBoolean(props.getProperty("pref.showHiddenFiles", "false")),
            editorPrefs
        );
    }

    public void save(SessionState state) throws IOException {
        Objects.requireNonNull(state, "state must not be null");
        Path parent = sessionFilePath.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        Properties props = new Properties();
        props.setProperty("workspace.roots", joinPaths(state.workspaceFolders()));
        props.setProperty("open.files", joinPaths(state.openFiles()));
        props.setProperty("active.file", state.activeFile() != null ? state.activeFile().toString() : "");
        props.setProperty("sidebar.visible", String.valueOf(state.sidebarVisible()));
        props.setProperty("sidebar.width", String.valueOf(state.sidebarWidth()));
        props.setProperty("dock.visible", String.valueOf(state.dockVisible()));
        props.setProperty("window.width", String.valueOf(state.windowWidth()));
        props.setProperty("window.height", String.valueOf(state.windowHeight()));
        props.setProperty("window.maximized", String.valueOf(state.windowMaximized()));
        props.setProperty("pref.fontSize", String.valueOf(state.fontSize()));
        props.setProperty("pref.wordWrap", String.valueOf(state.wordWrap()));
        props.setProperty("pref.tabWidth", String.valueOf(state.tabWidth()));
        props.setProperty("pref.insertSpaces", String.valueOf(state.insertSpaces()));
        props.setProperty("pref.autoSave", String.valueOf(state.autoSave()));
        props.setProperty("pref.showHiddenFiles", String.valueOf(state.showHiddenFiles()));

        SessionState.EditorPreferenceSnapshot adv = state.editorPrefs();
        props.setProperty("pref.fontFamily", adv.fontFamily());
        props.setProperty("pref.lineSpacing", String.valueOf(adv.lineSpacing()));
        props.setProperty("pref.showLineNumbers", String.valueOf(adv.showLineNumbers()));
        props.setProperty("pref.relativeLineNumbers", String.valueOf(adv.relativeLineNumbers()));
        props.setProperty("pref.highlightCurrentLine", String.valueOf(adv.highlightCurrentLine()));
        props.setProperty("pref.columnRuler", String.valueOf(adv.columnRuler()));
        props.setProperty("pref.minimapEnabled", String.valueOf(adv.minimapEnabled()));
        props.setProperty("pref.minimapWidth", String.valueOf(adv.minimapWidth()));
        props.setProperty("pref.codeFolding", String.valueOf(adv.codeFoldingEnabled()));
        props.setProperty("pref.bracketMatching", String.valueOf(adv.bracketMatchingEnabled()));
        props.setProperty("pref.bracketColorization", String.valueOf(adv.bracketColorizationEnabled()));
        props.setProperty("pref.autoCloseBrackets", String.valueOf(adv.autoCloseBracketsEnabled()));
        props.setProperty("pref.autoIndent", String.valueOf(adv.autoIndentEnabled()));
        props.setProperty("pref.whitespaceMode", adv.whitespaceMode().name());
        props.setProperty("pref.indentGuides", String.valueOf(adv.indentGuidesEnabled()));
        props.setProperty("pref.stickyScroll", String.valueOf(adv.stickyScrollEnabled()));
        props.setProperty("pref.snippetsEnabled", String.valueOf(adv.snippetSuggestionsEnabled()));
        props.setProperty("pref.selectedThemeId", adv.selectedThemeId() == null ? "rkcc.midnight-violet" : adv.selectedThemeId());
        props.setProperty("pref.extensionNotifications", String.valueOf(adv.extensionNotificationsEnabled()));
        props.setProperty("pref.extensionCompatWarnings", String.valueOf(adv.extensionCompatibilityWarningsEnabled()));
        props.setProperty("pref.marketplaceRegistryUrl", adv.marketplaceRegistryUrl() == null ? "https://open-vsx.org" : adv.marketplaceRegistryUrl());
        props.setProperty("pref.marketplaceCacheTtlHours", String.valueOf(adv.marketplaceCacheTtlHours()));
        props.setProperty("pref.marketplaceIncludePreReleases", String.valueOf(adv.marketplaceIncludePreReleases()));
        props.setProperty("pref.marketplaceAutoCheckUpdates", String.valueOf(adv.marketplaceAutoCheckUpdates()));

        for (var entry : state.cursorOffsets().entrySet()) {
            props.setProperty("cursor." + entry.getKey(), String.valueOf(entry.getValue()));
        }

        try (Writer writer = Files.newBufferedWriter(sessionFilePath, StandardCharsets.UTF_8)) {
            props.store(writer, "RKCC Studio local session state");
        }
    }

    private static List<Path> parsePaths(String raw) {
        if (raw == null || raw.isBlank()) {
            return List.of();
        }
        List<Path> paths = new ArrayList<>();
        for (String token : raw.split(DELIM)) {
            String trimmed = token.trim();
            if (!trimmed.isEmpty()) {
                paths.add(Path.of(trimmed).toAbsolutePath().normalize());
            }
        }
        return paths;
    }

    private static String joinPaths(List<Path> paths) {
        if (paths == null || paths.isEmpty()) {
            return "";
        }
        return paths.stream().map(Path::toString).reduce((a, b) -> a + DELIM + b).orElse("");
    }

    private static double parseDouble(String raw, double fallback, double min, double max) {
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        try {
            double v = Double.parseDouble(raw.trim());
            return Double.isFinite(v) ? Math.max(min, Math.min(max, v)) : fallback;
        } catch (NumberFormatException ex) {
            return fallback;
        }
    }
}
