package rkcc.studio.extensions;

import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

/**
 * Immutable extension discovery descriptor combining manifest metadata, source provenance,
 * multi-version tracking, and preliminary compatibility classification.
 */
public record ExtensionDescriptor(
    ExtensionManifest manifest,
    ExtensionSource.Kind installationSource,
    Path localPath,
    List<String> cliListedVersions,
    List<String> duplicateVersions,
    boolean duplicateVersion,
    ExtensionCompatibilityReport compatibility,
    boolean installedInRkcc
) {

    public ExtensionDescriptor {
        Objects.requireNonNull(manifest, "manifest must not be null");
        installationSource = installationSource == null
            ? ExtensionSource.Kind.USER_EXTENSIONS_DIR : installationSource;
        cliListedVersions = cliListedVersions == null ? List.of() : List.copyOf(cliListedVersions);
        duplicateVersions = duplicateVersions == null ? List.of() : List.copyOf(duplicateVersions);
        Objects.requireNonNull(compatibility, "compatibility must not be null");
    }

    public String extensionId() {
        return manifest.extensionId();
    }

    public String displayName() {
        return manifest.displayName();
    }

    public String publisher() {
        return manifest.publisher();
    }

    public String version() {
        return manifest.version();
    }

    /**
     * Unique instance key preserving duplicate / multi-version installations cleanly.
     */
    public String instanceKey() {
        String loc = localPath != null ? localPath.toString() : installationSource.name();
        return manifest.extensionId() + "@" + manifest.version() + "#" + loc;
    }
}
