package rkcc.studio.extensions;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Atomic Jackson persistence repository for RKCC Studio's installed extensions registry
 * (`registry/installed-extensions.json`). Recovers gracefully from malformed JSON and detects
 * missing package directories on load.
 */
public final class InstalledExtensionRepository {

    public static final String SCHEMA_VERSION = "1.0.0";

    public record LoadOutcome(
        List<InstalledExtension> extensions,
        List<String> recoveryWarnings
    ) {
    }

    private final ObjectMapper mapper = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);
    private final ExtensionStoragePaths storagePaths;
    private final ExtensionCompatibilityAnalyzer compatibilityAnalyzer;
    private final ExtensionPackageValidator packageValidator;

    public InstalledExtensionRepository(
        ExtensionStoragePaths storagePaths,
        ExtensionCompatibilityAnalyzer compatibilityAnalyzer,
        ExtensionPackageValidator packageValidator
    ) {
        this.storagePaths = Objects.requireNonNull(storagePaths, "storagePaths must not be null");
        this.compatibilityAnalyzer = Objects.requireNonNull(
            compatibilityAnalyzer, "compatibilityAnalyzer must not be null");
        this.packageValidator = Objects.requireNonNull(packageValidator, "packageValidator must not be null");
    }

    public LoadOutcome load() {
        Path registryFile = storagePaths.installedRegistryFile();
        List<String> warnings = new ArrayList<>();
        if (!Files.isRegularFile(registryFile, LinkOption.NOFOLLOW_LINKS)) {
            return new LoadOutcome(List.of(), List.of());
        }

        JsonNode root;
        try {
            String raw = ExtensionPackageValidator.readBoundedUtf8(
                registryFile, ExtensionSecurityPolicy.MAX_MANIFEST_BYTES * 8);
            root = mapper.readTree(raw);
            if (root == null || !root.isObject()) {
                throw new IOException("Installed registry root must be a JSON object.");
            }
        } catch (IOException | ExtensionOperationException ex) {
            backupMalformedRegistry(registryFile, warnings, ex.getMessage());
            return new LoadOutcome(List.of(), warnings);
        }

        JsonNode arr = root.get("extensions");
        if (arr == null || !arr.isArray()) {
            return new LoadOutcome(List.of(), warnings);
        }

        List<InstalledExtension> loaded = new ArrayList<>();
        for (int i = 0; i < arr.size(); i++) {
            JsonNode item = arr.get(i);
            try {
                InstalledExtension parsed = parseInstalledRecord(item, warnings);
                if (parsed != null) {
                    loaded.add(parsed);
                }
            } catch (RuntimeException ex) {
                warnings.add("Skipped malformed installed record at index " + i + ": " + ex.getMessage());
            }
        }
        return new LoadOutcome(loaded, warnings);
    }

    public void save(List<InstalledExtension> extensions) throws IOException {
        Objects.requireNonNull(extensions, "extensions must not be null");
        storagePaths.ensureDirectoriesExist();
        Path registryFile = storagePaths.installedRegistryFile();
        Path parent = registryFile.getParent();

        Map<String, Object> root = new LinkedHashMap<>();
        root.put("schemaVersion", SCHEMA_VERSION);
        List<Map<String, Object>> serialized = new ArrayList<>();
        for (InstalledExtension ext : extensions) {
            serialized.add(toMap(ext));
        }
        root.put("extensions", serialized);

        String json = mapper.writeValueAsString(root) + System.lineSeparator();
        Path tmp = Files.createTempFile(parent != null ? parent : Path.of("."), ".installed-reg-", ".tmp");
        try {
            Files.writeString(tmp, json, StandardCharsets.UTF_8);
            try {
                Files.move(tmp, registryFile, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException ignored) {
                Files.move(tmp, registryFile, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    private InstalledExtension parseInstalledRecord(JsonNode node, List<String> globalWarnings) {
        if (node == null || !node.isObject()) {
            throw new IllegalArgumentException("installed entry must be an object");
        }
        String id = textOrEmpty(node.get("id"));
        String version = textOrEmpty(node.get("version"));
        if (id.isEmpty() || version.isEmpty()) {
            throw new IllegalArgumentException("missing id or version");
        }

        String safeId;
        String safeVersion;
        try {
            safeId = ExtensionSecurityPolicy.validateExtensionId(id);
            safeVersion = ExtensionSecurityPolicy.validateVersionSegment(version);
        } catch (ExtensionOperationException ex) {
            globalWarnings.add("Rejected unsafe persisted extension identifier/version: " + id + "@" + version);
            return null;
        }

        String publisher = textOrDefault(node.get("publisher"), "unknown");
        String name = textOrDefault(node.get("name"), safeId);
        String displayName = textOrDefault(node.get("displayName"), name);
        boolean enabled = node.path("enabled").asBoolean(false);
        ExtensionSource.Kind source = ExtensionSource.Kind.parseOrDefault(
            textOrEmpty(node.get("installationSource")), ExtensionSource.Kind.VSIX_PACKAGE);
        String installedAt = textOrEmpty(node.get("installedAt"));
        String updatedAt = textOrDefault(node.get("updatedAt"), installedAt);

        Path extRoot = storagePaths.installedExtensionRoot(safeId);
        List<String> versionsOnDisk = discoverValidVersionsOnDisk(extRoot, safeVersion);
        Path activePkgDir = storagePaths.installedExtensionVersionDir(safeId, safeVersion);
        List<String> recordWarnings = new ArrayList<>(stringList(node.get("warnings")));

        ExtensionManifest manifest;
        ExtensionCompatibilityReport compat;
        InstalledExtensionStatus.ContributionActivationStatus activationStatus;

        Path manifestFile = activePkgDir.resolve("package.json");
        if (!Files.isDirectory(activePkgDir, LinkOption.NOFOLLOW_LINKS)
            || !Files.isRegularFile(manifestFile, LinkOption.NOFOLLOW_LINKS)) {
            manifest = compatibilityAnalyzer.parsePackageManifestJson("", safeId);
            compat = compatibilityAnalyzer.analyze(manifest);
            activationStatus = InstalledExtensionStatus.ContributionActivationStatus.FAILED;
            enabled = false;
            String msg = "Installed extension files missing from storage (" + activePkgDir + ").";
            recordWarnings.add(msg);
            globalWarnings.add(safeId + "@" + safeVersion + ": " + msg);
        } else {
            try {
                manifest = packageValidator.parseAndValidateManifestFile(manifestFile, safeId);
                compat = compatibilityAnalyzer.analyze(manifest);
                activationStatus = InstalledExtensionStatus.ContributionActivationStatus.parseOrDefault(
                    textOrEmpty(node.get("activationStatus")),
                    enabled
                        ? InstalledExtensionStatus.ContributionActivationStatus.NONE
                        : InstalledExtensionStatus.ContributionActivationStatus.DISABLED
                );
            } catch (ExtensionOperationException ex) {
                manifest = compatibilityAnalyzer.parsePackageManifestJson("", safeId);
                compat = compatibilityAnalyzer.analyze(manifest);
                activationStatus = InstalledExtensionStatus.ContributionActivationStatus.FAILED;
                enabled = false;
                recordWarnings.add("Stored manifest failed validation on startup: " + ex.getMessage());
                globalWarnings.add(safeId + ": " + ex.getMessage());
            }
        }

        JsonNode contribNode = node.get("contributions");
        InstalledExtension.ResourceCounts counts = contribNode != null && contribNode.isObject()
            ? new InstalledExtension.ResourceCounts(
                contribNode.path("themes").asInt(0),
                contribNode.path("snippets").asInt(0),
                contribNode.path("languages").asInt(0),
                contribNode.path("grammars").asInt(0)
            )
            : InstalledExtension.ResourceCounts.zero();

        return new InstalledExtension(
            safeId,
            publisher,
            name,
            displayName,
            safeVersion,
            versionsOnDisk,
            enabled,
            source,
            compat.state(),
            compat.primaryCategory(),
            activationStatus,
            installedAt,
            updatedAt,
            activePkgDir,
            manifest,
            compat,
            counts,
            recordWarnings
        );
    }

    private List<String> discoverValidVersionsOnDisk(Path extRoot, String activeVersion) {
        List<String> versions = new ArrayList<>();
        if (Files.isDirectory(extRoot, LinkOption.NOFOLLOW_LINKS)) {
            try (var stream = Files.list(extRoot)) {
                for (Path child : stream.toList()) {
                    if (Files.isDirectory(child, LinkOption.NOFOLLOW_LINKS)
                        && Files.isRegularFile(child.resolve("package.json"), LinkOption.NOFOLLOW_LINKS)) {
                        String ver = child.getFileName().toString();
                        try {
                            versions.add(ExtensionSecurityPolicy.validateVersionSegment(ver));
                        } catch (ExtensionOperationException ignored) {
                            // Ignore stray directories not conforming to version policy
                        }
                    }
                }
            } catch (IOException ignored) {
                // Fall back to active version
            }
        }
        if (!versions.contains(activeVersion)) {
            versions.add(activeVersion);
        }
        versions.sort(SemVerComparator.INSTANCE);
        return versions;
    }

    private void backupMalformedRegistry(Path registryFile, List<String> warnings, String reason) {
        String stamp = java.time.OffsetDateTime.now().toString().replace(':', '-');
        Path backup = registryFile.resolveSibling("installed-extensions.corrupt-" + stamp + ".json");
        try {
            Files.move(registryFile, backup, StandardCopyOption.REPLACE_EXISTING);
            warnings.add(
                "Malformed installed registry backed up to " + backup.getFileName() + " (" + reason + ")."
            );
        } catch (IOException moveEx) {
            warnings.add("Malformed installed registry could not be loaded (" + reason + ").");
        }
    }

    private static Map<String, Object> toMap(InstalledExtension ext) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", ext.extensionId());
        m.put("publisher", ext.publisher());
        m.put("name", ext.name());
        m.put("displayName", ext.displayName());
        m.put("version", ext.activeVersion());
        m.put("installedVersions", ext.installedVersions());
        m.put("enabled", ext.enabled());
        m.put("installationSource", ext.installationSource().name());
        m.put("compatibility", ext.compatibilityState().name());
        m.put("compatibilityCategory", ext.compatibilityCategory().name());
        m.put("activationStatus", ext.activationStatus().name());
        m.put("installedAt", ext.installedAt());
        m.put("updatedAt", ext.updatedAt());

        Map<String, Object> c = new LinkedHashMap<>();
        c.put("themes", ext.resourceCounts().themes());
        c.put("snippets", ext.resourceCounts().snippets());
        c.put("languages", ext.resourceCounts().languages());
        c.put("grammars", ext.resourceCounts().grammars());
        m.put("contributions", c);
        m.put("warnings", ext.warnings());
        return m;
    }

    private static String textOrEmpty(JsonNode node) {
        return (node != null && node.isTextual()) ? node.asText().trim() : "";
    }

    private static String textOrDefault(JsonNode node, String fallback) {
        String val = textOrEmpty(node);
        return val.isEmpty() ? fallback : val;
    }

    private static List<String> stringList(JsonNode node) {
        if (node == null || !node.isArray()) {
            return List.of();
        }
        List<String> list = new ArrayList<>();
        for (JsonNode item : node) {
            if (item.isTextual() && !item.asText().isBlank()) {
                list.add(item.asText().trim());
            }
        }
        return list;
    }
}
