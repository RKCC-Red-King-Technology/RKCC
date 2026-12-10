package rkcc.studio.compiler.capabilities;

import java.util.List;
import java.util.Map;

/**
 * Verified optimization capabilities advertised by a compiler provider.
 */
public record OptimizationCapabilities(
    boolean supported,
    List<OptimizationLevel> supportedLevels,
    Map<OptimizationLevel, String> levelFlags,
    List<OptimizationPass> supportedPasses,
    boolean passSelectionSupported,
    boolean optimizationReportSupported,
    String passFlagPrefix,
    String reportFlag,
    String unavailableReason
) {

    public OptimizationCapabilities {
        supportedLevels = supportedLevels == null ? List.of() : List.copyOf(supportedLevels);
        levelFlags = levelFlags == null ? Map.of() : Map.copyOf(levelFlags);
        supportedPasses = supportedPasses == null ? List.of() : List.copyOf(supportedPasses);
        passFlagPrefix = passFlagPrefix == null ? "" : passFlagPrefix.trim();
        reportFlag = reportFlag == null ? "" : reportFlag.trim();
        unavailableReason = unavailableReason == null ? "" : unavailableReason.trim();
    }

    public static OptimizationCapabilities unsupported(String reason) {
        return new OptimizationCapabilities(
            false,
            List.of(),
            Map.of(),
            List.of(),
            false,
            false,
            "",
            "",
            reason == null || reason.isBlank()
                ? "Selected compiler backend does not expose optimization capabilities yet."
                : reason
        );
    }
}
