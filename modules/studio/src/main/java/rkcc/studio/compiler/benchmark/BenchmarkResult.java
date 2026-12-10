package rkcc.studio.compiler.benchmark;

import rkcc.studio.compiler.capabilities.OptimizationLevel;
import rkcc.studio.compiler.capabilities.TargetPlatform;

import java.time.Instant;
import java.util.List;

/**
 * Reproducible persisted benchmark record capturing full environment metadata, raw samples,
 * calculated statistics, honest speedup/regression ratios, and output equivalence status.
 */
public record BenchmarkResult(
    String id,
    Instant timestamp,
    String compilerId,
    String compilerName,
    String compilerVersion,
    String operatingSystem,
    String architecture,
    TargetPlatform targetPlatform,
    String sourceFileName,
    BenchmarkRequest.BenchmarkMode mode,
    String methodologyLabel,
    int warmUpIterations,
    int requestedIterations,
    boolean accelerationEnabled,
    boolean optimizationEnabled,
    OptimizationLevel optimizationLevel,
    boolean success,
    boolean cancelled,
    String statusMessage,
    List<Double> primarySamplesMs,
    BenchmarkStatistics primaryStats,
    List<Double> comparisonSamplesMs,
    BenchmarkStatistics comparisonStats,
    double speedupRatio,
    double percentageImprovement,
    Boolean equivalentProgramOutput
) {

    public BenchmarkResult {
        primarySamplesMs = primarySamplesMs == null ? List.of() : List.copyOf(primarySamplesMs);
        comparisonSamplesMs = comparisonSamplesMs == null ? List.of() : List.copyOf(comparisonSamplesMs);
        statusMessage = statusMessage == null ? "" : statusMessage;
        methodologyLabel = methodologyLabel == null ? "Unverified Cache State" : methodologyLabel;
    }
}
