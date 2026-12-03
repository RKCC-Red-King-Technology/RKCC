package rkcc.studio.extensions;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.net.URI;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Safe untrusted manifest parser and preliminary compatibility analyzer. Never executes scripts,
 * commands, or extension code; cleanly distinguishes declarative candidates from host-bound bundles.
 */
public final class ExtensionCompatibilityAnalyzer {

    private static final Pattern SAFE_SEGMENT = Pattern.compile("^[A-Za-z0-9][A-Za-z0-9._-]*$");
    private static final Set<String> KNOWN_TOP_FIELDS = Set.of(
        "name", "displayName", "publisher", "version", "description", "license",
        "categories", "keywords", "repository", "homepage", "icon", "engines",
        "activationEvents", "main", "browser", "extensionDependencies",
        "extensionPack", "contributes"
    );
    private static final Map<String, ExtensionStatus.CompatibilityCategory> DECLARATIVE_POINTS = Map.of(
        "themes", ExtensionStatus.CompatibilityCategory.THEME_CANDIDATE,
        "iconThemes", ExtensionStatus.CompatibilityCategory.ICON_THEME_CANDIDATE,
        "productIconThemes", ExtensionStatus.CompatibilityCategory.ICON_THEME_CANDIDATE,
        "snippets", ExtensionStatus.CompatibilityCategory.SNIPPET_CANDIDATE,
        "languages", ExtensionStatus.CompatibilityCategory.LANGUAGE_CONFIG_CANDIDATE,
        "grammars", ExtensionStatus.CompatibilityCategory.SYNTAX_GRAMMAR_CANDIDATE
    );
    private static final List<String> HOST_CONTRIBUTION_KEYS = List.of(
        "commands", "configuration", "keybindings", "views",
        "viewsContainers", "menus", "taskDefinitions"
    );

    private final ObjectMapper mapper = new ObjectMapper();

    public ExtensionManifest parsePackageManifestJson(String rawJson, String fallbackLabel) {
        List<String> errors = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        String fallbackName = fallbackLabel == null || fallbackLabel.isBlank() ? "unknown" : fallbackLabel;
        if (rawJson == null || rawJson.isBlank()) {
            errors.add("Manifest JSON content is empty.");
            return invalidManifest("unknown." + fallbackName, fallbackName, "unknown", "0.0.0-invalid", errors);
        }

        JsonNode root;
        try {
            String stripped = rawJson.startsWith("\uFEFF") ? rawJson.substring(1) : rawJson;
            root = mapper.readTree(stripped);
        } catch (JsonProcessingException ex) {
            errors.add("Malformed package.json: " + ex.getOriginalMessage());
            return invalidManifest("unknown." + fallbackName, fallbackName, "unknown", "0.0.0-invalid", errors);
        }

        if (root == null || !root.isObject()) {
            errors.add("Manifest root must be a JSON object.");
            return invalidManifest("unknown." + fallbackName, fallbackName, "unknown", "0.0.0-invalid", errors);
        }

        String name = textField(root, "name");
        String publisher = textField(root, "publisher");
        String version = textField(root, "version");

        if (name.isEmpty()) {
            errors.add("Missing required manifest field: name");
        } else if (!SAFE_SEGMENT.matcher(name).matches()) {
            errors.add("Invalid manifest field name: " + name);
        }
        if (publisher.isEmpty()) {
            errors.add("Missing required manifest field: publisher");
        } else if (!SAFE_SEGMENT.matcher(publisher).matches()) {
            errors.add("Invalid manifest field publisher: " + publisher);
        }
        if (version.isEmpty()) {
            errors.add("Missing required manifest field: version");
        }

        String safePub = (publisher.isEmpty() ? "unknown" : publisher).toLowerCase(Locale.ROOT);
        String safeName = (name.isEmpty() ? fallbackName : name).toLowerCase(Locale.ROOT);
        String extId = safePub + "." + safeName;

        String displayName = nonBlank(textField(root, "displayName"), name.isEmpty() ? fallbackName : name);
        String description = textField(root, "description");
        String license = nullableTextField(root, "license");
        List<String> categories = stringList(root.get("categories"));
        List<String> keywords = stringList(root.get("keywords"));
        String repositoryUrl = sanitizeExternalUrl(root.get("repository"));
        String homepageUrl = sanitizeExternalUrl(root.get("homepage"));

        String iconRel = sanitizeRelativePath(nullableTextField(root, "icon"), warnings, "icon");
        String mainEntry = sanitizeRelativePath(nullableTextField(root, "main"), warnings, "main");
        String browserEntry = sanitizeRelativePath(nullableTextField(root, "browser"), warnings, "browser");

        Map<String, String> engines = new LinkedHashMap<>();
        JsonNode enginesNode = root.get("engines");
        if (enginesNode != null && enginesNode.isObject()) {
            enginesNode.fields().forEachRemaining(entry -> {
                if (entry.getValue().isTextual()) {
                    engines.put(entry.getKey(), entry.getValue().asText());
                }
            });
        }

        List<String> activationEvents = stringList(root.get("activationEvents"));
        List<String> dependencies = stringList(root.get("extensionDependencies")).stream()
            .map(s -> s.toLowerCase(Locale.ROOT))
            .toList();
        List<String> extensionPack = stringList(root.get("extensionPack")).stream()
            .map(s -> s.toLowerCase(Locale.ROOT))
            .toList();

        List<String> detectedPoints = new ArrayList<>();
        Map<String, Object> contributesMap = new LinkedHashMap<>();
        List<ExtensionContribution> summaries = new ArrayList<>();
        JsonNode contribNode = root.get("contributes");
        if (contribNode != null && contribNode.isObject()) {
            List<String> sortedKeys = new ArrayList<>();
            contribNode.fieldNames().forEachRemaining(sortedKeys::add);
            Collections.sort(sortedKeys);
            for (String key : sortedKeys) {
                JsonNode val = contribNode.get(key);
                detectedPoints.add(key);
                contributesMap.put(key, mapper.convertValue(val, Object.class));
                summaries.add(summarizeContribution(key, val));
            }
        } else if (contribNode != null && !contribNode.isNull()) {
            warnings.add("Manifest contributes field is not an object and was ignored.");
        }

        Map<String, Object> unknownFields = new LinkedHashMap<>();
        root.fields().forEachRemaining(entry -> {
            String key = entry.getKey();
            if (!KNOWN_TOP_FIELDS.contains(key) && !key.startsWith("//")) {
                unknownFields.put(key, mapper.convertValue(entry.getValue(), Object.class));
            }
        });

        return new ExtensionManifest(
            extId,
            name.isEmpty() ? fallbackName : name,
            displayName,
            publisher.isEmpty() ? "unknown" : publisher,
            version.isEmpty() ? "0.0.0-invalid" : version,
            description,
            license,
            categories,
            keywords,
            repositoryUrl,
            homepageUrl,
            iconRel,
            engines,
            activationEvents,
            mainEntry,
            browserEntry,
            dependencies,
            extensionPack,
            detectedPoints,
            contributesMap,
            summaries,
            unknownFields,
            errors.isEmpty(),
            errors,
            warnings
        );
    }

    public ExtensionCompatibilityReport analyze(ExtensionManifest manifest) {
        return analyze(manifest, false);
    }

    public ExtensionCompatibilityReport analyze(ExtensionManifest manifest, boolean hasNativeBinary) {
        if (!manifest.manifestValid()) {
            String err = manifest.validationErrors().isEmpty()
                ? "Invalid manifest"
                : manifest.validationErrors().get(0);
            return new ExtensionCompatibilityReport(
                ExtensionStatus.CompatibilityState.INVALID,
                ExtensionStatus.CompatibilityCategory.INVALID,
                List.of(ExtensionStatus.CompatibilityCategory.INVALID),
                List.of("Manifest validation failed: " + err),
                List.of("Valid package.json required before any import or analysis"),
                "Manifest failed validation (" + String.join("; ", manifest.validationErrors()) + ")."
            );
        }

        Set<ExtensionStatus.CompatibilityCategory> cats = new LinkedHashSet<>();
        List<String> detected = new ArrayList<>();
        List<String> inferred = new ArrayList<>();
        List<ExtensionStatus.CompatibilityCategory> declarativeCats = new ArrayList<>();

        Set<String> points = new LinkedHashSet<>(manifest.detectedContributionPoints());
        for (var entry : DECLARATIVE_POINTS.entrySet()) {
            String key = entry.getKey();
            if (points.contains(key) && manifest.contributes().get(key) != null) {
                cats.add(entry.getValue());
                if (!declarativeCats.contains(entry.getValue())) {
                    declarativeCats.add(entry.getValue());
                }
                detected.add("Declarative contribution point (" + key + ")");
                inferred.add("Requires RKCC Milestone 06 declarative importer for " + key);
            }
        }

        boolean hasDebuggers = points.contains("debuggers") && manifest.contributes().get("debuggers") != null;
        if (hasDebuggers) {
            cats.add(ExtensionStatus.CompatibilityCategory.REQUIRES_DEBUG_ADAPTER);
            detected.add("Debug adapter contributions (contributes.debuggers)");
            inferred.add("Requires Debug Adapter Protocol (DAP) host client and debugger backend");
        }

        List<String> hostKeys = HOST_CONTRIBUTION_KEYS.stream()
            .filter(k -> points.contains(k) && manifest.contributes().get(k) != null)
            .toList();
        for (String hk : hostKeys) {
            detected.add("Host-wired contribution point (contributes." + hk + ")");
        }

        boolean requiresJsHost = manifest.hasExecutableEntryPoint()
            || !manifest.activationEvents().isEmpty()
            || !hostKeys.isEmpty();
        if (manifest.mainEntryPoint() != null) {
            detected.add("Node.js Extension Host entry point (main=" + manifest.mainEntryPoint() + ")");
        }
        if (manifest.browserEntryPoint() != null) {
            detected.add("Web Extension Host entry point (browser=" + manifest.browserEntryPoint() + ")");
        }
        if (!manifest.activationEvents().isEmpty()) {
            detected.add("Activation events declared (" + manifest.activationEvents().size() + ")");
        }
        if (requiresJsHost) {
            cats.add(ExtensionStatus.CompatibilityCategory.REQUIRES_JS_EXTENSION_HOST);
            inferred.add("JavaScript bundles require an isolated Extension Host runtime");
        }

        boolean lspSignal = containsLspHint(manifest.categories())
            || containsLspHint(manifest.keywords())
            || manifest.description().toLowerCase(Locale.ROOT).contains("language server")
            || manifest.description().toLowerCase(Locale.ROOT).contains("lsp")
            || manifest.extensionDependencies().stream().anyMatch(d -> d.contains("language"));
        if (lspSignal && (requiresJsHost || points.contains("languages"))) {
            cats.add(ExtensionStatus.CompatibilityCategory.REQUIRES_LANGUAGE_SERVER);
            inferred.add("Likely orchestrates an external Language Server Protocol (LSP) backend");
        }

        if (hasNativeBinary) {
            cats.add(ExtensionStatus.CompatibilityCategory.REQUIRES_NATIVE_DEPENDENCY);
            detected.add("Platform native binary artifact detected");
            inferred.add("Native OS binaries cannot execute directly inside RKCC Studio");
        }

        if (!manifest.extensionDependencies().isEmpty()) {
            detected.add("Extension dependencies: " + String.join(", ", manifest.extensionDependencies()));
        }
        if (!manifest.extensionPack().isEmpty()) {
            detected.add("Extension pack members: " + String.join(", ", manifest.extensionPack()));
        }
        String vscodeEngine = manifest.engines().get("vscode");
        if (vscodeEngine != null && !vscodeEngine.isBlank()) {
            detected.add("VS Code engine constraint: " + vscodeEngine);
        }

        ExtensionStatus.CompatibilityState state;
        ExtensionStatus.CompatibilityCategory primary;
        String explanation;

        if (hasDebuggers || hasNativeBinary || requiresJsHost
            || cats.contains(ExtensionStatus.CompatibilityCategory.REQUIRES_LANGUAGE_SERVER)) {
            state = ExtensionStatus.CompatibilityState.REQUIRES_HOST;
            if (cats.size() > 1 && cats.contains(ExtensionStatus.CompatibilityCategory.REQUIRES_JS_EXTENSION_HOST)
                && (!declarativeCats.isEmpty() || hasDebuggers || hasNativeBinary)) {
                primary = ExtensionStatus.CompatibilityCategory.MIXED_CONTRIBUTIONS;
                cats.add(ExtensionStatus.CompatibilityCategory.MIXED_CONTRIBUTIONS);
            } else if (cats.contains(ExtensionStatus.CompatibilityCategory.REQUIRES_DEBUG_ADAPTER)) {
                primary = ExtensionStatus.CompatibilityCategory.REQUIRES_DEBUG_ADAPTER;
            } else if (cats.contains(ExtensionStatus.CompatibilityCategory.REQUIRES_LANGUAGE_SERVER)) {
                primary = ExtensionStatus.CompatibilityCategory.REQUIRES_LANGUAGE_SERVER;
            } else if (cats.contains(ExtensionStatus.CompatibilityCategory.REQUIRES_NATIVE_DEPENDENCY)) {
                primary = ExtensionStatus.CompatibilityCategory.REQUIRES_NATIVE_DEPENDENCY;
            } else {
                primary = ExtensionStatus.CompatibilityCategory.REQUIRES_JS_EXTENSION_HOST;
            }
            explanation = "Extension declares executable JS entry points or protocol adapters requiring an external Extension Host.";
        } else if (!declarativeCats.isEmpty()) {
            state = ExtensionStatus.CompatibilityState.IMPORT_CANDIDATE;
            if (declarativeCats.size() > 1) {
                primary = ExtensionStatus.CompatibilityCategory.MIXED_CONTRIBUTIONS;
                cats.add(ExtensionStatus.CompatibilityCategory.MIXED_CONTRIBUTIONS);
            } else {
                primary = declarativeCats.get(0);
            }
            explanation = "Declares pure declarative resources without an executable JS entry point; candidate for future Milestone 06 import.";
        } else if (!manifest.extensionPack().isEmpty() && points.isEmpty()) {
            state = ExtensionStatus.CompatibilityState.MANIFEST_VALID;
            primary = ExtensionStatus.CompatibilityCategory.UNKNOWN;
            cats.add(primary);
            explanation = "Valid extension pack manifest referencing sibling extensions without standalone payload.";
        } else if (!points.isEmpty()) {
            state = ExtensionStatus.CompatibilityState.UNSUPPORTED;
            primary = ExtensionStatus.CompatibilityCategory.UNSUPPORTED;
            cats.add(primary);
            inferred.add("Declared contribution points have no RKCC Studio importer planned yet");
            explanation = "Valid manifest with unsupported contribution points: " + String.join(", ", points);
        } else {
            state = ExtensionStatus.CompatibilityState.UNKNOWN;
            primary = ExtensionStatus.CompatibilityCategory.UNKNOWN;
            cats.add(primary);
            explanation = "Valid manifest without recognized contribution points or executable entry points.";
        }

        return new ExtensionCompatibilityReport(
            state, primary, List.copyOf(cats), detected, inferred, explanation
        );
    }

    public static ExtensionContribution summarizeContribution(String key, JsonNode node) {
        int count = 0;
        List<String> items = new ArrayList<>();
        if (node != null) {
            if (node.isArray()) {
                count = node.size();
                for (int i = 0; i < Math.min(node.size(), 8); i++) {
                    JsonNode elem = node.get(i);
                    String label = firstNonEmpty(
                        textField(elem, "label"),
                        textField(elem, "id"),
                        textField(elem, "command"),
                        textField(elem, "title"),
                        textField(elem, "language"),
                        textField(elem, "scopeName"),
                        textField(elem, "key"),
                        elem.isTextual() ? elem.asText() : ""
                    );
                    if (!label.isEmpty()) {
                        items.add(label);
                    }
                }
            } else if (node.isObject()) {
                count = node.size();
                node.fieldNames().forEachRemaining(name -> {
                    if (items.size() < 8) {
                        items.add(name);
                    }
                });
            } else {
                count = 1;
            }
        }
        return new ExtensionContribution(key, ExtensionContribution.classifyPoint(key), count, items);
    }

    public static String sanitizeExternalUrl(JsonNode node) {
        if (node == null || node.isNull()) {
            return null;
        }
        String raw = null;
        if (node.isTextual()) {
            raw = node.asText().trim();
        } else if (node.isObject() && node.get("url") != null && node.get("url").isTextual()) {
            raw = node.get("url").asText().trim();
        }
        return validateExternalUrlString(raw);
    }

    public static String validateExternalUrlString(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String clean = raw.trim();
        if (clean.startsWith("git+")) {
            clean = clean.substring(4);
        }
        if (clean.endsWith(".git") && (clean.startsWith("https://") || clean.startsWith("http://"))) {
            clean = clean.substring(0, clean.length() - 4);
        }
        try {
            URI uri = URI.create(clean);
            String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
            if (("https".equals(scheme) || "http".equals(scheme))
                && uri.getHost() != null && !uri.getHost().isBlank()) {
                return clean;
            }
        } catch (IllegalArgumentException ignored) {
            return null;
        }
        return null;
    }

    private static String sanitizeRelativePath(String raw, List<String> warnings, String field) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String norm = raw.trim().replace('\\', '/');
        if (norm.startsWith("/") || Path.of(norm).isAbsolute()) {
            warnings.add("Rejected absolute path for manifest " + field + ": " + raw);
            return null;
        }
        for (String seg : norm.split("/")) {
            if ("..".equals(seg)) {
                warnings.add("Rejected traversal path for manifest " + field + ": " + raw);
                return null;
            }
        }
        return norm;
    }

    private static boolean containsLspHint(List<String> values) {
        for (String v : values) {
            String low = v.toLowerCase(Locale.ROOT);
            if (low.contains("language server") || low.contains("lsp") || low.contains("intellisense")) {
                return true;
            }
        }
        return false;
    }

    private static ExtensionManifest invalidManifest(
        String id, String name, String publisher, String version, List<String> errors
    ) {
        return new ExtensionManifest(
            id, name, name, publisher, version, "", null, List.of(), List.of(),
            null, null, null, Map.of(), List.of(), null, null,
            List.of(), List.of(), List.of(), Map.of(), List.of(), Map.of(),
            false, errors, List.of()
        );
    }

    private static String textField(JsonNode node, String field) {
        if (node == null || !node.isObject()) {
            return "";
        }
        JsonNode val = node.get(field);
        return (val != null && val.isTextual()) ? val.asText().trim() : "";
    }

    private static String nullableTextField(JsonNode node, String field) {
        String text = textField(node, field);
        return text.isEmpty() ? null : text;
    }

    private static List<String> stringList(JsonNode node) {
        if (node == null || !node.isArray()) {
            return List.of();
        }
        List<String> out = new ArrayList<>();
        for (JsonNode elem : node) {
            if (elem.isTextual() && !elem.asText().trim().isEmpty()) {
                out.add(elem.asText().trim());
            }
        }
        return out;
    }

    private static String nonBlank(String candidate, String fallback) {
        return (candidate == null || candidate.isBlank()) ? fallback : candidate;
    }

    private static String firstNonEmpty(String... values) {
        for (String v : values) {
            if (v != null && !v.isBlank()) {
                return v;
            }
        }
        return "";
    }
}
