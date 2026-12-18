package rkcc.studio.settings;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * Snapshot of persisted desktop IDE session layout, workspace roots, open files, and editor preferences.
 */
public record SessionState(
    List<Path> workspaceFolders,
    List<Path> openFiles,
    Path activeFile,
    Map<String, Integer> cursorOffsets,
    boolean sidebarVisible,
    double sidebarWidth,
    boolean dockVisible,
    double windowWidth,
    double windowHeight,
    boolean windowMaximized,
    double fontSize,
    boolean wordWrap,
    int tabWidth,
    boolean insertSpaces,
    boolean autoSave,
    boolean showHiddenFiles,
    EditorPreferenceSnapshot editorPrefs
) {

    public record EditorPreferenceSnapshot(
        String fontFamily,
        double lineSpacing,
        boolean showLineNumbers,
        boolean relativeLineNumbers,
        boolean highlightCurrentLine,
        int columnRuler,
        boolean minimapEnabled,
        int minimapWidth,
        boolean codeFoldingEnabled,
        boolean bracketMatchingEnabled,
        boolean bracketColorizationEnabled,
        boolean autoCloseBracketsEnabled,
        boolean autoIndentEnabled,
        EditorPreferences.WhitespaceMode whitespaceMode,
        boolean indentGuidesEnabled,
        boolean stickyScrollEnabled,
        boolean snippetSuggestionsEnabled,
        String selectedThemeId,
        boolean extensionNotificationsEnabled,
        boolean extensionCompatibilityWarningsEnabled,
        String marketplaceRegistryUrl,
        int marketplaceCacheTtlHours,
        boolean marketplaceIncludePreReleases,
        boolean marketplaceAutoCheckUpdates
    ) {
        public EditorPreferenceSnapshot(
            String fontFamily,
            double lineSpacing,
            boolean showLineNumbers,
            boolean relativeLineNumbers,
            boolean highlightCurrentLine,
            int columnRuler,
            boolean minimapEnabled,
            int minimapWidth,
            boolean codeFoldingEnabled,
            boolean bracketMatchingEnabled,
            boolean bracketColorizationEnabled,
            boolean autoCloseBracketsEnabled,
            boolean autoIndentEnabled,
            EditorPreferences.WhitespaceMode whitespaceMode,
            boolean indentGuidesEnabled,
            boolean stickyScrollEnabled,
            boolean snippetSuggestionsEnabled,
            String selectedThemeId,
            boolean extensionNotificationsEnabled,
            boolean extensionCompatibilityWarningsEnabled
        ) {
            this(
                fontFamily, lineSpacing, showLineNumbers, relativeLineNumbers, highlightCurrentLine,
                columnRuler, minimapEnabled, minimapWidth, codeFoldingEnabled,
                bracketMatchingEnabled, bracketColorizationEnabled, autoCloseBracketsEnabled,
                autoIndentEnabled, whitespaceMode, indentGuidesEnabled, stickyScrollEnabled,
                snippetSuggestionsEnabled, selectedThemeId, extensionNotificationsEnabled,
                extensionCompatibilityWarningsEnabled,
                "https://open-vsx.org", 6, false, true
            );
        }

        public EditorPreferenceSnapshot(
            String fontFamily,
            double lineSpacing,
            boolean showLineNumbers,
            boolean relativeLineNumbers,
            boolean highlightCurrentLine,
            int columnRuler,
            boolean minimapEnabled,
            int minimapWidth,
            boolean codeFoldingEnabled,
            boolean bracketMatchingEnabled,
            boolean bracketColorizationEnabled,
            boolean autoCloseBracketsEnabled,
            boolean autoIndentEnabled,
            EditorPreferences.WhitespaceMode whitespaceMode,
            boolean indentGuidesEnabled,
            boolean stickyScrollEnabled,
            boolean snippetSuggestionsEnabled
        ) {
            this(
                fontFamily, lineSpacing, showLineNumbers, relativeLineNumbers, highlightCurrentLine,
                columnRuler, minimapEnabled, minimapWidth, codeFoldingEnabled,
                bracketMatchingEnabled, bracketColorizationEnabled, autoCloseBracketsEnabled,
                autoIndentEnabled, whitespaceMode, indentGuidesEnabled, stickyScrollEnabled,
                snippetSuggestionsEnabled, "rkcc.midnight-violet", true, true,
                "https://open-vsx.org", 6, false, true
            );
        }

        public static EditorPreferenceSnapshot defaults() {
            return new EditorPreferenceSnapshot(
                EditorPreferences.DEFAULT_FONT_FAMILY,
                EditorPreferences.DEFAULT_LINE_SPACING,
                true,
                false,
                true,
                0,
                true,
                EditorPreferences.DEFAULT_MINIMAP_WIDTH,
                true,
                true,
                true,
                true,
                true,
                EditorPreferences.WhitespaceMode.NONE,
                true,
                true,
                true,
                "rkcc.midnight-violet",
                true,
                true,
                "https://open-vsx.org",
                6,
                false,
                true
            );
        }

        public static EditorPreferenceSnapshot from(EditorPreferences prefs) {
            return new EditorPreferenceSnapshot(
                prefs.fontFamily(),
                prefs.lineSpacing(),
                prefs.isShowLineNumbers(),
                prefs.isRelativeLineNumbers(),
                prefs.isHighlightCurrentLine(),
                prefs.columnRuler(),
                prefs.isMinimapEnabled(),
                prefs.minimapWidth(),
                prefs.isCodeFoldingEnabled(),
                prefs.isBracketMatchingEnabled(),
                prefs.isBracketColorizationEnabled(),
                prefs.isAutoCloseBracketsEnabled(),
                prefs.isAutoIndentEnabled(),
                prefs.whitespaceMode(),
                prefs.isIndentGuidesEnabled(),
                prefs.isStickyScrollEnabled(),
                prefs.isSnippetSuggestionsEnabled(),
                prefs.selectedThemeId(),
                prefs.isExtensionNotificationsEnabled(),
                prefs.isExtensionCompatibilityWarningsEnabled(),
                prefs.marketplaceRegistryUrl(),
                prefs.marketplaceCacheTtlHours(),
                prefs.isMarketplaceIncludePreReleases(),
                prefs.isMarketplaceAutoCheckUpdates()
            );
        }
    }

    public SessionState(
        List<Path> workspaceFolders,
        List<Path> openFiles,
        Path activeFile,
        Map<String, Integer> cursorOffsets,
        boolean sidebarVisible,
        double sidebarWidth,
        boolean dockVisible,
        double windowWidth,
        double windowHeight,
        boolean windowMaximized,
        double fontSize,
        boolean wordWrap,
        int tabWidth,
        boolean insertSpaces,
        boolean autoSave,
        boolean showHiddenFiles
    ) {
        this(
            workspaceFolders, openFiles, activeFile, cursorOffsets,
            sidebarVisible, sidebarWidth, dockVisible,
            windowWidth, windowHeight, windowMaximized,
            fontSize, wordWrap, tabWidth, insertSpaces, autoSave, showHiddenFiles,
            EditorPreferenceSnapshot.defaults()
        );
    }

    public SessionState {
        if (editorPrefs == null) {
            editorPrefs = EditorPreferenceSnapshot.defaults();
        }
    }

    public static SessionState defaults(StudioSettings studioDefaults) {
        return new SessionState(
            List.of(),
            List.of(),
            null,
            Map.of(),
            true,
            270.0,
            false,
            studioDefaults.defaultWidth(),
            studioDefaults.defaultHeight(),
            false,
            EditorPreferences.DEFAULT_FONT_SIZE,
            false,
            4,
            true,
            false,
            false,
            EditorPreferenceSnapshot.defaults()
        );
    }
}
