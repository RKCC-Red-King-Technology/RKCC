package rkcc.studio.ui;

import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Slider;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import rkcc.studio.app.StudioMetadata;
import rkcc.studio.settings.EditorPreferences;
import rkcc.studio.ui.theme.ThemeManager;

import java.util.Objects;

/**
 * Interactive IDE settings panel wired bidirectionally to {@link EditorPreferences} and
 * {@link ThemeManager} with theme selection, extension controls, and session persistence.
 */
public final class SettingsView extends ScrollPane {

    private final ComboBox<ThemeManager.ThemeOption> themeSelector = new ComboBox<>();
    private final ThemeManager themeManager;
    private final EditorPreferences preferences;
    private final Label compilerSummaryLabel = new Label("Default Backend: RKCC Java Compiler (fallback/configurable)  |  Isolated Build Dir: .rkcc-build");
    private Runnable onOpenCompilerTools;
    private Runnable onClearMarketplaceCache;

    public SettingsView(EditorPreferences preferences) {
        this(preferences, new ThemeManager());
    }

    public SettingsView(EditorPreferences preferences, ThemeManager themeManager) {
        this.preferences = Objects.requireNonNull(preferences, "preferences must not be null");
        this.themeManager = Objects.requireNonNull(themeManager, "themeManager must not be null");
        getStyleClass().add("welcome-scroll");
        setFitToWidth(true);

        VBox content = new VBox(18);
        content.setPadding(new Insets(24, 36, 32, 36));
        content.setMaxWidth(800);

        Label heading = new Label("Settings");
        heading.getStyleClass().add("welcome-title");
        heading.setStyle("-fx-font-size: 22px;");

        Label sub = new Label("Live editor, language, minimap, folding, and visual guide preferences persisted across sessions.");
        sub.getStyleClass().add("welcome-subtitle");
        sub.setWrapText(true);

        Button restoreDefaultsBtn = new Button("Restore Defaults");
        restoreDefaultsBtn.getStyleClass().add("secondary-button");
        restoreDefaultsBtn.setMinWidth(Region.USE_PREF_SIZE);
        restoreDefaultsBtn.setOnAction(e -> preferences.restoreDefaults());

        Region headerSpacer = new Region();
        HBox.setHgrow(headerSpacer, Priority.ALWAYS);
        HBox headerRow = new HBox(12, new VBox(4, heading, sub), headerSpacer, restoreDefaultsBtn);
        headerRow.setAlignment(Pos.CENTER_LEFT);

        // 1. Typography & Display
        Label typoTitle = new Label("Typography & Viewport");
        typoTitle.getStyleClass().add("section-heading");

        ComboBox<String> fontFamilyBox = new ComboBox<>();
        fontFamilyBox.getItems().addAll(EditorPreferences.RECOMMENDED_FONT_FAMILIES);
        fontFamilyBox.setEditable(false);
        fontFamilyBox.setValue(preferences.fontFamily());
        fontFamilyBox.getStyleClass().add("studio-combo");
        fontFamilyBox.valueProperty().addListener((obs, o, n) -> {
            if (n != null && !n.isBlank()) {
                preferences.setFontFamily(n);
            }
        });
        preferences.fontFamilyProperty().addListener((obs, o, n) -> {
            if (!Objects.equals(fontFamilyBox.getValue(), n)) {
                fontFamilyBox.setValue(n);
            }
        });
        HBox fontFamilyRow = new HBox(10, label("Font Family:"), fontFamilyBox);
        fontFamilyRow.setAlignment(Pos.CENTER_LEFT);

        Label fontValueLabel = new Label((int) preferences.fontSize() + " px");
        fontValueLabel.getStyleClass().add("shortcut-badge");
        Slider fontSlider = new Slider(EditorPreferences.MIN_FONT_SIZE, EditorPreferences.MAX_FONT_SIZE, preferences.fontSize());
        fontSlider.setMajorTickUnit(2);
        fontSlider.setSnapToTicks(true);
        fontSlider.setPrefWidth(240);
        fontSlider.valueProperty().bindBidirectional(preferences.fontSizeProperty());
        preferences.fontSizeProperty().addListener((obs, o, n) -> fontValueLabel.setText(n.intValue() + " px"));
        Button resetFontBtn = new Button("Reset (14 px)");
        resetFontBtn.getStyleClass().add("header-action-button");
        resetFontBtn.setOnAction(e -> preferences.resetZoom());
        HBox fontSizeRow = new HBox(10, label("Font Size:"), fontSlider, fontValueLabel, resetFontBtn);
        fontSizeRow.setAlignment(Pos.CENTER_LEFT);

        Label spacingLabel = new Label(String.format("%.2fx", preferences.lineSpacing()));
        spacingLabel.getStyleClass().add("shortcut-badge");
        Slider spacingSlider = new Slider(1.0, 1.8, preferences.lineSpacing());
        spacingSlider.setBlockIncrement(0.05);
        spacingSlider.setPrefWidth(220);
        spacingSlider.valueProperty().bindBidirectional(preferences.lineSpacingProperty());
        preferences.lineSpacingProperty().addListener((obs, o, n) ->
            spacingLabel.setText(String.format("%.2fx", n.doubleValue())));
        HBox spacingRow = new HBox(10, label("Line Spacing:"), spacingSlider, spacingLabel);
        spacingRow.setAlignment(Pos.CENTER_LEFT);

        CheckBox lineNumbersBox = checkBox("Show Line Numbers", preferences.showLineNumbersProperty());
        CheckBox relLineNumbersBox = checkBox("Relative Line Numbers", preferences.relativeLineNumbersProperty());
        CheckBox highlightCurrentLineBox = checkBox("Highlight Current Line", preferences.highlightCurrentLineProperty());
        CheckBox wordWrapBox = checkBox("Word Wrap (wrap long lines inside viewport)", preferences.wordWrapProperty());

        ComboBox<Integer> rulerBox = new ComboBox<>();
        rulerBox.getItems().addAll(0, 80, 100, 120);
        rulerBox.setValue(preferences.columnRuler());
        rulerBox.getStyleClass().add("studio-combo");
        rulerBox.valueProperty().addListener((obs, o, n) -> {
            if (n != null) {
                preferences.setColumnRuler(n);
            }
        });
        preferences.columnRulerProperty().addListener((obs, o, n) -> {
            if (!Objects.equals(rulerBox.getValue(), n.intValue())) {
                rulerBox.setValue(n.intValue());
            }
        });
        HBox rulerRow = new HBox(10, label("Column Ruler (0 = Off):"), rulerBox);
        rulerRow.setAlignment(Pos.CENTER_LEFT);

        VBox typoCard = new VBox(10,
            typoTitle, fontFamilyRow, fontSizeRow, spacingRow,
            lineNumbersBox, relLineNumbersBox, highlightCurrentLineBox, wordWrapBox, rulerRow);
        typoCard.getStyleClass().add("surface-panel");

        // 2. Indentation & Whitespace
        Label editTitle = new Label("Indentation & Visual Guides");
        editTitle.getStyleClass().add("section-heading");

        ComboBox<Integer> tabSizeBox = new ComboBox<>();
        tabSizeBox.getItems().addAll(2, 4, 8);
        tabSizeBox.setValue(preferences.tabWidth());
        tabSizeBox.getStyleClass().add("studio-combo");
        tabSizeBox.valueProperty().addListener((obs, o, n) -> {
            if (n != null) {
                preferences.setTabWidth(n);
            }
        });
        preferences.tabWidthProperty().addListener((obs, o, n) -> {
            if (!Objects.equals(tabSizeBox.getValue(), n.intValue())) {
                tabSizeBox.setValue(n.intValue());
            }
        });
        HBox tabSizeRow = new HBox(10, label("Tab Width:"), tabSizeBox);
        tabSizeRow.setAlignment(Pos.CENTER_LEFT);

        ComboBox<EditorPreferences.WhitespaceMode> whitespaceBox = new ComboBox<>();
        whitespaceBox.getItems().addAll(EditorPreferences.WhitespaceMode.values());
        whitespaceBox.setValue(preferences.whitespaceMode());
        whitespaceBox.getStyleClass().add("studio-combo");
        whitespaceBox.valueProperty().bindBidirectional(preferences.whitespaceModeProperty());
        HBox wsRow = new HBox(10, label("Render Whitespace:"), whitespaceBox);
        wsRow.setAlignment(Pos.CENTER_LEFT);

        CheckBox insertSpacesBox = checkBox("Insert Spaces on Tab", preferences.insertSpacesProperty());
        CheckBox autoIndentBox = checkBox("Automatic Language-Aware Indentation on Enter", preferences.autoIndentEnabledProperty());
        CheckBox indentGuidesBox = checkBox("Show Indentation Guides", preferences.indentGuidesEnabledProperty());

        VBox editCard = new VBox(10, editTitle, tabSizeRow, wsRow, insertSpacesBox, autoIndentBox, indentGuidesBox);
        editCard.getStyleClass().add("surface-panel");

        // 3. Language Intelligence & Minimap
        Label codeTitle = new Label("Code Intelligence, Folding & Minimap");
        codeTitle.getStyleClass().add("section-heading");

        CheckBox foldingBox = checkBox("Enable Code Folding in Editor Gutter", preferences.codeFoldingEnabledProperty());
        CheckBox bracketMatchBox = checkBox("Highlight Matching Brackets", preferences.bracketMatchingEnabledProperty());
        CheckBox bracketColorBox = checkBox("Bracket Pair Depth Colorization", preferences.bracketColorizationEnabledProperty());
        CheckBox autoCloseBox = checkBox("Auto-Close Brackets & Quotes", preferences.autoCloseBracketsEnabledProperty());
        CheckBox stickyScrollBox = checkBox("Show Sticky Scroll Enclosing Scope Header", preferences.stickyScrollEnabledProperty());
        CheckBox snippetsBox = checkBox("Enable Built-in Code Snippet Suggestions (Ctrl+Space)", preferences.snippetSuggestionsEnabledProperty());
        CheckBox minimapBox = checkBox("Show Interactive Code Minimap", preferences.minimapEnabledProperty());

        Label minimapWLabel = new Label(preferences.minimapWidth() + " px");
        minimapWLabel.getStyleClass().add("shortcut-badge");
        Slider minimapSlider = new Slider(72, 180, preferences.minimapWidth());
        minimapSlider.setMajorTickUnit(16);
        minimapSlider.setPrefWidth(220);
        minimapSlider.valueProperty().bindBidirectional(preferences.minimapWidthProperty());
        preferences.minimapWidthProperty().addListener((obs, o, n) -> minimapWLabel.setText(n.intValue() + " px"));
        HBox minimapWidthRow = new HBox(10, label("Minimap Width:"), minimapSlider, minimapWLabel);
        minimapWidthRow.setAlignment(Pos.CENTER_LEFT);

        VBox codeCard = new VBox(10,
            codeTitle, foldingBox, bracketMatchBox, bracketColorBox,
            autoCloseBox, stickyScrollBox, snippetsBox, minimapBox, minimapWidthRow);
        codeCard.getStyleClass().add("surface-panel");

        // 4. Workspace, Extensions & Color Theme
        Label themeTitle = new Label("Workspace, Color Theme & Extensions");
        themeTitle.getStyleClass().add("section-heading");

        themeSelector.getStyleClass().add("studio-combo");
        themeSelector.setMinWidth(240);
        refreshThemeChoices();
        themeSelector.setOnAction(e -> {
            ThemeManager.ThemeOption chosen = themeSelector.getValue();
            if (chosen != null) {
                preferences.setSelectedThemeId(chosen.themeId());
                themeManager.setActiveThemeId(chosen.themeId());
            }
        });
        themeManager.activeThemeIdProperty().addListener((obs, o, n) -> refreshThemeChoices());

        Button revertVioletBtn = new Button("Restore Midnight Violet");
        revertVioletBtn.getStyleClass().add("secondary-button");
        revertVioletBtn.setOnAction(e -> {
            preferences.setSelectedThemeId(ThemeManager.DEFAULT_THEME_ID);
            themeManager.setActiveThemeId(ThemeManager.DEFAULT_THEME_ID);
            refreshThemeChoices();
        });
        HBox themeRow = new HBox(10, label("Color Theme:"), themeSelector, revertVioletBtn);
        themeRow.setAlignment(Pos.CENTER_LEFT);

        CheckBox autoSaveBox = checkBox("Auto Save file-backed buffers on focus loss", preferences.autoSaveProperty());
        CheckBox focusModeBox = checkBox("Focus Mode (collapse sidebar and developer dock)", preferences.focusModeProperty());
        CheckBox hiddenFilesBox = checkBox("Show Hidden Files in Workspace Explorer", preferences.showHiddenFilesProperty());
        CheckBox extNotifBox = checkBox(
            "Show Extension Installation & Lifecycle Notifications",
            preferences.extensionNotificationsEnabledProperty()
        );
        CheckBox extCompatWarnBox = checkBox(
            "Display Extension Host & Compatibility Warnings",
            preferences.extensionCompatibilityWarningsEnabledProperty()
        );

        Label themeInfo = new Label(
            "Built-in Default: " + StudioMetadata.THEME_NAME
                + "  |  Settings automatically persist locally to ~/.rkcc-studio/session.properties");
        themeInfo.getStyleClass().add("empty-state-body");
        themeInfo.setWrapText(true);
        VBox themeCard = new VBox(
            10, themeTitle, themeRow, autoSaveBox, focusModeBox, hiddenFilesBox,
            extNotifBox, extCompatWarnBox, themeInfo
        );
        themeCard.getStyleClass().add("surface-panel");

        // 5. Compiler & Toolchain Infrastructure
        Label compilerTitle = new Label("Compiler & Toolchain");
        compilerTitle.getStyleClass().add("section-heading");
        compilerSummaryLabel.getStyleClass().add("empty-state-body");
        compilerSummaryLabel.setWrapText(true);

        Button openCompilerToolsBtn = new Button("Open Compiler Tools & Paths...");
        openCompilerToolsBtn.getStyleClass().add("secondary-button");
        openCompilerToolsBtn.setOnAction(e -> {
            if (onOpenCompilerTools != null) {
                onOpenCompilerTools.run();
            }
        });

        Label compilerNote = new Label(
            "Portable build defaults save under <workspace>/.rkcc/compiler.json; "
                + "developer-specific executable paths stay isolated under ~/.rkcc-studio/compiler-local.properties."
        );
        compilerNote.getStyleClass().add("empty-state-body");
        compilerNote.setWrapText(true);

        VBox compilerCard = new VBox(10, compilerTitle, compilerSummaryLabel, openCompilerToolsBtn, compilerNote);
        compilerCard.getStyleClass().add("surface-panel");

        // 6. Open VSX Marketplace
        Label marketplaceTitle = new Label("Open VSX Marketplace");
        marketplaceTitle.getStyleClass().add("section-heading");

        TextField registryUrlField = new TextField(preferences.marketplaceRegistryUrl());
        registryUrlField.getStyleClass().add("studio-input");
        registryUrlField.setPrefWidth(340);
        Button applyUrlBtn = new Button("Apply URL");
        applyUrlBtn.getStyleClass().add("secondary-button");
        applyUrlBtn.setOnAction(e -> {
            preferences.setMarketplaceRegistryUrl(registryUrlField.getText());
            registryUrlField.setText(preferences.marketplaceRegistryUrl());
        });
        preferences.marketplaceRegistryUrlProperty().addListener((obs, o, n) -> {
            if (!Objects.equals(registryUrlField.getText(), n)) {
                registryUrlField.setText(n);
            }
        });
        HBox registryUrlRow = new HBox(10, label("Registry Base URL:"), registryUrlField, applyUrlBtn);
        registryUrlRow.setAlignment(Pos.CENTER_LEFT);

        ComboBox<Integer> cacheTtlBox = new ComboBox<>();
        cacheTtlBox.getItems().addAll(1, 6, 12, 24, 48, 72);
        cacheTtlBox.setValue(preferences.marketplaceCacheTtlHours());
        cacheTtlBox.getStyleClass().add("studio-combo");
        cacheTtlBox.valueProperty().addListener((obs, o, n) -> {
            if (n != null) {
                preferences.setMarketplaceCacheTtlHours(n);
            }
        });
        preferences.marketplaceCacheTtlHoursProperty().addListener((obs, o, n) -> {
            if (!Objects.equals(cacheTtlBox.getValue(), n.intValue())) {
                cacheTtlBox.setValue(n.intValue());
            }
        });

        Button clearCacheBtn = new Button("Clear Marketplace Cache");
        clearCacheBtn.getStyleClass().add("secondary-button");
        clearCacheBtn.setOnAction(e -> {
            if (onClearMarketplaceCache != null) {
                onClearMarketplaceCache.run();
            }
        });
        HBox cacheRow = new HBox(10, label("Metadata Cache TTL (hours):"), cacheTtlBox, clearCacheBtn);
        cacheRow.setAlignment(Pos.CENTER_LEFT);

        CheckBox preReleasesBox = checkBox(
            "Include Pre-Release Versions in Update Checks",
            preferences.marketplaceIncludePreReleasesProperty()
        );
        CheckBox autoCheckBox = checkBox(
            "Automatically Check Open VSX for Extension Updates on Startup",
            preferences.marketplaceAutoCheckUpdatesProperty()
        );

        Label marketplaceNote = new Label(
            "Uses TLS-verified HTTPS Open VSX API endpoints only. Localhost HTTP endpoints are permitted only for offline test registries."
        );
        marketplaceNote.getStyleClass().add("empty-state-body");
        marketplaceNote.setWrapText(true);

        VBox marketplaceCard = new VBox(10,
            marketplaceTitle, registryUrlRow, cacheRow, preReleasesBox, autoCheckBox, marketplaceNote);
        marketplaceCard.getStyleClass().add("surface-panel");

        content.getChildren().addAll(headerRow, themeCard, marketplaceCard, typoCard, editCard, codeCard, compilerCard);
        setContent(content);
    }

    public void setCompilerSettingsAction(Runnable onOpenCompilerTools) {
        this.onOpenCompilerTools = onOpenCompilerTools;
    }

    public void setMarketplaceClearCacheAction(Runnable onClearMarketplaceCache) {
        this.onClearMarketplaceCache = onClearMarketplaceCache;
    }

    public void updateCompilerSummary(String summaryText) {
        if (summaryText != null && !summaryText.isBlank()) {
            compilerSummaryLabel.setText(summaryText);
        }
    }

    public void refreshThemeChoices() {
        var options = themeManager.availableThemes();
        themeSelector.setItems(FXCollections.observableArrayList(options));
        String activeId = themeManager.activeThemeId();
        options.stream()
            .filter(opt -> opt.themeId().equalsIgnoreCase(activeId))
            .findFirst()
            .ifPresentOrElse(themeSelector::setValue, () -> {
                if (!options.isEmpty()) {
                    themeSelector.setValue(options.get(0));
                }
            });
    }

    private static Label label(String text) {
        Label lbl = new Label(text);
        lbl.getStyleClass().add("empty-state-body");
        return lbl;
    }

    private static CheckBox checkBox(String text, javafx.beans.property.BooleanProperty property) {
        CheckBox box = new CheckBox(text);
        box.getStyleClass().add("studio-checkbox");
        box.selectedProperty().bindBidirectional(property);
        return box;
    }
}
