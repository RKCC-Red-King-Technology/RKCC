package rkcc.studio.compiler.capabilities;

import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Immutable capability advertisement for a compiler provider, strictly distinguishing verified
 * active features from pending or unavailable backend stages.
 */
public record CompilerCapabilities(
    int schemaVersion,
    String compilerId,
    String compilerName,
    String compilerVersion,
    boolean available,
    String unavailableReason,
    boolean sourceCompilation,
    boolean tokenExport,
    boolean astExport,
    boolean semanticExport,
    boolean irExport,
    boolean assemblyGeneration,
    boolean objectGeneration,
    boolean nativeExecutableGeneration,
    boolean programExecution,
    boolean structuredDiagnostics,
    boolean stageProfiling,
    Set<TargetPlatform> supportedTargets,
    List<String> supportedLanguageFeatures,
    AccelerationCapabilities acceleration,
    OptimizationCapabilities optimization,
    List<String> warnings
) {

    public static final int CURRENT_SCHEMA_VERSION = 1;

    public CompilerCapabilities {
        if (schemaVersion <= 0) {
            schemaVersion = CURRENT_SCHEMA_VERSION;
        }
        compilerId = Objects.requireNonNull(compilerId, "compilerId must not be null").trim();
        compilerName = (compilerName == null || compilerName.isBlank()) ? compilerId : compilerName.trim();
        compilerVersion = compilerVersion == null ? "" : compilerVersion.trim();
        unavailableReason = unavailableReason == null ? "" : unavailableReason.trim();
        supportedTargets = supportedTargets == null ? Set.of() : Set.copyOf(supportedTargets);
        supportedLanguageFeatures = supportedLanguageFeatures == null
            ? List.of() : List.copyOf(supportedLanguageFeatures);
        acceleration = acceleration == null
            ? AccelerationCapabilities.unsupported(null) : acceleration;
        optimization = optimization == null
            ? OptimizationCapabilities.unsupported(null) : optimization;
        warnings = warnings == null ? List.of() : List.copyOf(warnings);
    }

    public static CompilerCapabilities unavailable(String compilerId, String compilerName, String reason) {
        return new CompilerCapabilities(
            CURRENT_SCHEMA_VERSION,
            compilerId,
            compilerName,
            "",
            false,
            reason == null || reason.isBlank() ? "Compiler backend is not configured or unavailable." : reason,
            false, false, false, false, false,
            false, false, false, false, false, false,
            Set.of(),
            List.of(),
            AccelerationCapabilities.unsupported(reason),
            OptimizationCapabilities.unsupported(reason),
            List.of()
        );
    }

    public boolean supportsTarget(TargetPlatform target) {
        return target != null && supportedTargets.contains(target);
    }
}
