package rkcc.studio.extensions;

import java.util.List;

/**
 * Immutable versioned extension discovery inventory exchanged between Python capture and Java.
 */
public record ExtensionInventory(
    String schemaVersion,
    String captureTimestamp,
    String platform,
    List<ExtensionSource.DiscoverySourceInfo> discoverySources,
    InventorySummary summary,
    List<String> warnings,
    List<String> errors,
    List<ExtensionDescriptor> extensions
) {

    public static final String CURRENT_SCHEMA_VERSION = "1.0.0";

    public record InventorySummary(
        int totalDiscovered,
        int uniqueExtensionIds,
        int validManifests,
        int invalidManifests,
        int duplicateRecords,
        int importCandidates,
        int requiresHostCount,
        int unsupportedCount,
        int unknownCount
    ) {
        public static InventorySummary empty() {
            return new InventorySummary(0, 0, 0, 0, 0, 0, 0, 0, 0);
        }
    }

    public ExtensionInventory {
        schemaVersion = schemaVersion == null || schemaVersion.isBlank()
            ? CURRENT_SCHEMA_VERSION : schemaVersion;
        captureTimestamp = captureTimestamp == null ? "" : captureTimestamp;
        platform = platform == null ? "" : platform;
        discoverySources = discoverySources == null ? List.of() : List.copyOf(discoverySources);
        summary = summary == null ? InventorySummary.empty() : summary;
        warnings = warnings == null ? List.of() : List.copyOf(warnings);
        errors = errors == null ? List.of() : List.copyOf(errors);
        extensions = extensions == null ? List.of() : List.copyOf(extensions);
    }

    public static ExtensionInventory empty() {
        return new ExtensionInventory(
            CURRENT_SCHEMA_VERSION,
            "",
            "",
            List.of(),
            InventorySummary.empty(),
            List.of(),
            List.of(),
            List.of()
        );
    }
}
