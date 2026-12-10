package rkcc.studio.compiler.execution;

import rkcc.studio.compiler.artifacts.CompilerArtifact;
import rkcc.studio.compiler.capabilities.TargetPlatform;

import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

/**
 * Execution request bound strictly to a verified successful compilation artifact.
 */
public record ExecutionRequest(
    String buildId,
    String providerId,
    TargetPlatform targetPlatform,
    Path workingDirectory,
    Path sourceFile,
    CompilerArtifact artifact,
    List<String> programArgs,
    String standardInput
) {

    public ExecutionRequest {
        buildId = Objects.requireNonNull(buildId, "buildId must not be null");
        providerId = Objects.requireNonNull(providerId, "providerId must not be null");
        targetPlatform = targetPlatform == null ? TargetPlatform.JVM_BYTECODE : targetPlatform;
        workingDirectory = workingDirectory != null
            ? workingDirectory.toAbsolutePath().normalize()
            : Path.of(".").toAbsolutePath().normalize();
        artifact = Objects.requireNonNull(artifact, "artifact must not be null");
        programArgs = programArgs == null ? List.of() : List.copyOf(programArgs);
        standardInput = standardInput == null ? "" : standardInput;
    }
}
