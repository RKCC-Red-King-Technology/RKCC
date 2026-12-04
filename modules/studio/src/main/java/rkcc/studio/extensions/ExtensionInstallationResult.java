package rkcc.studio.extensions;

import java.nio.file.Path;
import java.util.List;

/**
 * Structured outcome returned by transactional extension installation, local import, and
 * version-switching workflows.
 */
public record ExtensionInstallationResult(
    boolean success,
    boolean cancelled,
    boolean rolledBack,
    String extensionId,
    String displayName,
    String publisher,
    String version,
    ExtensionSource.Kind installationSource,
    Path installationLocation,
    ExtensionStatus.CompatibilityState compatibilityState,
    InstalledExtensionStatus.LifecycleState installationStatus,
    InstalledExtensionStatus.ContributionActivationStatus activationStatus,
    List<String> supportedContributions,
    List<String> unsupportedContributions,
    List<String> warnings,
    String failureReason,
    InstalledExtension installedExtension
) {

    public ExtensionInstallationResult {
        supportedContributions = supportedContributions == null ? List.of() : List.copyOf(supportedContributions);
        unsupportedContributions = unsupportedContributions == null ? List.of() : List.copyOf(unsupportedContributions);
        warnings = warnings == null ? List.of() : List.copyOf(warnings);
        failureReason = failureReason == null ? "" : failureReason;
    }

    public static ExtensionInstallationResult failed(
        boolean cancelled,
        boolean rolledBack,
        String extensionId,
        String displayName,
        String publisher,
        String version,
        ExtensionSource.Kind source,
        String failureReason
    ) {
        return new ExtensionInstallationResult(
            false,
            cancelled,
            rolledBack,
            extensionId == null ? "" : extensionId,
            displayName == null ? "" : displayName,
            publisher == null ? "" : publisher,
            version == null ? "" : version,
            source == null ? ExtensionSource.Kind.VSIX_PACKAGE : source,
            null,
            ExtensionStatus.CompatibilityState.UNKNOWN,
            InstalledExtensionStatus.LifecycleState.FAILED,
            InstalledExtensionStatus.ContributionActivationStatus.FAILED,
            List.of(),
            List.of(),
            List.of(),
            failureReason,
            null
        );
    }
}
