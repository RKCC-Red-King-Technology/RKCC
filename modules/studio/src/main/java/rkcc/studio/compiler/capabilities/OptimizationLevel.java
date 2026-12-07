package rkcc.studio.compiler.capabilities;

import java.util.Locale;

/**
 * Capability-gated optimization levels. Actual CLI flags are only supplied when declared by the
 * active compiler provider (never hardcoded to -O0/-O3 blindly).
 */
public enum OptimizationLevel {
    NONE("None"),
    BASIC("Basic"),
    STANDARD("Standard"),
    AGGRESSIVE("Aggressive");

    private final String displayLabel;

    OptimizationLevel(String displayLabel) {
        this.displayLabel = displayLabel;
    }

    public String displayLabel() {
        return displayLabel;
    }

    public static OptimizationLevel parseOrDefault(String raw, OptimizationLevel fallback) {
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        String norm = raw.trim().toUpperCase(Locale.ROOT);
        for (OptimizationLevel value : values()) {
            if (value.name().equals(norm) || value.displayLabel.toUpperCase(Locale.ROOT).equals(norm)) {
                return value;
            }
        }
        return fallback;
    }

    @Override
    public String toString() {
        return displayLabel;
    }
}
