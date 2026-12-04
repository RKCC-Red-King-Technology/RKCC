package rkcc.studio.ui.theme;

import javafx.beans.property.ReadOnlyStringProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;
import javafx.scene.Scene;

import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Resolves and applies built-in Midnight Violet and validated imported extension color themes to
 * registered JavaFX scenes, cleanly falling back to Midnight Violet if an imported theme is
 * disabled or uninstalled.
 */
public final class ThemeManager {

    public static final String DEFAULT_THEME_ID = "rkcc.midnight-violet";

    public record ThemeOption(
        String themeId,
        String displayName,
        String extensionId,
        String uiTheme,
        boolean builtIn,
        Map<String, String> paletteTokens,
        Map<String, String> syntaxColors,
        Path overrideCssPath,
        List<String> unsupportedProperties
    ) {
        public ThemeOption {
            themeId = Objects.requireNonNull(themeId, "themeId must not be null");
            displayName = Objects.requireNonNull(displayName, "displayName must not be null");
            paletteTokens = paletteTokens == null ? Map.of() : Map.copyOf(paletteTokens);
            syntaxColors = syntaxColors == null ? Map.of() : Map.copyOf(syntaxColors);
            unsupportedProperties = unsupportedProperties == null ? List.of() : List.copyOf(unsupportedProperties);
        }

        @Override
        public String toString() {
            return builtIn ? displayName : displayName + " (Extension)";
        }
    }

    private StudioTheme activeTheme;
    private String activeThemeId = DEFAULT_THEME_ID;
    private final StringProperty activeThemeIdProperty = new SimpleStringProperty(DEFAULT_THEME_ID);
    private final Map<String, ThemeOption> importedThemes = new LinkedHashMap<>();
    private final List<Scene> attachedScenes = new CopyOnWriteArrayList<>();

    public ThemeManager() {
        this(StudioTheme.MIDNIGHT_VIOLET);
    }

    public ThemeManager(StudioTheme initialTheme) {
        this.activeTheme = Objects.requireNonNull(initialTheme, "initialTheme must not be null");
    }

    public StudioTheme activeTheme() {
        return activeTheme;
    }

    public synchronized String activeThemeId() {
        return activeThemeId;
    }

    public ReadOnlyStringProperty activeThemeIdProperty() {
        return activeThemeIdProperty;
    }

    public synchronized List<ThemeOption> availableThemes() {
        List<ThemeOption> options = new ArrayList<>();
        options.add(new ThemeOption(
            DEFAULT_THEME_ID,
            StudioTheme.MIDNIGHT_VIOLET.displayName(),
            null,
            "vs-dark",
            true,
            StudioTheme.MIDNIGHT_VIOLET.tokens(),
            Map.of(),
            null,
            List.of()
        ));
        options.addAll(importedThemes.values());
        return List.copyOf(options);
    }

    public synchronized Optional<ThemeOption> findTheme(String themeId) {
        if (themeId == null || themeId.isBlank() || DEFAULT_THEME_ID.equals(themeId.trim())) {
            return Optional.of(availableThemes().get(0));
        }
        return Optional.ofNullable(importedThemes.get(themeId.trim().toLowerCase(Locale.ROOT)));
    }

    public synchronized void registerImportedTheme(ThemeOption option) {
        Objects.requireNonNull(option, "option must not be null");
        if (option.builtIn() || DEFAULT_THEME_ID.equalsIgnoreCase(option.themeId())) {
            throw new IllegalArgumentException("Cannot override built-in Midnight Violet ID.");
        }
        importedThemes.put(option.themeId().toLowerCase(Locale.ROOT), option);
    }

    public synchronized int unregisterThemesForExtension(String extensionId) {
        if (extensionId == null || extensionId.isBlank()) {
            return 0;
        }
        String norm = extensionId.trim().toLowerCase(Locale.ROOT);
        List<String> toRemove = importedThemes.values().stream()
            .filter(t -> norm.equalsIgnoreCase(t.extensionId()))
            .map(t -> t.themeId().toLowerCase(Locale.ROOT))
            .toList();
        boolean revertedActive = false;
        for (String key : toRemove) {
            importedThemes.remove(key);
            if (key.equalsIgnoreCase(activeThemeId)) {
                revertedActive = true;
            }
        }
        if (revertedActive) {
            setActiveThemeId(DEFAULT_THEME_ID);
        }
        return toRemove.size();
    }

    public synchronized boolean setActiveThemeId(String themeId) {
        String target = (themeId == null || themeId.isBlank()) ? DEFAULT_THEME_ID : themeId.trim();
        String normalizedTarget = target.toLowerCase(Locale.ROOT);
        if (!DEFAULT_THEME_ID.equals(normalizedTarget) && !importedThemes.containsKey(normalizedTarget)) {
            this.activeThemeId = DEFAULT_THEME_ID;
            activeThemeIdProperty.set(DEFAULT_THEME_ID);
            reapplyAllScenes();
            return false;
        }
        this.activeThemeId = DEFAULT_THEME_ID.equals(normalizedTarget) ? DEFAULT_THEME_ID : target;
        activeThemeIdProperty.set(this.activeThemeId);
        reapplyAllScenes();
        return true;
    }

    public URL resolveStylesheetUrl(StudioTheme theme) {
        Objects.requireNonNull(theme, "theme must not be null");
        URL url = ThemeManager.class.getResource(theme.stylesheetResource());
        if (url == null) {
            throw new IllegalStateException(
                "Stylesheet resource not found: " + theme.stylesheetResource());
        }
        return url;
    }

    public void attachScene(Scene scene) {
        Objects.requireNonNull(scene, "scene must not be null");
        if (!attachedScenes.contains(scene)) {
            attachedScenes.add(scene);
        }
        apply(scene);
    }

    public void apply(Scene scene) {
        apply(scene, activeThemeId);
    }

    public void apply(Scene scene, StudioTheme theme) {
        Objects.requireNonNull(scene, "scene must not be null");
        Objects.requireNonNull(theme, "theme must not be null");
        this.activeTheme = theme;
        this.activeThemeId = DEFAULT_THEME_ID;
        activeThemeIdProperty.set(DEFAULT_THEME_ID);
        String externalForm = resolveStylesheetUrl(theme).toExternalForm();
        scene.getStylesheets().setAll(externalForm);
    }

    public synchronized void apply(Scene scene, String themeId) {
        Objects.requireNonNull(scene, "scene must not be null");
        String baseUrl = resolveStylesheetUrl(StudioTheme.MIDNIGHT_VIOLET).toExternalForm();
        ThemeOption selected = (themeId != null && !DEFAULT_THEME_ID.equalsIgnoreCase(themeId))
            ? importedThemes.get(themeId.trim().toLowerCase(Locale.ROOT))
            : null;

        if (selected != null && selected.overrideCssPath() != null && Files.isRegularFile(selected.overrideCssPath())) {
            this.activeThemeId = selected.themeId();
            activeThemeIdProperty.set(selected.themeId());
            String overrideUrl = selected.overrideCssPath().toUri().toString();
            scene.getStylesheets().setAll(baseUrl, overrideUrl);
        } else {
            this.activeTheme = StudioTheme.MIDNIGHT_VIOLET;
            this.activeThemeId = DEFAULT_THEME_ID;
            activeThemeIdProperty.set(DEFAULT_THEME_ID);
            scene.getStylesheets().setAll(baseUrl);
        }
    }

    private void reapplyAllScenes() {
        for (Scene scene : attachedScenes) {
            apply(scene, activeThemeId);
        }
    }
}
