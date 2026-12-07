package rkcc.studio.compiler.capabilities;

import java.util.List;

/**
 * Verified acceleration capabilities advertised by a compiler provider. Unsupported controls stay
 * disabled cleanly in UI without simulating cache or speedup results.
 */
public record AccelerationCapabilities(
    boolean supported,
    boolean caching,
    boolean incrementalCompilation,
    boolean parallelCompilation,
    boolean stageProfiling,
    String cacheFlag,
    String cacheDirFlag,
    String incrementalFlag,
    String parallelFlag,
    String workersFlag,
    String profileFlag,
    List<String> extraFlags,
    String unavailableReason
) {

    public AccelerationCapabilities {
        cacheFlag = emptyIfNull(cacheFlag);
        cacheDirFlag = emptyIfNull(cacheDirFlag);
        incrementalFlag = emptyIfNull(incrementalFlag);
        parallelFlag = emptyIfNull(parallelFlag);
        workersFlag = emptyIfNull(workersFlag);
        profileFlag = emptyIfNull(profileFlag);
        extraFlags = extraFlags == null ? List.of() : List.copyOf(extraFlags);
        unavailableReason = emptyIfNull(unavailableReason);
    }

    public static AccelerationCapabilities unsupported(String reason) {
        return new AccelerationCapabilities(
            false, false, false, false, false,
            "", "", "", "", "", "", List.of(),
            reason == null || reason.isBlank()
                ? "Selected compiler backend does not expose acceleration capabilities yet."
                : reason
        );
    }

    private static String emptyIfNull(String value) {
        return value == null ? "" : value.trim();
    }
}
