package rkcc.studio.compiler.benchmark;

/**
 * Runtime execution timing captured around the generated program using {@code System.nanoTime()}.
 */
public record ExecutionMetrics(
    double editorMeasuredRuntimeMs,
    Double processReportedRuntimeMs,
    int exitCode
) {
}
