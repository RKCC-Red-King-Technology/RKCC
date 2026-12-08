package rkcc.studio.compiler.benchmark;

import rkcc.studio.compiler.acceleration.AccelerationConfiguration;
import rkcc.studio.compiler.capabilities.TargetPlatform;
import rkcc.studio.compiler.configuration.CompilerConfiguration;
import rkcc.studio.compiler.optimization.OptimizationConfiguration;

import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

/**
 * Repeatable benchmark suite request supporting bounded warm-up and measurement iterations across
 * compilation, execution, acceleration comparison, and optimization comparison.
 */
public record BenchmarkRequest(
    Path sourceFile,
    Path workspaceRoot,
    String providerId,
    TargetPlatform targetPlatform,
    BenchmarkMode mode,
    int warmUpIterations,
    int measuredIterations,
    CompilerConfiguration configuration,
    AccelerationConfiguration accelerationConfig,
    OptimizationConfiguration optimizationConfig,
    List<String> programArgs
) {

    public enum BenchmarkMode {
        COMPILE_BENCHMARK("Compilation Time"),
        EXECUTION_BENCHMARK("Program Execution Time"),
        ACCELERATED_VS_BASELINE("Baseline vs Accelerated Compilation"),
        OPTIMIZED_VS_BASELINE("Unoptimized vs Optimized Execution");

        private final String displayName;

        BenchmarkMode(String displayName) {
            this.displayName = displayName;
        }

        public String displayName() {
            return displayName;
        }
    }

    public static final int MAX_ITERATIONS = 50;

    public BenchmarkRequest {
        sourceFile = Objects.requireNonNull(sourceFile, "sourceFile must not be null").toAbsolutePath().normalize();
        workspaceRoot = workspaceRoot != null ? workspaceRoot.toAbsolutePath().normalize() : null;
        providerId = Objects.requireNonNull(providerId, "providerId must not be null").trim();
        targetPlatform = targetPlatform == null ? TargetPlatform.JVM_BYTECODE : targetPlatform;
        mode = mode == null ? BenchmarkMode.COMPILE_BENCHMARK : mode;
        warmUpIterations = Math.max(0, Math.min(20, warmUpIterations));
        measuredIterations = Math.max(1, Math.min(MAX_ITERATIONS, measuredIterations));
        configuration = configuration == null ? CompilerConfiguration.defaults() : configuration;
        accelerationConfig = accelerationConfig == null
            ? configuration.acceleration() : accelerationConfig;
        optimizationConfig = optimizationConfig == null
            ? configuration.optimization() : optimizationConfig;
        programArgs = programArgs == null ? List.of() : List.copyOf(programArgs);
    }
}
