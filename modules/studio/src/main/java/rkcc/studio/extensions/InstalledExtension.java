package rkcc.studio.extensions;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Immutable persisted descriptor representing an extension installed into RKCC Studio's own
 * storage directory, tracking multi-version availability, enablement, declarative resource counts,
 * and honest contribution activation status.
 */
public record InstalledExtension(
    String extensionId,
    String publisher,
    String name,
    String displayName,
    String activeVersion,
    List<String> installedVersions,
    boolean enabled,
    ExtensionSource.Kind installationSource,
    ExtensionStatus.CompatibilityState compatibilityState,
    ExtensionStatus.CompatibilityCategory compatibilityCategory,
    InstalledExtensionStatus.ContributionActivationStatus activationStatus,
    String installedAt,
    String updatedAt,
    Path packageDirectory,
    ExtensionManifest manifest,
    ExtensionCompatibilityReport compatibility,
    ResourceCounts resourceCounts,
    List<String> warnings
) {

    public record ResourceCounts(
        int themes,
        int snippets,
        int languages,
        int grammars
    ) {
        public static ResourceCounts zero() {
            return new ResourceCounts(0, 0, 0, 0);
        }

        public int totalDeclarative() {
            return themes + snippets + languages + grammars;
        }
    }

    public InstalledExtension {
        extensionId = Objects.requireNonNull(extensionId, "extensionId must not be null");
        publisher = Objects.requireNonNull(publisher, "publisher must not be null");
        name = Objects.requireNonNull(name, "name must not be null");
        displayName = displayName == null || displayName.isBlank() ? name : displayName;
        activeVersion = Objects.requireNonNull(activeVersion, "activeVersion must not be null");
        installedVersions = installedVersions == null || installedVersions.isEmpty()
            ? List.of(activeVersion) : List.copyOf(installedVersions);
        installationSource = installationSource == null
            ? ExtensionSource.Kind.VSIX_PACKAGE : installationSource;
        compatibilityState = compatibilityState == null
            ? ExtensionStatus.CompatibilityState.UNKNOWN : compatibilityState;
        compatibilityCategory = compatibilityCategory == null
            ? ExtensionStatus.CompatibilityCategory.UNKNOWN : compatibilityCategory;
        activationStatus = activationStatus == null
            ? InstalledExtensionStatus.ContributionActivationStatus.NONE : activationStatus;
        installedAt = installedAt == null ? "" : installedAt;
        updatedAt = updatedAt == null ? installedAt : updatedAt;
        Objects.requireNonNull(packageDirectory, "packageDirectory must not be null");
        Objects.requireNonNull(manifest, "manifest must not be null");
        Objects.requireNonNull(compatibility, "compatibility must not be null");
        resourceCounts = resourceCounts == null ? ResourceCounts.zero() : resourceCounts;
        warnings = warnings == null ? List.of() : List.copyOf(warnings);
    }

    public InstalledExtensionStatus.LifecycleState lifecycleState() {
        if (!enabled) {
            return InstalledExtensionStatus.LifecycleState.DISABLED;
        }
        return switch (activationStatus) {
            case ACTIVE -> InstalledExtensionStatus.LifecycleState.ENABLED;
            case PARTIALLY_ACTIVE -> InstalledExtensionStatus.LifecycleState.PARTIALLY_ACTIVE;
            case HOST_REQUIRED -> InstalledExtensionStatus.LifecycleState.REQUIRES_HOST;
            case UNSUPPORTED -> InstalledExtensionStatus.LifecycleState.UNSUPPORTED;
            case FAILED -> InstalledExtensionStatus.LifecycleState.FAILED;
            case DISABLED -> InstalledExtensionStatus.LifecycleState.DISABLED;
            case NONE -> InstalledExtensionStatus.LifecycleState.INSTALLED;
        };
    }

    public InstalledExtension withEnabledAndActivation(
        boolean nextEnabled,
        InstalledExtensionStatus.ContributionActivationStatus nextActivation,
        ResourceCounts nextCounts,
        List<String> nextWarnings,
        String timestamp
    ) {
        return new InstalledExtension(
            extensionId, publisher, name, displayName, activeVersion, installedVersions,
            nextEnabled, installationSource, compatibilityState, compatibilityCategory,
            nextActivation, installedAt, timestamp, packageDirectory, manifest,
            compatibility, nextCounts, nextWarnings
        );
    }

    public InstalledExtension withActiveVersion(
        String nextVersion,
        List<String> allVersions,
        Path nextPackageDir,
        ExtensionManifest nextManifest,
        ExtensionCompatibilityReport nextCompat,
        boolean nextEnabled,
        InstalledExtensionStatus.ContributionActivationStatus nextActivation,
        ResourceCounts nextCounts,
        List<String> nextWarnings,
        String timestamp
    ) {
        return new InstalledExtension(
            extensionId, publisher, name, nextManifest.displayName(), nextVersion, allVersions,
            nextEnabled, installationSource, nextCompat.state(), nextCompat.primaryCategory(),
            nextActivation, installedAt, timestamp, nextPackageDir, nextManifest,
            nextCompat, nextCounts, nextWarnings
        );
    }

    public ExtensionDescriptor toDescriptor() {
        return new ExtensionDescriptor(
            manifest,
            installationSource,
            packageDirectory,
            List.of(),
            installedVersions.size() > 1 ? installedVersions : List.of(),
            installedVersions.size() > 1,
            compatibility,
            true
        );
    }
}
