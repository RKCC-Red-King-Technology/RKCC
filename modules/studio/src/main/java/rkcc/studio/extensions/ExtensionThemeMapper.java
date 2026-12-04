package rkcc.studio.extensions;

import com.fasterxml.jackson.databind.JsonNode;
import rkcc.studio.ui.theme.StudioTheme;
import rkcc.studio.ui.theme.ThemeManager;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Safely parses VS Code color theme JSON/JSONC contributions, validates every color value,
 * maps supported workbench + tokenColors properties onto RKCC Studio CSS tokens without ever
 * allowing arbitrary extension CSS injection, and persists safe CSS override stylesheets.
 */
public final class ExtensionThemeMapper {

    public record ThemeImportResult(
        List<ThemeManager.ThemeOption> registeredThemes,
        List<String> warnings
    ) {
    }

    private static final Pattern SAFE_HEX_COLOR =
        Pattern.compile("^#([0-9A-Fa-f]{3}|[0-9A-Fa-f]{6}|[0-9A-Fa-f]{8})$");

    private static final Map<String, String> WORKBENCH_COLOR_TO_TOKEN = Map.ofEntries(
        Map.entry("editor.background", "-rkcc-bg-editor"),
        Map.entry("editor.foreground", "-rkcc-text-primary"),
        Map.entry("foreground", "-rkcc-text-primary"),
        Map.entry("sideBar.background", "-rkcc-bg-sidebar"),
        Map.entry("activityBar.background", "-rkcc-bg-toolbar"),
        Map.entry("titleBar.activeBackground", "-rkcc-bg-toolbar"),
        Map.entry("statusBar.background", "-rkcc-bg-sidebar"),
        Map.entry("tab.activeBackground", "-rkcc-bg-editor"),
        Map.entry("tab.inactiveBackground", "-rkcc-bg-sidebar"),
        Map.entry("editor.selectionBackground", "-rkcc-selection"),
        Map.entry("focusBorder", "-rkcc-accent-primary"),
        Map.entry("textLink.foreground", "-rkcc-accent-secondary"),
        Map.entry("editorCursor.foreground", "-rkcc-accent-primary"),
        Map.entry("descriptionForeground", "-rkcc-text-secondary"),
        Map.entry("editorLineNumber.foreground", "-rkcc-text-secondary"),
        Map.entry("panel.border", "-rkcc-border"),
        Map.entry("sideBar.border", "-rkcc-border"),
        Map.entry("editorGroupHeader.tabsBorder", "-rkcc-border"),
        Map.entry("list.hoverBackground", "-rkcc-bg-elevated")
    );

    private final ExtensionStoragePaths storagePaths;

    public ExtensionThemeMapper(ExtensionStoragePaths storagePaths) {
        this.storagePaths = Objects.requireNonNull(storagePaths, "storagePaths must not be null");
    }

    public ThemeImportResult parseAndRegisterThemes(
        InstalledExtension extension,
        ThemeManager themeManager
    ) throws ExtensionOperationException {
        Objects.requireNonNull(extension, "extension must not be null");
        Objects.requireNonNull(themeManager, "themeManager must not be null");

        Object rawThemes = extension.manifest().contributes().get("themes");
        if (!(rawThemes instanceof List<?> themeEntries) || themeEntries.isEmpty()) {
            return new ThemeImportResult(List.of(), List.of());
        }

        List<ThemeManager.ThemeOption> registered = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        Path packageRoot = extension.packageDirectory();

        int idx = 0;
        for (Object item : themeEntries) {
            if (!(item instanceof Map<?, ?> map)) {
                continue;
            }
            idx++;
            String label = stringVal(map.get("label"), extension.displayName() + " Theme " + idx);
            String uiTheme = stringVal(map.get("uiTheme"), "vs-dark");
            String relPath = stringVal(map.get("path"), "");
            if (relPath.isEmpty()) {
                warnings.add("Skipped theme '" + label + "' because its manifest entry lacks a path.");
                continue;
            }

            Path themeFile = ExtensionSecurityPolicy.resolveContainedChild(packageRoot, relPath);
            JsonNode root = ExtensionJsoncSupport.parseBoundedJsonc(
                themeFile, ExtensionSecurityPolicy.MAX_RESOURCE_FILE_BYTES);
            if (!root.isObject()) {
                warnings.add("Skipped non-object theme JSON: " + relPath);
                continue;
            }

            Map<String, String> tokens = new LinkedHashMap<>(defaultBaseTokens());
            Set<String> unsupportedKeys = new LinkedHashSet<>();

            JsonNode colorsNode = root.get("colors");
            String lineNumberFg = null;
            String editorBg = null;
            if (colorsNode != null && colorsNode.isObject()) {
                var fields = colorsNode.fields();
                while (fields.hasNext()) {
                    var entry = fields.next();
                    String key = entry.getKey();
                    String val = entry.getValue().isTextual() ? entry.getValue().asText().trim() : "";
                    if (val.isEmpty()) {
                        continue;
                    }
                    if (!isValidHexColor(val)) {
                        warnings.add("Rejected non-hex or malformed color for '" + key + "' in theme '" + label + "'.");
                        continue;
                    }
                    String normalizedHex = normalizeColorForJavaFxCss(val);
                    if ("editor.background".equals(key)) {
                        editorBg = normalizedHex;
                    }
                    if ("editorLineNumber.foreground".equals(key)) {
                        lineNumberFg = normalizedHex;
                    }
                    String cssToken = WORKBENCH_COLOR_TO_TOKEN.get(key);
                    if (cssToken != null) {
                        tokens.put(cssToken, normalizedHex);
                    } else {
                        unsupportedKeys.add(key);
                    }
                }
            }

            Map<String, String> syntaxColors = extractSyntaxTokenColors(root.get("tokenColors"));

            if (tokens.isEmpty() && syntaxColors.isEmpty()) {
                warnings.add("Theme '" + label + "' declared no mappable colors or syntax token rules.");
                continue;
            }

            String themeId = extension.extensionId() + ".theme." + idx;
            Path cssFile = writeValidatedOverrideStylesheet(
                extension.extensionId(), idx, tokens, syntaxColors, editorBg, lineNumberFg);

            ThemeManager.ThemeOption option = new ThemeManager.ThemeOption(
                themeId,
                label,
                extension.extensionId(),
                uiTheme,
                false,
                tokens,
                syntaxColors,
                cssFile,
                List.copyOf(unsupportedKeys)
            );
            themeManager.registerImportedTheme(option);
            registered.add(option);

            if (!unsupportedKeys.isEmpty()) {
                warnings.add(
                    "Theme '" + label + "' includes " + unsupportedKeys.size()
                        + " VS Code-specific color key(s) omitted safely from JavaFX CSS."
                );
            }
        }
        return new ThemeImportResult(registered, warnings);
    }

    public static boolean isValidHexColor(String value) {
        return value != null && SAFE_HEX_COLOR.matcher(value.trim()).matches();
    }

    static String normalizeColorForJavaFxCss(String hex) {
        String trimmed = hex.trim();
        if (trimmed.length() == 4) {
            char r = trimmed.charAt(1);
            char g = trimmed.charAt(2);
            char b = trimmed.charAt(3);
            return ("#" + r + r + g + g + b + b).toUpperCase(Locale.ROOT);
        }
        return trimmed.toUpperCase(Locale.ROOT);
    }

    private Path writeValidatedOverrideStylesheet(
        String extensionId,
        int index,
        Map<String, String> tokens,
        Map<String, String> syntaxColors,
        String explicitEditorBg,
        String lineNumberFg
    ) throws ExtensionOperationException {
        try {
            storagePaths.ensureDirectoriesExist();
            String safeFile = extensionId.replaceAll("[^a-zA-Z0-9._-]", "_") + "-" + index + ".css";
            Path target = storagePaths.themeResourcesDirectory().resolve(safeFile).normalize();
            if (!target.startsWith(storagePaths.themeResourcesDirectory())) {
                throw new ExtensionOperationException(
                    ExtensionOperationException.Reason.SECURITY_VIOLATION,
                    "Theme CSS path escaped theme storage root."
                );
            }

            StringBuilder css = new StringBuilder();
            css.append("/* Generated safely by RKCC Studio ExtensionThemeMapper — zero raw CSS injection */\n");
            css.append(".root {\n");
            for (var entry : tokens.entrySet()) {
                css.append("    ").append(entry.getKey()).append(": ").append(entry.getValue()).append(";\n");
            }
            if (explicitEditorBg != null) {
                css.append("    -fx-background-color: ").append(explicitEditorBg).append(";\n");
            }
            css.append("}\n\n");

            if (lineNumberFg != null) {
                css.append(".editor-gutter-lineno { -fx-text-fill: ").append(lineNumberFg).append("; }\n");
            }
            for (var syn : syntaxColors.entrySet()) {
                css.append(".studio-code-area .").append(syn.getKey())
                    .append(" { -fx-fill: ").append(syn.getValue()).append("; }\n");
            }

            Files.writeString(target, css.toString(), StandardCharsets.UTF_8);
            return target;
        } catch (IOException ex) {
            throw new ExtensionOperationException(
                ExtensionOperationException.Reason.IO_FAILURE,
                "Failed writing validated theme stylesheet: " + ex.getMessage(),
                ex
            );
        }
    }

    private static Map<String, String> defaultBaseTokens() {
        Map<String, String> base = new LinkedHashMap<>();
        Map<String, String> mv = StudioTheme.MIDNIGHT_VIOLET.tokens();
        base.put("-rkcc-bg-editor", mv.get("editorBackground"));
        base.put("-rkcc-bg-sidebar", mv.get("sidebarBackground"));
        base.put("-rkcc-bg-toolbar", mv.get("toolbarBackground"));
        base.put("-rkcc-bg-elevated", mv.get("elevatedSurface"));
        base.put("-rkcc-accent-primary", mv.get("primaryAccent"));
        base.put("-rkcc-accent-secondary", mv.get("secondaryAccent"));
        base.put("-rkcc-text-primary", mv.get("primaryText"));
        base.put("-rkcc-text-secondary", mv.get("secondaryText"));
        base.put("-rkcc-border", mv.get("border"));
        base.put("-rkcc-selection", mv.get("selection"));
        return base;
    }

    private static Map<String, String> extractSyntaxTokenColors(JsonNode tokenColorsNode) {
        Map<String, String> result = new LinkedHashMap<>();
        if (tokenColorsNode == null || !tokenColorsNode.isArray()) {
            return result;
        }
        for (JsonNode rule : tokenColorsNode) {
            JsonNode settings = rule.get("settings");
            if (settings == null || !settings.isObject()) {
                continue;
            }
            JsonNode fgNode = settings.get("foreground");
            if (fgNode == null || !fgNode.isTextual()) {
                continue;
            }
            String fg = fgNode.asText().trim();
            if (!isValidHexColor(fg)) {
                continue;
            }
            String cleanColor = normalizeColorForJavaFxCss(fg);
            List<String> scopes = parseScopeList(rule.get("scope"));
            for (String scope : scopes) {
                String low = scope.toLowerCase(Locale.ROOT);
                if (low.contains("comment")) {
                    result.putIfAbsent("syn-comment", cleanColor);
                } else if (low.contains("string")) {
                    result.putIfAbsent("syn-string", cleanColor);
                } else if (low.contains("keyword") || low.contains("storage")) {
                    result.putIfAbsent("syn-keyword", cleanColor);
                } else if (low.contains("entity.name.function") || low.contains("support.function")) {
                    result.putIfAbsent("syn-function", cleanColor);
                } else if (low.contains("entity.name.type") || low.contains("entity.name.class")
                    || low.contains("support.type")) {
                    result.putIfAbsent("syn-class", cleanColor);
                    result.putIfAbsent("syn-type", cleanColor);
                } else if (low.contains("constant.numeric")) {
                    result.putIfAbsent("syn-number", cleanColor);
                } else if (low.contains("constant.language")) {
                    result.putIfAbsent("syn-boolean", cleanColor);
                } else if (low.contains("entity.name.tag")) {
                    result.putIfAbsent("syn-tag", cleanColor);
                } else if (low.contains("entity.other.attribute-name")) {
                    result.putIfAbsent("syn-attribute", cleanColor);
                }
            }
        }
        return result;
    }

    private static List<String> parseScopeList(JsonNode scopeNode) {
        List<String> scopes = new ArrayList<>();
        if (scopeNode == null) {
            return scopes;
        }
        if (scopeNode.isTextual()) {
            for (String s : scopeNode.asText().split(",")) {
                if (!s.isBlank()) {
                    scopes.add(s.trim());
                }
            }
        } else if (scopeNode.isArray()) {
            for (JsonNode s : scopeNode) {
                if (s.isTextual() && !s.asText().isBlank()) {
                    scopes.add(s.asText().trim());
                }
            }
        }
        return scopes;
    }

    private static String stringVal(Object obj, String fallback) {
        if (obj instanceof String s && !s.isBlank()) {
            return s.trim();
        }
        return fallback;
    }
}
