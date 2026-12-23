package rkcc.compiler.integration;

/**
 * Reusable benchmarking and structural metrics captured via {@link System#nanoTime()} across
 * compiler pipeline stages. Missing, skipped, or unsupported stages are represented as {@code null}
 * (never {@code 0}).
 */
public record CompilerMetrics(
        Long astGenerationTimeNanos,
        Long semanticAnalysisTimeNanos,
        Long tacGenerationTimeNanos,
        Long dependencyGraphTimeNanos,
        Long cfgGenerationTimeNanos,
        Long callGraphTimeNanos,
        Long optimizationTimeNanos,
        Long assemblyGenerationTimeNanos,
        Integer tacInstructionCountBeforeOpt,
        Integer tacInstructionCountAfterOpt,
        Integer temporaryVariableCount,
        Integer dependencyGraphNodeCount,
        Integer dependencyGraphEdgeCount,
        Integer cfgNodeCount,
        Integer cfgEdgeCount,
        Integer basicBlockCount,
        Integer callGraphNodeCount,
        Integer callGraphEdgeCount) {

    public static Double toMillis(Long nanos) {
        return nanos == null ? null : nanos / 1_000_000.0;
    }

    public Double astGenerationTimeMillis() {
        return toMillis(astGenerationTimeNanos);
    }

    public Double semanticAnalysisTimeMillis() {
        return toMillis(semanticAnalysisTimeNanos);
    }

    public Double tacGenerationTimeMillis() {
        return toMillis(tacGenerationTimeNanos);
    }

    public Double dependencyGraphTimeMillis() {
        return toMillis(dependencyGraphTimeNanos);
    }

    public Double cfgGenerationTimeMillis() {
        return toMillis(cfgGenerationTimeNanos);
    }

    public Double callGraphTimeMillis() {
        return toMillis(callGraphTimeNanos);
    }

    public Double optimizationTimeMillis() {
        return toMillis(optimizationTimeNanos);
    }

    public Double assemblyGenerationTimeMillis() {
        return toMillis(assemblyGenerationTimeNanos);
    }
}
