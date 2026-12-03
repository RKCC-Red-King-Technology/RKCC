package rkcc.studio.extensions;

import java.util.List;

/**
 * Immutable preliminary compatibility classification report for a discovered or inspected extension.
 */
public record ExtensionCompatibilityReport(
    ExtensionStatus.CompatibilityState state,
    ExtensionStatus.CompatibilityCategory primaryCategory,
    List<ExtensionStatus.CompatibilityCategory> categories,
    List<String> detectedRequirements,
    List<String> inferredRequirements,
    String explanation
) {

    public ExtensionCompatibilityReport {
        state = state == null ? ExtensionStatus.CompatibilityState.UNKNOWN : state;
        primaryCategory = primaryCategory == null
            ? ExtensionStatus.CompatibilityCategory.UNKNOWN : primaryCategory;
        categories = categories == null ? List.of(primaryCategory) : List.copyOf(categories);
        detectedRequirements = detectedRequirements == null ? List.of() : List.copyOf(detectedRequirements);
        inferredRequirements = inferredRequirements == null ? List.of() : List.copyOf(inferredRequirements);
        explanation = explanation == null ? "" : explanation;
    }
}
