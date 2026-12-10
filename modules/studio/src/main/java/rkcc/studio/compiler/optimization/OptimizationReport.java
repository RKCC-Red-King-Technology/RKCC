package rkcc.studio.compiler.optimization;

import rkcc.studio.compiler.capabilities.OptimizationLevel;

import java.util.List;
import java.util.Map;

/**
 * Structured optimization summary emitted by backends supporting optimization passes or reports.
 */
public record OptimizationReport(
    boolean supported,
    boolean enabled,
    OptimizationLevel level,
    List<String> appliedPasses,
    Map<String, String> passSummaries,
    Long codeSizeBytesBefore,
    Long codeSizeBytesAfter,
    String rawReportText
) {

    public OptimizationReport {
        level = level == null ? OptimizationLevel.NONE : level;
        appliedPasses = appliedPasses == null ? List.of() : List.copyOf(appliedPasses);
        passSummaries = passSummaries == null ? Map.of() : Map.copyOf(passSummaries);
        rawReportText = rawReportText == null ? "" : rawReportText;
    }

    public static OptimizationReport unavailable(String note) {
        return new OptimizationReport(
            false,
            false,
            OptimizationLevel.NONE,
            List.of(),
            Map.of(),
            null,
            null,
            note == null ? "" : note
        );
    }
}
