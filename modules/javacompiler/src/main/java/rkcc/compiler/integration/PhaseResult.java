package rkcc.compiler.integration;

import java.util.Objects;
import java.util.Optional;

/**
 * Result returned by an individual compilation phase.
 */
public final class PhaseResult<T> {
    private final Optional<T> output;
    private final boolean success;

    private PhaseResult(boolean success, T output) {
        this.success = success;
        this.output = Optional.ofNullable(output);
    }

    public static <T> PhaseResult<T> success(T output) {
        return new PhaseResult<>(true, Objects.requireNonNull(output, "output must not be null"));
    }

    public static <T> PhaseResult<T> failure() {
        return new PhaseResult<>(false, null);
    }

    public static <T> PhaseResult<T> failure(T output) {
        if (output == null) {
            return failure();
        }
        return new PhaseResult<>(false, output);
    }

    public boolean success() {
        return success;
    }

    public Optional<T> output() {
        return output;
    }
}
