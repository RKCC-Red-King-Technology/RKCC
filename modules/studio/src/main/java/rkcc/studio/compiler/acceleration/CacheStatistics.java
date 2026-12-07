package rkcc.studio.compiler.acceleration;

import java.util.List;

/**
 * Backend-reported compilation cache statistics. Unreported values stay null rather than guessing
 * 0 or inferring cache hits from repeated runs.
 */
public record CacheStatistics(
    Boolean cacheHit,
    Integer hitCount,
    Integer missCount,
    Double hitRatePercent,
    Integer cachedArtifactCount,
    Long cacheSizeBytes,
    String invalidationReason,
    List<String> reusedArtifacts,
    List<String> recompiledArtifacts,
    Double cachedDurationMs,
    Double uncachedDurationMs
) {

    public CacheStatistics {
        invalidationReason = invalidationReason == null ? "" : invalidationReason.trim();
        reusedArtifacts = reusedArtifacts == null ? List.of() : List.copyOf(reusedArtifacts);
        recompiledArtifacts = recompiledArtifacts == null ? List.of() : List.copyOf(recompiledArtifacts);
    }

    public static CacheStatistics unavailable() {
        return new CacheStatistics(
            null, null, null, null, null, null, "", List.of(), List.of(), null, null
        );
    }
}
