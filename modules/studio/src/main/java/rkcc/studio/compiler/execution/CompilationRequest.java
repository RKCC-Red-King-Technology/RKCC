package rkcc.studio.compiler.execution;

import rkcc.studio.compiler.acceleration.AccelerationConfiguration;
import rkcc.studio.compiler.capabilities.TargetPlatform;
import rkcc.studio.compiler.configuration.CompilerConfiguration;
import rkcc.studio.compiler.optimization.OptimizationConfiguration;

import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Immutable request describing a single compiler invocation bound to an explicit build ID.
 */
public record CompilationRequest(
    String buildId,
    String providerId,
    Path sourceFile,
    Path workspaceRoot,
    Path buildDirectory,
    TargetPlatform targetPlatform,
    CompilerConfiguration configuration,
    AccelerationConfiguration accelerationOverride,
    OptimizationConfiguration optimizationOverride,
    boolean requestNativeBuild,
    boolean benchmarkMode
) {

    public CompilationRequest {
        buildId = (buildId == null || buildId.isBlank()) ? UUID.randomUUID().toString() : buildId;
        providerId = Objects.requireNonNull(providerId, "providerId must not be null").trim();
        sourceFile = Objects.requireNonNull(sourceFile, "sourceFile must not be null").toAbsolutePath().normalize();
        workspaceRoot = workspaceRoot != null ? workspaceRoot.toAbsolutePath().normalize() : null;
        buildDirectory = Objects.requireNonNull(buildDirectory, "buildDirectory must not be null")
            .toAbsolutePath().normalize();
        targetPlatform = targetPlatform == null ? TargetPlatform.LINUX_X86_64 : targetPlatform;
        configuration = configuration == null ? CompilerConfiguration.defaults() : configuration;
        accelerationOverride = accelerationOverride != null
            ? accelerationOverride : configuration.acceleration();
        optimizationOverride = optimizationOverride != null
            ? optimizationOverride : configuration.optimization();
    }

    public static CompilationRequest create(
        String providerId,
        Path sourceFile,
        Path workspaceRoot,
        CompilerConfiguration config,
        boolean requestNativeBuild
    ) {
        CompilerConfiguration safeCfg = config != null ? config : CompilerConfiguration.defaults();
        Path buildDir = safeCfg.resolveSafeBuildDirectory(workspaceRoot, sourceFile);
        return new CompilationRequest(
            UUID.randomUUID().toString(),
            providerId,
            sourceFile,
            workspaceRoot,
            buildDir,
            safeCfg.targetPlatform(),
            safeCfg,
            safeCfg.acceleration(),
            safeCfg.optimization(),
            requestNativeBuild,
            false
        );
    }

    public List<String> safeExtraArgs() {
        return configuration.extraCompilerArgs();
    }
}
