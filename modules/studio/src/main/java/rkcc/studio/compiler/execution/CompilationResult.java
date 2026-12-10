package rkcc.studio.compiler.execution;

import rkcc.studio.compiler.acceleration.AccelerationReport;
import rkcc.studio.compiler.artifacts.CompilerArtifact;
import rkcc.studio.compiler.artifacts.ExportedAstNode;
import rkcc.studio.compiler.artifacts.ExportedIrArtifact;
import rkcc.studio.compiler.artifacts.ExportedToken;
import rkcc.studio.compiler.benchmark.CompilationMetrics;
import rkcc.studio.compiler.capabilities.CompilationStage;
import rkcc.studio.compiler.capabilities.TargetPlatform;
import rkcc.studio.compiler.diagnostics.CompilerDiagnostic;
import rkcc.studio.compiler.optimization.OptimizationReport;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Immutable outcome of a compilation run bound to the {@code buildId} that produced every
 * diagnostic, artifact, metric, and optional AST/token/assembly snapshot.
 */
public record CompilationResult(
    String buildId,
    String providerId,
    String providerDisplayName,
    String compilerVersion,
    TargetPlatform targetPlatform,
    Path sourceFile,
    Path buildDirectory,
    boolean success,
    boolean cancelled,
    int exitCode,
    CompilationStage failedStage,
    Instant startedAt,
    Instant completedAt,
    List<String> executedCommand,
    String standardOutput,
    String standardError,
    List<CompilerDiagnostic> diagnostics,
    List<CompilerArtifact> artifacts,
    String assemblyText,
    Path primaryAssemblyFile,
    List<ExportedToken> tokens,
    ExportedAstNode astRoot,
    List<ExportedIrArtifact> irArtifacts,
    CompilationMetrics metrics,
    AccelerationReport accelerationReport,
    OptimizationReport optimizationReport,
    String summaryMessage
) {

    public CompilationResult {
        executedCommand = executedCommand == null ? List.of() : List.copyOf(executedCommand);
        standardOutput = standardOutput == null ? "" : standardOutput;
        standardError = standardError == null ? "" : standardError;
        diagnostics = diagnostics == null ? List.of() : List.copyOf(diagnostics);
        artifacts = artifacts == null ? List.of() : List.copyOf(artifacts);
        tokens = tokens == null ? List.of() : List.copyOf(tokens);
        irArtifacts = irArtifacts == null ? List.of() : List.copyOf(irArtifacts);
        summaryMessage = summaryMessage == null ? "" : summaryMessage;
    }

    public Optional<CompilerArtifact> findRunnableArtifact() {
        if (!success || cancelled) {
            return Optional.empty();
        }
        return artifacts.stream().filter(a -> !a.stale() && a.runnable()).findFirst();
    }

    public Optional<CompilerArtifact> findAssemblyArtifact() {
        return artifacts.stream().filter(a -> a.type() == rkcc.studio.compiler.artifacts.ArtifactType.ASSEMBLY).findFirst();
    }
}
