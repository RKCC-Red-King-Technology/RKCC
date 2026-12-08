package rkcc.studio.compiler.benchmark;

import rkcc.studio.compiler.capabilities.CompilationStage;

import java.util.Map;

/**
 * Separates editor-measured wall-clock process elapsed duration (via {@code System.nanoTime()})
 * from compiler-reported internal stage timings so estimates are never confused with backend data.
 */
public record CompilationMetrics(
    double editorMeasuredTotalMs,
    Double compilerReportedTotalMs,
    Map<CompilationStage, Double> compilerStageTimingsMs,
    long totalArtifactBytes
) {

    public CompilationMetrics {
        compilerStageTimingsMs = compilerStageTimingsMs == null ? Map.of() : Map.copyOf(compilerStageTimingsMs);
    }

    public static CompilationMetrics editorOnly(double editorMeasuredTotalMs, long totalArtifactBytes) {
        return new CompilationMetrics(editorMeasuredTotalMs, null, Map.of(), totalArtifactBytes);
    }
}
