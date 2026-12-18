package rkcc.studio.settings;

import javafx.beans.property.BooleanProperty;
import javafx.beans.property.DoubleProperty;
import javafx.beans.property.IntegerProperty;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleDoubleProperty;
import javafx.beans.property.SimpleIntegerProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;

import java.util.List;

/**
 * Observable runtime preferences shared across menus, editor surfaces, minimap, and settings UI.
 */
public final class EditorPreferences {

    public enum WhitespaceMode {
        NONE("None"),
        TRAILING("Trailing"),
        ALL("All");

        private final String label;

        WhitespaceMode(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    public static final String DEFAULT_FONT_FAMILY = "Consolas";
    public static final List<String> RECOMMENDED_FONT_FAMILIES = List.of(
        "Consolas", "JetBrains Mono", "Cascadia Mono", "Courier New", "Monospaced"
    );
    public static final double DEFAULT_FONT_SIZE = 14.0;
    public static final double MIN_FONT_SIZE = 10.0;
    public static final double MAX_FONT_SIZE = 28.0;
    public static final double DEFAULT_LINE_SPACING = 1.25;
    public static final int DEFAULT_MINIMAP_WIDTH = 104;

    private final StringProperty fontFamily = new SimpleStringProperty(DEFAULT_FONT_FAMILY);
    private final DoubleProperty fontSize = new SimpleDoubleProperty(DEFAULT_FONT_SIZE);
    private final DoubleProperty lineSpacing = new SimpleDoubleProperty(DEFAULT_LINE_SPACING);
    private final BooleanProperty wordWrap = new SimpleBooleanProperty(false);
    private final IntegerProperty tabWidth = new SimpleIntegerProperty(4);
    private final BooleanProperty insertSpaces = new SimpleBooleanProperty(true);
    private final BooleanProperty autoSave = new SimpleBooleanProperty(false);
    private final BooleanProperty focusMode = new SimpleBooleanProperty(false);
    private final BooleanProperty showHiddenFiles = new SimpleBooleanProperty(false);

    // Milestone 04 advanced editor settings
    private final BooleanProperty showLineNumbers = new SimpleBooleanProperty(true);
    private final BooleanProperty relativeLineNumbers = new SimpleBooleanProperty(false);
    private final BooleanProperty highlightCurrentLine = new SimpleBooleanProperty(true);
    private final IntegerProperty columnRuler = new SimpleIntegerProperty(0);
    private final BooleanProperty minimapEnabled = new SimpleBooleanProperty(true);
    private final IntegerProperty minimapWidth = new SimpleIntegerProperty(DEFAULT_MINIMAP_WIDTH);
    private final BooleanProperty codeFoldingEnabled = new SimpleBooleanProperty(true);
    private final BooleanProperty bracketMatchingEnabled = new SimpleBooleanProperty(true);
    private final BooleanProperty bracketColorizationEnabled = new SimpleBooleanProperty(true);
    private final BooleanProperty autoCloseBracketsEnabled = new SimpleBooleanProperty(true);
    private final BooleanProperty autoIndentEnabled = new SimpleBooleanProperty(true);
    private final ObjectProperty<WhitespaceMode> whitespaceMode = new SimpleObjectProperty<>(WhitespaceMode.NONE);
    private final BooleanProperty indentGuidesEnabled = new SimpleBooleanProperty(true);
    private final BooleanProperty stickyScrollEnabled = new SimpleBooleanProperty(true);
    private final BooleanProperty snippetSuggestionsEnabled = new SimpleBooleanProperty(true);

    // Milestone 06 extension & theme preferences
    private final StringProperty selectedThemeId = new SimpleStringProperty("rkcc.midnight-violet");
    private final BooleanProperty extensionNotificationsEnabled = new SimpleBooleanProperty(true);
    private final BooleanProperty extensionCompatibilityWarningsEnabled = new SimpleBooleanProperty(true);

    // Milestone 07 marketplace preferences
    private final StringProperty marketplaceRegistryUrl = new SimpleStringProperty("https://open-vsx.org");
    private final IntegerProperty marketplaceCacheTtlHours = new SimpleIntegerProperty(6);
    private final BooleanProperty marketplaceIncludePreReleases = new SimpleBooleanProperty(false);
    private final BooleanProperty marketplaceAutoCheckUpdates = new SimpleBooleanProperty(true);

    public StringProperty fontFamilyProperty() {
        return fontFamily;
    }

    public String fontFamily() {
        return fontFamily.get();
    }

    public void setFontFamily(String family) {
        if (family != null && !family.isBlank()) {
            fontFamily.set(family.trim());
        }
    }

    public DoubleProperty fontSizeProperty() {
        return fontSize;
    }

    public double fontSize() {
        return fontSize.get();
    }

    public void setFontSize(double value) {
        double clamped = Math.max(MIN_FONT_SIZE, Math.min(MAX_FONT_SIZE, value));
        fontSize.set(clamped);
    }

    public void zoomIn() {
        setFontSize(fontSize() + 1.0);
    }

    public void zoomOut() {
        setFontSize(fontSize() - 1.0);
    }

    public void resetZoom() {
        setFontSize(DEFAULT_FONT_SIZE);
    }

    public DoubleProperty lineSpacingProperty() {
        return lineSpacing;
    }

    public double lineSpacing() {
        return lineSpacing.get();
    }

    public void setLineSpacing(double spacing) {
        double clamped = Math.max(1.0, Math.min(1.8, spacing));
        lineSpacing.set(clamped);
    }

    public BooleanProperty wordWrapProperty() {
        return wordWrap;
    }

    public boolean isWordWrap() {
        return wordWrap.get();
    }

    public void setWordWrap(boolean wrap) {
        wordWrap.set(wrap);
    }

    public IntegerProperty tabWidthProperty() {
        return tabWidth;
    }

    public int tabWidth() {
        return tabWidth.get();
    }

    public void setTabWidth(int width) {
        tabWidth.set(Math.max(2, Math.min(8, width)));
    }

    public BooleanProperty insertSpacesProperty() {
        return insertSpaces;
    }

    public boolean isInsertSpaces() {
        return insertSpaces.get();
    }

    public void setInsertSpaces(boolean spaces) {
        insertSpaces.set(spaces);
    }

    public BooleanProperty autoSaveProperty() {
        return autoSave;
    }

    public boolean isAutoSave() {
        return autoSave.get();
    }

    public void setAutoSave(boolean enabled) {
        autoSave.set(enabled);
    }

    public BooleanProperty focusModeProperty() {
        return focusMode;
    }

    public boolean isFocusMode() {
        return focusMode.get();
    }

    public void setFocusMode(boolean enabled) {
        focusMode.set(enabled);
    }

    public BooleanProperty showHiddenFilesProperty() {
        return showHiddenFiles;
    }

    public boolean isShowHiddenFiles() {
        return showHiddenFiles.get();
    }

    public void setShowHiddenFiles(boolean show) {
        showHiddenFiles.set(show);
    }

    public BooleanProperty showLineNumbersProperty() {
        return showLineNumbers;
    }

    public boolean isShowLineNumbers() {
        return showLineNumbers.get();
    }

    public void setShowLineNumbers(boolean show) {
        showLineNumbers.set(show);
    }

    public BooleanProperty relativeLineNumbersProperty() {
        return relativeLineNumbers;
    }

    public boolean isRelativeLineNumbers() {
        return relativeLineNumbers.get();
    }

    public void setRelativeLineNumbers(boolean relative) {
        relativeLineNumbers.set(relative);
    }

    public BooleanProperty highlightCurrentLineProperty() {
        return highlightCurrentLine;
    }

    public boolean isHighlightCurrentLine() {
        return highlightCurrentLine.get();
    }

    public void setHighlightCurrentLine(boolean highlight) {
        highlightCurrentLine.set(highlight);
    }

    public IntegerProperty columnRulerProperty() {
        return columnRuler;
    }

    public int columnRuler() {
        return columnRuler.get();
    }

    public void setColumnRuler(int col) {
        columnRuler.set(Math.max(0, Math.min(200, col)));
    }

    public BooleanProperty minimapEnabledProperty() {
        return minimapEnabled;
    }

    public boolean isMinimapEnabled() {
        return minimapEnabled.get();
    }

    public void setMinimapEnabled(boolean enabled) {
        minimapEnabled.set(enabled);
    }

    public IntegerProperty minimapWidthProperty() {
        return minimapWidth;
    }

    public int minimapWidth() {
        return minimapWidth.get();
    }

    public void setMinimapWidth(int width) {
        minimapWidth.set(Math.max(72, Math.min(180, width)));
    }

    public BooleanProperty codeFoldingEnabledProperty() {
        return codeFoldingEnabled;
    }

    public boolean isCodeFoldingEnabled() {
        return codeFoldingEnabled.get();
    }

    public void setCodeFoldingEnabled(boolean enabled) {
        codeFoldingEnabled.set(enabled);
    }

    public BooleanProperty bracketMatchingEnabledProperty() {
        return bracketMatchingEnabled;
    }

    public boolean isBracketMatchingEnabled() {
        return bracketMatchingEnabled.get();
    }

    public void setBracketMatchingEnabled(boolean enabled) {
        bracketMatchingEnabled.set(enabled);
    }

    public BooleanProperty bracketColorizationEnabledProperty() {
        return bracketColorizationEnabled;
    }

    public boolean isBracketColorizationEnabled() {
        return bracketColorizationEnabled.get();
    }

    public void setBracketColorizationEnabled(boolean enabled) {
        bracketColorizationEnabled.set(enabled);
    }

    public BooleanProperty autoCloseBracketsEnabledProperty() {
        return autoCloseBracketsEnabled;
    }

    public boolean isAutoCloseBracketsEnabled() {
        return autoCloseBracketsEnabled.get();
    }

    public void setAutoCloseBracketsEnabled(boolean enabled) {
        autoCloseBracketsEnabled.set(enabled);
    }

    public BooleanProperty autoIndentEnabledProperty() {
        return autoIndentEnabled;
    }

    public boolean isAutoIndentEnabled() {
        return autoIndentEnabled.get();
    }

    public void setAutoIndentEnabled(boolean enabled) {
        autoIndentEnabled.set(enabled);
    }

    public ObjectProperty<WhitespaceMode> whitespaceModeProperty() {
        return whitespaceMode;
    }

    public WhitespaceMode whitespaceMode() {
        return whitespaceMode.get();
    }

    public void setWhitespaceMode(WhitespaceMode mode) {
        whitespaceMode.set(mode != null ? mode : WhitespaceMode.NONE);
    }

    public BooleanProperty indentGuidesEnabledProperty() {
        return indentGuidesEnabled;
    }

    public boolean isIndentGuidesEnabled() {
        return indentGuidesEnabled.get();
    }

    public void setIndentGuidesEnabled(boolean enabled) {
        indentGuidesEnabled.set(enabled);
    }

    public BooleanProperty stickyScrollEnabledProperty() {
        return stickyScrollEnabled;
    }

    public boolean isStickyScrollEnabled() {
        return stickyScrollEnabled.get();
    }

    public void setStickyScrollEnabled(boolean enabled) {
        stickyScrollEnabled.set(enabled);
    }

    public BooleanProperty snippetSuggestionsEnabledProperty() {
        return snippetSuggestionsEnabled;
    }

    public boolean isSnippetSuggestionsEnabled() {
        return snippetSuggestionsEnabled.get();
    }

    public void setSnippetSuggestionsEnabled(boolean enabled) {
        snippetSuggestionsEnabled.set(enabled);
    }

    public StringProperty selectedThemeIdProperty() {
        return selectedThemeId;
    }

    public String selectedThemeId() {
        return selectedThemeId.get();
    }

    public void setSelectedThemeId(String themeId) {
        selectedThemeId.set((themeId == null || themeId.isBlank()) ? "rkcc.midnight-violet" : themeId.trim());
    }

    public BooleanProperty extensionNotificationsEnabledProperty() {
        return extensionNotificationsEnabled;
    }

    public boolean isExtensionNotificationsEnabled() {
        return extensionNotificationsEnabled.get();
    }

    public void setExtensionNotificationsEnabled(boolean enabled) {
        extensionNotificationsEnabled.set(enabled);
    }

    public BooleanProperty extensionCompatibilityWarningsEnabledProperty() {
        return extensionCompatibilityWarningsEnabled;
    }

    public boolean isExtensionCompatibilityWarningsEnabled() {
        return extensionCompatibilityWarningsEnabled.get();
    }

    public void setExtensionCompatibilityWarningsEnabled(boolean enabled) {
        extensionCompatibilityWarningsEnabled.set(enabled);
    }

    public StringProperty marketplaceRegistryUrlProperty() {
        return marketplaceRegistryUrl;
    }

    public String marketplaceRegistryUrl() {
        return marketplaceRegistryUrl.get();
    }

    public void setMarketplaceRegistryUrl(String url) {
        if (url == null || url.isBlank()) {
            marketplaceRegistryUrl.set("https://open-vsx.org");
            return;
        }
        String trimmed = url.trim();
        while (trimmed.endsWith("/")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        if (trimmed.startsWith("https://")
            || trimmed.startsWith("http://localhost")
            || trimmed.startsWith("http://127.0.0.1")) {
            marketplaceRegistryUrl.set(trimmed);
        }
    }

    public IntegerProperty marketplaceCacheTtlHoursProperty() {
        return marketplaceCacheTtlHours;
    }

    public int marketplaceCacheTtlHours() {
        return marketplaceCacheTtlHours.get();
    }

    public void setMarketplaceCacheTtlHours(int hours) {
        marketplaceCacheTtlHours.set(Math.max(1, Math.min(168, hours)));
    }

    public BooleanProperty marketplaceIncludePreReleasesProperty() {
        return marketplaceIncludePreReleases;
    }

    public boolean isMarketplaceIncludePreReleases() {
        return marketplaceIncludePreReleases.get();
    }

    public void setMarketplaceIncludePreReleases(boolean include) {
        marketplaceIncludePreReleases.set(include);
    }

    public BooleanProperty marketplaceAutoCheckUpdatesProperty() {
        return marketplaceAutoCheckUpdates;
    }

    public boolean isMarketplaceAutoCheckUpdates() {
        return marketplaceAutoCheckUpdates.get();
    }

    public void setMarketplaceAutoCheckUpdates(boolean autoCheck) {
        marketplaceAutoCheckUpdates.set(autoCheck);
    }

    public void restoreDefaults() {
        setFontFamily(DEFAULT_FONT_FAMILY);
        setFontSize(DEFAULT_FONT_SIZE);
        setLineSpacing(DEFAULT_LINE_SPACING);
        setWordWrap(false);
        setTabWidth(4);
        setInsertSpaces(true);
        setAutoSave(false);
        setFocusMode(false);
        setShowHiddenFiles(false);
        setShowLineNumbers(true);
        setRelativeLineNumbers(false);
        setHighlightCurrentLine(true);
        setColumnRuler(0);
        setMinimapEnabled(true);
        setMinimapWidth(DEFAULT_MINIMAP_WIDTH);
        setCodeFoldingEnabled(true);
        setBracketMatchingEnabled(true);
        setBracketColorizationEnabled(true);
        setAutoCloseBracketsEnabled(true);
        setAutoIndentEnabled(true);
        setWhitespaceMode(WhitespaceMode.NONE);
        setIndentGuidesEnabled(true);
        setStickyScrollEnabled(true);
        setSnippetSuggestionsEnabled(true);
        setSelectedThemeId("rkcc.midnight-violet");
        setExtensionNotificationsEnabled(true);
        setExtensionCompatibilityWarningsEnabled(true);
        setMarketplaceRegistryUrl("https://open-vsx.org");
        setMarketplaceCacheTtlHours(6);
        setMarketplaceIncludePreReleases(false);
        setMarketplaceAutoCheckUpdates(true);
    }

    public String indentationSummary() {
        return (isInsertSpaces() ? "Spaces: " : "Tabs: ") + tabWidth();
    }
}
