package rkcc.studio.extensions;

/**
 * Separated lifecycle state and compatibility category classifications for discovered extensions.
 */
public final class ExtensionStatus {

    private ExtensionStatus() {
    }

    /**
     * Explicit discovery and compatibility readiness state. A detected contribution never implies
     * active runtime support inside RKCC Studio.
     */
    public enum CompatibilityState {
        DISCOVERED("Discovered"),
        MANIFEST_VALID("Manifest Valid"),
        IMPORT_CANDIDATE("Import Candidate"),
        REQUIRES_HOST("Requires Host"),
        UNSUPPORTED("Unsupported"),
        UNKNOWN("Unknown"),
        INVALID("Invalid");

        private final String displayLabel;

        CompatibilityState(String displayLabel) {
            this.displayLabel = displayLabel;
        }

        public String displayLabel() {
            return displayLabel;
        }

        public static CompatibilityState parseOrDefault(String raw, CompatibilityState fallback) {
            if (raw == null || raw.isBlank()) {
                return fallback;
            }
            try {
                return valueOf(raw.trim().toUpperCase(java.util.Locale.ROOT));
            } catch (IllegalArgumentException ignored) {
                return fallback;
            }
        }
    }

    /**
     * Preliminary compatibility classification category.
     */
    public enum CompatibilityCategory {
        THEME_CANDIDATE("Theme Candidate"),
        ICON_THEME_CANDIDATE("Icon Theme Candidate"),
        SNIPPET_CANDIDATE("Snippet Candidate"),
        LANGUAGE_CONFIG_CANDIDATE("Language Config Candidate"),
        SYNTAX_GRAMMAR_CANDIDATE("Syntax Grammar Candidate"),
        REQUIRES_JS_EXTENSION_HOST("Requires JS Host"),
        REQUIRES_LANGUAGE_SERVER("Requires Language Server"),
        REQUIRES_DEBUG_ADAPTER("Requires Debug Adapter"),
        REQUIRES_NATIVE_DEPENDENCY("Requires Native Dependency"),
        MIXED_CONTRIBUTIONS("Mixed Contributions"),
        UNSUPPORTED("Unsupported"),
        UNKNOWN("Unknown"),
        INVALID("Invalid");

        private final String displayLabel;

        CompatibilityCategory(String displayLabel) {
            this.displayLabel = displayLabel;
        }

        public String displayLabel() {
            return displayLabel;
        }

        public static CompatibilityCategory parseOrDefault(String raw, CompatibilityCategory fallback) {
            if (raw == null || raw.isBlank()) {
                return fallback;
            }
            try {
                return valueOf(raw.trim().toUpperCase(java.util.Locale.ROOT));
            } catch (IllegalArgumentException ignored) {
                return fallback;
            }
        }
    }
}
