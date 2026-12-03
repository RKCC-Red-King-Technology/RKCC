package rkcc.studio.extensions;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Jackson-backed repository for reading and atomically persisting structured extension inventories.
 */
public final class ExtensionInventoryRepository {

    private static final long MAX_INVENTORY_FILE_BYTES = 32L * 1024L * 1024L;

    private final ObjectMapper mapper = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);
    private final ExtensionCompatibilityAnalyzer compatibilityAnalyzer;

    public ExtensionInventoryRepository() {
        this(new ExtensionCompatibilityAnalyzer());
    }

    public ExtensionInventoryRepository(ExtensionCompatibilityAnalyzer compatibilityAnalyzer) {
        this.compatibilityAnalyzer = Objects.requireNonNull(
            compatibilityAnalyzer, "compatibilityAnalyzer must not be null");
    }

    public ExtensionInventory load(Path inventoryFile) throws IOException {
        Objects.requireNonNull(inventoryFile, "inventoryFile must not be null");
        Path normalized = inventoryFile.toAbsolutePath().normalize();
        if (!Files.isRegularFile(normalized)) {
            throw new IOException("Extension inventory file does not exist: " + normalized);
        }
        long size = Files.size(normalized);
        if (size > MAX_INVENTORY_FILE_BYTES) {
            throw new IOException("Extension inventory file exceeds 32 MB safety limit: " + normalized);
        }
        String json = Files.readString(normalized, StandardCharsets.UTF_8);
        return parseJson(json);
    }

    public ExtensionInventory parseJson(String rawJson) throws IOException {
        if (rawJson == null || rawJson.isBlank()) {
            throw new IOException("Extension inventory JSON is empty.");
        }
        JsonNode root;
        try {
            root = mapper.readTree(rawJson);
        } catch (IOException ex) {
            throw new IOException("Malformed extension inventory JSON: " + ex.getMessage(), ex);
        }
        if (root == null || !root.isObject()) {
            throw new IOException("Extension inventory root must be a JSON object.");
        }

        String schemaVersion = textOrDefault(root.get("schemaVersion"), ExtensionInventory.CURRENT_SCHEMA_VERSION);
        String captureTimestamp = textOrDefault(root.get("captureTimestamp"), "");
        String platform = textOrDefault(root.get("platform"), "");

        List<ExtensionSource.DiscoverySourceInfo> sources = new ArrayList<>();
        JsonNode sourcesNode = root.get("discoverySources");
        if (sourcesNode != null && sourcesNode.isArray()) {
            for (JsonNode src : sourcesNode) {
                if (src != null && src.isObject()) {
                    sources.add(new ExtensionSource.DiscoverySourceInfo(
                        textOrDefault(src.get("sourceId"), ""),
                        ExtensionSource.Kind.parseOrDefault(
                            textOrDefault(src.get("sourceType"), ""),
                            ExtensionSource.Kind.USER_EXTENSIONS_DIR
                        ),
                        textOrDefault(src.get("location"), ""),
                        boolOrDefault(src.get("available"), false),
                        intOrDefault(src.get("discoveredCount"), 0),
                        textOrDefault(src.get("notes"), "")
                    ));
                }
            }
        }

        List<String> warnings = new ArrayList<>(stringList(root.get("warnings")));
        List<String> errors = new ArrayList<>(stringList(root.get("errors")));

        List<ExtensionDescriptor> descriptors = new ArrayList<>();
        JsonNode extArray = root.get("extensions");
        if (extArray != null && extArray.isArray()) {
            for (int i = 0; i < extArray.size(); i++) {
                JsonNode item = extArray.get(i);
                try {
                    descriptors.add(parseExtensionRecord(item));
                } catch (RuntimeException ex) {
                    warnings.add("Skipped malformed inventory entry at index " + i + ": " + ex.getMessage());
                }
            }
        }

        ExtensionInventory.InventorySummary summary = parseSummary(root.get("summary"), descriptors);
        return new ExtensionInventory(
            schemaVersion,
            captureTimestamp,
            platform,
            sources,
            summary,
            warnings,
            errors,
            descriptors
        );
    }

    public void save(Path targetFile, ExtensionInventory inventory) throws IOException {
        Objects.requireNonNull(targetFile, "targetFile must not be null");
        Objects.requireNonNull(inventory, "inventory must not be null");
        Path normalized = targetFile.toAbsolutePath().normalize();
        Path parent = normalized.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }

        Map<String, Object> root = toSerializableMap(inventory);
        String json = mapper.writeValueAsString(root) + System.lineSeparator();
        Path tmp = Files.createTempFile(parent != null ? parent : Path.of("."), ".rkcc-inv-", ".tmp");
        try {
            Files.writeString(tmp, json, StandardCharsets.UTF_8);
            try {
                Files.move(tmp, normalized, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException ignored) {
                Files.move(tmp, normalized, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    private ExtensionDescriptor parseExtensionRecord(JsonNode node) {
        if (node == null || !node.isObject()) {
            throw new IllegalArgumentException("extension record must be a JSON object");
        }
        String publisher = textOrDefault(node.get("publisher"), "unknown");
        String name = textOrDefault(node.get("name"), "unknown");
        String rawId = textOrDefault(node.get("extensionId"), "");
        String extensionId = rawId.isEmpty()
            ? (publisher.toLowerCase(Locale.ROOT) + "." + name.toLowerCase(Locale.ROOT))
            : rawId;
        String displayName = textOrDefault(node.get("displayName"), name);
        String version = textOrDefault(node.get("version"), "0.0.0-invalid");
        String description = textOrDefault(node.get("description"), "");
        String license = nullableText(node.get("license"));
        List<String> categories = stringList(node.get("categories"));
        List<String> keywords = stringList(node.get("keywords"));
        String repositoryUrl = ExtensionCompatibilityAnalyzer.validateExternalUrlString(
            nullableText(node.get("repositoryUrl")));
        String homepageUrl = ExtensionCompatibilityAnalyzer.validateExternalUrlString(
            nullableText(node.get("homepageUrl")));
        String iconRel = sanitizeRelativePathOrNull(nullableText(node.get("iconRelativePath")));
        Map<String, String> engines = stringMap(node.get("engines"));
        List<String> activationEvents = stringList(node.get("activationEvents"));
        String mainEntry = sanitizeRelativePathOrNull(nullableText(node.get("mainEntryPoint")));
        String browserEntry = sanitizeRelativePathOrNull(nullableText(node.get("browserEntryPoint")));
        List<String> dependencies = stringList(node.get("extensionDependencies"));
        List<String> pack = stringList(node.get("extensionPack"));

        Map<String, Object> contributes = new LinkedHashMap<>();
        List<ExtensionContribution> contribSummaries = new ArrayList<>();
        JsonNode contribNode = node.get("contributes");
        if (contribNode != null && contribNode.isObject()) {
            List<String> keys = new ArrayList<>();
            contribNode.fieldNames().forEachRemaining(keys::add);
            Collections.sort(keys);
            for (String key : keys) {
                JsonNode val = contribNode.get(key);
                contributes.put(key, mapper.convertValue(val, Object.class));
                contribSummaries.add(ExtensionCompatibilityAnalyzer.summarizeContribution(key, val));
            }
        }

        List<String> detectedPoints = new ArrayList<>(stringList(node.get("detectedContributionPoints")));
        if (detectedPoints.isEmpty() && !contributes.isEmpty()) {
            detectedPoints.addAll(contributes.keySet());
        }

        Map<String, Object> unknownFields = new LinkedHashMap<>();
        JsonNode unknownNode = node.get("unknownFields");
        if (unknownNode != null && unknownNode.isObject()) {
            unknownNode.fields().forEachRemaining(e ->
                unknownFields.put(e.getKey(), mapper.convertValue(e.getValue(), Object.class)));
        }

        boolean manifestValid = boolOrDefault(node.get("manifestValid"), true);
        List<String> valErrors = stringList(node.get("validationErrors"));
        List<String> valWarnings = stringList(node.get("validationWarnings"));

        ExtensionManifest manifest = new ExtensionManifest(
            extensionId,
            name,
            displayName,
            publisher,
            version,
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
            pack,
            detectedPoints,
            contributes,
            contribSummaries,
            unknownFields,
            manifestValid,
            valErrors,
            valWarnings
        );

        ExtensionCompatibilityReport compat = parseCompatibility(node.get("compatibility"), manifest);
        ExtensionSource.Kind sourceKind = ExtensionSource.Kind.parseOrDefault(
            textOrDefault(node.get("installationSource"), ""),
            ExtensionSource.Kind.IMPORTED_INVENTORY
        );
        String localPathRaw = nullableText(node.get("localPath"));
        Path localPath = localPathRaw != null ? Path.of(localPathRaw) : null;
        List<String> cliVersions = stringList(node.get("cliListedVersions"));
        List<String> duplicateVersions = stringList(node.get("duplicateVersions"));
        boolean duplicateVersion = boolOrDefault(node.get("isDuplicateVersion"), false);
        boolean installedInRkcc = boolOrDefault(node.get("installedInRkcc"), false);

        return new ExtensionDescriptor(
            manifest,
            sourceKind,
            localPath,
            cliVersions,
            duplicateVersions,
            duplicateVersion,
            compat,
            installedInRkcc
        );
    }

    private ExtensionCompatibilityReport parseCompatibility(JsonNode compatNode, ExtensionManifest manifest) {
        if (compatNode == null || !compatNode.isObject()) {
            return compatibilityAnalyzer.analyze(manifest);
        }
        ExtensionStatus.CompatibilityState state = ExtensionStatus.CompatibilityState.parseOrDefault(
            textOrDefault(compatNode.get("state"), ""),
            ExtensionStatus.CompatibilityState.UNKNOWN
        );
        ExtensionStatus.CompatibilityCategory primary = ExtensionStatus.CompatibilityCategory.parseOrDefault(
            textOrDefault(compatNode.get("primaryCategory"), ""),
            ExtensionStatus.CompatibilityCategory.UNKNOWN
        );
        List<ExtensionStatus.CompatibilityCategory> cats = new ArrayList<>();
        JsonNode catsNode = compatNode.get("categories");
        if (catsNode != null && catsNode.isArray()) {
            for (JsonNode c : catsNode) {
                cats.add(ExtensionStatus.CompatibilityCategory.parseOrDefault(
                    c.asText(""), ExtensionStatus.CompatibilityCategory.UNKNOWN));
            }
        }
        if (cats.isEmpty()) {
            cats.add(primary);
        }
        return new ExtensionCompatibilityReport(
            state,
            primary,
            cats,
            stringList(compatNode.get("detectedRequirements")),
            stringList(compatNode.get("inferredRequirements")),
            textOrDefault(compatNode.get("explanation"), "")
        );
    }

    private static ExtensionInventory.InventorySummary parseSummary(
        JsonNode node,
        List<ExtensionDescriptor> descriptors
    ) {
        if (node != null && node.isObject()) {
            return new ExtensionInventory.InventorySummary(
                intOrDefault(node.get("totalDiscovered"), descriptors.size()),
                intOrDefault(node.get("uniqueExtensionIds"), descriptors.size()),
                intOrDefault(node.get("validManifests"), 0),
                intOrDefault(node.get("invalidManifests"), 0),
                intOrDefault(node.get("duplicateRecords"), 0),
                intOrDefault(node.get("importCandidates"), 0),
                intOrDefault(node.get("requiresHostCount"), 0),
                intOrDefault(node.get("unsupportedCount"), 0),
                intOrDefault(node.get("unknownCount"), 0)
            );
        }
        int valid = (int) descriptors.stream().filter(d -> d.manifest().manifestValid()).count();
        int invalid = descriptors.size() - valid;
        int dups = (int) descriptors.stream().filter(ExtensionDescriptor::duplicateVersion).count();
        int importCand = (int) descriptors.stream()
            .filter(d -> d.compatibility().state() == ExtensionStatus.CompatibilityState.IMPORT_CANDIDATE)
            .count();
        int hostReq = (int) descriptors.stream()
            .filter(d -> d.compatibility().state() == ExtensionStatus.CompatibilityState.REQUIRES_HOST)
            .count();
        int unsup = (int) descriptors.stream()
            .filter(d -> d.compatibility().state() == ExtensionStatus.CompatibilityState.UNSUPPORTED)
            .count();
        int unk = Math.max(0, descriptors.size() - invalid - importCand - hostReq - unsup);
        int uniqueIds = (int) descriptors.stream().map(ExtensionDescriptor::extensionId).distinct().count();
        return new ExtensionInventory.InventorySummary(
            descriptors.size(), uniqueIds, valid, invalid, dups, importCand, hostReq, unsup, unk
        );
    }

    private static Map<String, Object> toSerializableMap(ExtensionInventory inv) {
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("schemaVersion", inv.schemaVersion());
        root.put("captureTimestamp", inv.captureTimestamp());
        root.put("platform", inv.platform());

        List<Map<String, Object>> sourcesList = new ArrayList<>();
        for (ExtensionSource.DiscoverySourceInfo src : inv.discoverySources()) {
            Map<String, Object> sMap = new LinkedHashMap<>();
            sMap.put("sourceId", src.sourceId());
            sMap.put("sourceType", src.sourceType().name());
            sMap.put("location", src.location());
            sMap.put("available", src.available());
            sMap.put("discoveredCount", src.discoveredCount());
            sMap.put("notes", src.notes());
            sourcesList.add(sMap);
        }
        root.put("discoverySources", sourcesList);

        Map<String, Object> sumMap = new LinkedHashMap<>();
        var s = inv.summary();
        sumMap.put("totalDiscovered", s.totalDiscovered());
        sumMap.put("uniqueExtensionIds", s.uniqueExtensionIds());
        sumMap.put("validManifests", s.validManifests());
        sumMap.put("invalidManifests", s.invalidManifests());
        sumMap.put("duplicateRecords", s.duplicateRecords());
        sumMap.put("importCandidates", s.importCandidates());
        sumMap.put("requiresHostCount", s.requiresHostCount());
        sumMap.put("unsupportedCount", s.unsupportedCount());
        sumMap.put("unknownCount", s.unknownCount());
        root.put("summary", sumMap);

        root.put("warnings", inv.warnings());
        root.put("errors", inv.errors());

        List<Map<String, Object>> extList = new ArrayList<>();
        for (ExtensionDescriptor ext : inv.extensions()) {
            ExtensionManifest m = ext.manifest();
            ExtensionCompatibilityReport c = ext.compatibility();
            Map<String, Object> eMap = new LinkedHashMap<>();
            eMap.put("extensionId", m.extensionId());
            eMap.put("name", m.name());
            eMap.put("displayName", m.displayName());
            eMap.put("publisher", m.publisher());
            eMap.put("version", m.version());
            eMap.put("description", m.description());
            eMap.put("license", m.license());
            eMap.put("categories", m.categories());
            eMap.put("keywords", m.keywords());
            eMap.put("repositoryUrl", m.repositoryUrl());
            eMap.put("homepageUrl", m.homepageUrl());
            eMap.put("iconRelativePath", m.iconRelativePath());
            eMap.put("engines", m.engines());
            eMap.put("activationEvents", m.activationEvents());
            eMap.put("mainEntryPoint", m.mainEntryPoint());
            eMap.put("browserEntryPoint", m.browserEntryPoint());
            eMap.put("extensionDependencies", m.extensionDependencies());
            eMap.put("extensionPack", m.extensionPack());
            eMap.put("contributes", m.contributes());
            eMap.put("detectedContributionPoints", m.detectedContributionPoints());
            eMap.put("unknownFields", m.unknownFields());
            eMap.put("installationSource", ext.installationSource().name());
            eMap.put("localPath", ext.localPath() != null ? ext.localPath().toString() : null);
            eMap.put("cliListedVersions", ext.cliListedVersions());
            eMap.put("duplicateVersions", ext.duplicateVersions());
            eMap.put("isDuplicateVersion", ext.duplicateVersion());
            eMap.put("manifestValid", m.manifestValid());
            eMap.put("validationErrors", m.validationErrors());
            eMap.put("validationWarnings", m.validationWarnings());
            eMap.put("installedInRkcc", ext.installedInRkcc());

            Map<String, Object> cMap = new LinkedHashMap<>();
            cMap.put("state", c.state().name());
            cMap.put("primaryCategory", c.primaryCategory().name());
            cMap.put("categories", c.categories().stream().map(Enum::name).toList());
            cMap.put("detectedRequirements", c.detectedRequirements());
            cMap.put("inferredRequirements", c.inferredRequirements());
            cMap.put("explanation", c.explanation());
            eMap.put("compatibility", cMap);

            extList.add(eMap);
        }
        root.put("extensions", extList);
        return root;
    }

    private static String sanitizeRelativePathOrNull(String path) {
        if (path == null || path.isBlank()) {
            return null;
        }
        String norm = path.replace('\\', '/').trim();
        if (norm.startsWith("/") || Path.of(norm).isAbsolute()) {
            return null;
        }
        for (String seg : norm.split("/")) {
            if ("..".equals(seg)) {
                return null;
            }
        }
        return norm;
    }

    private static String textOrDefault(JsonNode node, String fallback) {
        return (node != null && node.isTextual()) ? node.asText().trim() : fallback;
    }

    private static String nullableText(JsonNode node) {
        if (node == null || node.isNull() || !node.isTextual()) {
            return null;
        }
        String v = node.asText().trim();
        return v.isEmpty() ? null : v;
    }

    private static boolean boolOrDefault(JsonNode node, boolean fallback) {
        return (node != null && node.isBoolean()) ? node.asBoolean() : fallback;
    }

    private static int intOrDefault(JsonNode node, int fallback) {
        return (node != null && node.isInt()) ? node.asInt() : fallback;
    }

    private static List<String> stringList(JsonNode node) {
        if (node == null || !node.isArray()) {
            return List.of();
        }
        List<String> list = new ArrayList<>();
        for (JsonNode n : node) {
            if (n.isTextual() && !n.asText().trim().isEmpty()) {
                list.add(n.asText().trim());
            }
        }
        return list;
    }

    private static Map<String, String> stringMap(JsonNode node) {
        if (node == null || !node.isObject()) {
            return Map.of();
        }
        Map<String, String> map = new LinkedHashMap<>();
        node.fields().forEachRemaining(e -> {
            if (e.getValue().isTextual()) {
                map.put(e.getKey(), e.getValue().asText());
            }
        });
        return map;
    }
}
