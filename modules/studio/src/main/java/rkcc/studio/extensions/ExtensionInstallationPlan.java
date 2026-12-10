package rkcc.studio.extensions;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

/**
 * Preview plan built after package inspection and security validation prior to user confirmation.
 */
public record ExtensionInstallationPlan(
    OperationKind operationKind,
    ExtensionSource.Kind installationSource,
    Path sourcePath,
    long packageSizeBytes,
    ExtensionManifest manifest,
    ExtensionCompatibilityReport compatibility,
    ExtensionDependencyResolver.DependencyReport dependencyReport,
    List<String> supportedContributionsSummary,
    List<String> unsupportedContributionsSummary,
    List<String> securityWarnings,
    String existingActiveVersion,
    List<String> existingInstalledVersions,
    Path destinationVersionDirectory
) {

    public enum OperationKind {
        INSTALL_VSIX("Install VSIX Package"),
        IMPORT_LOCAL_DIRECTORY("Import Local VS Code Extension"),
        UPGRADE("Upgrade Extension"),
        DOWNGRADE("Downgrade Extension"),
        REINSTALL("Reinstall Same Version");

        private final String displayLabel;

        OperationKind(String displayLabel) {
            this.displayLabel = displayLabel;
        }

        public String displayLabel() {
            return displayLabel;
        }
    }

    public ExtensionInstallationPlan {
        supportedContributionsSummary = supportedContributionsSummary == null
            ? List.of() : List.copyOf(supportedContributionsSummary);
        unsupportedContributionsSummary = unsupportedContributionsSummary == null
            ? List.of() : List.copyOf(unsupportedContributionsSummary);
        securityWarnings = securityWarnings == null ? List.of() : List.copyOf(securityWarnings);
        existingInstalledVersions = existingInstalledVersions == null
            ? List.of() : List.copyOf(existingInstalledVersions);
    }

    public Optional<String> existingVersionOptional() {
        return Optional.ofNullable(existingActiveVersion);
    }
}
