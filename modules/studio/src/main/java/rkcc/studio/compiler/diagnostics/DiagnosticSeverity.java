package rkcc.studio.compiler.diagnostics;

import java.util.Locale;

/**
 * Diagnostic severity levels normalized across javac, RKCC JavaCompiler, BoolCompiler, and native linkers.
 */
public enum DiagnosticSeverity {
    ERROR("Error"),
    WARNING("Warning"),
    INFO("Info"),
    HINT("Hint");

    private final String label;

    DiagnosticSeverity(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    public static DiagnosticSeverity parseOrDefault(String raw, DiagnosticSeverity fallback) {
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        String norm = raw.trim().toUpperCase(Locale.ROOT);
        if (norm.contains("ERR") || norm.contains("FATAL")) {
            return ERROR;
        }
        if (norm.contains("WARN")) {
            return WARNING;
        }
        if (norm.contains("HINT") || norm.contains("NOTE")) {
            return HINT;
        }
        if (norm.contains("INFO")) {
            return INFO;
        }
        return fallback;
    }
}
