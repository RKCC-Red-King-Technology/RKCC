package rkcc.studio.extensions;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Facade bridging existing Extensions Hub callers and ExtensionEntry views with the Milestone 05
 * ExtensionDiscoveryService, ExtensionRegistry, and hardened VsixInspectionService.
 */
public final class ExtensionCatalogService {

    public record VsixInspectionResult(
        Path vsixPath,
        String name,
        String publisher,
        String version,
        String description,
        boolean hasPackageManifest,
        VsixInspectionService.VsixInspectionReport report
    ) {
        public VsixInspectionResult(
            Path vsixPath,
            String name,
            String publisher,
            String version,
            String description,
            boolean hasPackageManifest
        ) {
            this(vsixPath, name, publisher, version, description, hasPackageManifest, null);
        }
    }

    private final ExtensionDiscoveryService discoveryService;

    public ExtensionCatalogService() {
        this(new ExtensionDiscoveryService(ExtensionStoragePaths.defaultPaths()));
    }

    public ExtensionCatalogService(Path extensionsDirectory) {
        this(new ExtensionDiscoveryService(new ExtensionStoragePaths(
            Objects.requireNonNull(extensionsDirectory, "extensionsDirectory must not be null"))));
    }

    public ExtensionCatalogService(ExtensionDiscoveryService discoveryService) {
        this.discoveryService = Objects.requireNonNull(
            discoveryService, "discoveryService must not be null");
    }

    public static Path defaultExtensionsDirectory() {
        return ExtensionStoragePaths.resolveDefaultRootDirectory();
    }

    public Path extensionsDirectory() {
        return discoveryService.storagePaths().rootDirectory();
    }

    public ExtensionDiscoveryService discoveryService() {
        return discoveryService;
    }

    public List<ExtensionEntry> entriesForCategory(ExtensionEntry.Status category, String searchQuery) {
        String needle = searchQuery == null ? "" : searchQuery.trim().toLowerCase(Locale.ROOT);
        List<ExtensionDescriptor> source = category == ExtensionEntry.Status.INSTALLED
            ? discoveryService.installedRegistry().toDescriptors()
            : discoveryService.registry().allExtensions();
        List<ExtensionEntry> mapped = source.stream()
            .filter(d -> switch (category) {
                case INSTALLED -> d.installedInRkcc();
                case AVAILABLE -> true;
                case RECOMMENDED -> d.compatibility().state()
                    == ExtensionStatus.CompatibilityState.IMPORT_CANDIDATE;
                case UPDATE_AVAILABLE -> false;
            })
            .map(ExtensionCatalogService::toExtensionEntry)
            .toList();

        if (needle.isEmpty()) {
            return Collections.unmodifiableList(mapped);
        }
        return mapped.stream()
            .filter(e -> e.displayName().toLowerCase(Locale.ROOT).contains(needle)
                || e.id().toLowerCase(Locale.ROOT).contains(needle)
                || e.description().toLowerCase(Locale.ROOT).contains(needle))
            .toList();
    }

    /**
     * Inspects a real .vsix archive (ZIP package) safely via VsixInspectionService without executing
     * external code or extracting archive contents.
     */
    public VsixInspectionResult inspectVsixArchive(Path vsixFile) throws IOException {
        VsixInspectionService.VsixInspectionReport report = discoveryService.inspectVsixPackage(vsixFile);
        ExtensionManifest m = report.extensionDescriptor().manifest();
        String desc = m.description() == null || m.description().isBlank()
            ? report.extensionDescriptor().compatibility().explanation()
            : m.description();
        return new VsixInspectionResult(
            report.vsixPath(),
            m.displayName().isBlank() ? report.vsixPath().getFileName().toString() : m.displayName(),
            m.publisher().isBlank() ? "Unspecified" : m.publisher(),
            m.version().isBlank() ? "Unspecified" : m.version(),
            desc,
            report.hasPackageManifest(),
            report
        );
    }

    private static ExtensionEntry toExtensionEntry(ExtensionDescriptor d) {
        return new ExtensionEntry(
            d.extensionId(),
            d.displayName(),
            d.publisher(),
            d.version(),
            d.manifest().description(),
            d.installedInRkcc() ? ExtensionEntry.Status.INSTALLED : ExtensionEntry.Status.AVAILABLE,
            d.installedInRkcc(),
            d.compatibility().explanation(),
            d.localPath()
        );
    }
}
