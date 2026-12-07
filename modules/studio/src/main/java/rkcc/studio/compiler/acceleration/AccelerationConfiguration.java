package rkcc.studio.compiler.acceleration;

import java.nio.file.Path;

/**
 * Capability-gated compiler acceleration configuration passed through to compiler providers that
 * explicitly advertise acceleration flags.
 */
public record AccelerationConfiguration(
    boolean enabled,
    boolean cachingEnabled,
    boolean incrementalEnabled,
    boolean parallelEnabled,
    int workerCount,
    Path cacheDirectory,
    boolean stageProfilingEnabled
) {

    public AccelerationConfiguration {
        if (workerCount < 0) {
            workerCount = 0;
        }
        cacheDirectory = cacheDirectory != null ? cacheDirectory.toAbsolutePath().normalize() : null;
    }

    public static AccelerationConfiguration disabled() {
        return new AccelerationConfiguration(false, false, false, false, 0, null, false);
    }
}
