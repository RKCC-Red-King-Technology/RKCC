package rkcc.studio.extensions;

import java.util.List;
import java.util.Map;

/**
 * Immutable validated representation of an extension's package.json manifest.
 */
public record ExtensionManifest(
    String extensionId,
    String name,
    String displayName,
    String publisher,
    String version,
    String description,
    String license,
    List<String> categories,
    List<String> keywords,
    String repositoryUrl,
    String homepageUrl,
    String iconRelativePath,
    Map<String, String> engines,
    List<String> activationEvents,
    String mainEntryPoint,
    String browserEntryPoint,
    List<String> extensionDependencies,
    List<String> extensionPack,
    List<String> detectedContributionPoints,
    Map<String, Object> contributes,
    List<ExtensionContribution> contributionSummaries,
    Map<String, Object> unknownFields,
    boolean manifestValid,
    List<String> validationErrors,
    List<String> validationWarnings
) {

    public ExtensionManifest {
        extensionId = nonNullOrEmpty(extensionId);
        name = nonNullOrEmpty(name);
        displayName = displayName == null || displayName.isBlank() ? name : displayName;
        publisher = nonNullOrEmpty(publisher);
        version = nonNullOrEmpty(version);
        description = nonNullOrEmpty(description);
        categories = categories == null ? List.of() : List.copyOf(categories);
        keywords = keywords == null ? List.of() : List.copyOf(keywords);
        engines = engines == null ? Map.of() : Map.copyOf(engines);
        activationEvents = activationEvents == null ? List.of() : List.copyOf(activationEvents);
        extensionDependencies = extensionDependencies == null ? List.of() : List.copyOf(extensionDependencies);
        extensionPack = extensionPack == null ? List.of() : List.copyOf(extensionPack);
        detectedContributionPoints = detectedContributionPoints == null
            ? List.of() : List.copyOf(detectedContributionPoints);
        contributes = contributes == null ? Map.of() : Map.copyOf(contributes);
        contributionSummaries = contributionSummaries == null
            ? List.of() : List.copyOf(contributionSummaries);
        unknownFields = unknownFields == null ? Map.of() : Map.copyOf(unknownFields);
        validationErrors = validationErrors == null ? List.of() : List.copyOf(validationErrors);
        validationWarnings = validationWarnings == null ? List.of() : List.copyOf(validationWarnings);
    }

    public boolean hasExecutableEntryPoint() {
        return (mainEntryPoint != null && !mainEntryPoint.isBlank())
            || (browserEntryPoint != null && !browserEntryPoint.isBlank());
    }

    private static String nonNullOrEmpty(String value) {
        return value == null ? "" : value;
    }
}
