package rkcc.studio.compiler.acceleration;

import java.util.List;

/**
 * Backend-reported compilation acceleration summary (caching, incremental units, parallel workers).
 */
public record AccelerationReport(
    boolean supported,
    boolean enabled,
    CacheStatistics cacheStatistics,
    List<String> changedUnits,
    List<String> unchangedUnits,
    Integer completedTasks,
    Integer totalTasks,
    Integer activeWorkers,
    Double incrementalDurationMs,
    Double parallelDurationMs,
    String summary
) {

    public AccelerationReport {
        cacheStatistics = cacheStatistics == null ? CacheStatistics.unavailable() : cacheStatistics;
        changedUnits = changedUnits == null ? List.of() : List.copyOf(changedUnits);
        unchangedUnits = unchangedUnits == null ? List.of() : List.copyOf(unchangedUnits);
        summary = summary == null ? "" : summary.trim();
    }

    public static AccelerationReport unavailable(String reason) {
        return new AccelerationReport(
            false,
            false,
            CacheStatistics.unavailable(),
            List.of(),
            List.of(),
            null,
            null,
            null,
            null,
            null,
            reason == null ? "Backend acceleration not reported." : reason
        );
    }
}
