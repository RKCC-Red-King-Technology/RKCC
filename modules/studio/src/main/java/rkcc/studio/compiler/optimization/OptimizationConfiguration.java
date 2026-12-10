package rkcc.studio.compiler.optimization;

import rkcc.studio.compiler.capabilities.OptimizationLevel;

import java.util.List;

/**
 * Capability-gated compiler optimization settings applied only when declared by the active
 * compiler provider.
 */
public record OptimizationConfiguration(
    boolean enabled,
    OptimizationLevel level,
    List<String> selectedPassIds,
    boolean requestReport
) {

    public OptimizationConfiguration {
        level = level == null ? OptimizationLevel.NONE : level;
        selectedPassIds = selectedPassIds == null ? List.of() : List.copyOf(selectedPassIds);
    }

    public static OptimizationConfiguration disabled() {
        return new OptimizationConfiguration(false, OptimizationLevel.NONE, List.of(), false);
    }
}
