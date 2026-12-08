package rkcc.studio.compiler.execution;

import rkcc.studio.compiler.benchmark.ExecutionMetrics;

import java.time.Instant;
import java.util.List;

/**
 * Immutable outcome of executing a compiled program artifact (JVM or verified native binary).
 */
public record ExecutionResult(
    String buildId,
    boolean success,
    boolean cancelled,
    int exitCode,
    Instant startedAt,
    Instant completedAt,
    List<String> executedCommand,
    String standardOutput,
    String standardError,
    ExecutionMetrics metrics,
    String summaryMessage
) {

    public ExecutionResult {
        executedCommand = executedCommand == null ? List.of() : List.copyOf(executedCommand);
        standardOutput = standardOutput == null ? "" : standardOutput;
        standardError = standardError == null ? "" : standardError;
        summaryMessage = summaryMessage == null ? "" : summaryMessage;
    }
}
