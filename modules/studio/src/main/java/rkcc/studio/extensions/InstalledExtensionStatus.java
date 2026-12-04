package rkcc.studio.extensions;

/**
 * Distinct lifecycle, installation, and contribution activation states for installed RKCC Studio
 * extensions. Keeps installation success cleanly separated from runtime host execution support.
 */
public final class InstalledExtensionStatus {

    private InstalledExtensionStatus() {
    }

    public enum LifecycleState {
        DISCOVERED("Discovered"),
        VALIDATING("Validating"),
        INSTALLING("Installing"),
        INSTALLED("Installed"),
        ENABLED("Enabled"),
        DISABLED("Disabled"),
        PARTIALLY_ACTIVE("Partially Active"),
        REQUIRES_HOST("Requires Host"),
        UNSUPPORTED("Unsupported"),
        FAILED("Failed"),
        UNINSTALLING("Uninstalling");

        private final String displayLabel;

        LifecycleState(String displayLabel) {
            this.displayLabel = displayLabel;
        }

        public String displayLabel() {
            return displayLabel;
        }
    }

    public enum ContributionActivationStatus {
        NONE("No Declarative Contributions"),
        ACTIVE("Active (Declarative)"),
        PARTIALLY_ACTIVE("Partially Active"),
        DISABLED("Disabled"),
        HOST_REQUIRED("Requires Extension Host"),
        UNSUPPORTED("Unsupported"),
        FAILED("Activation Failed");

        private final String displayLabel;

        ContributionActivationStatus(String displayLabel) {
            this.displayLabel = displayLabel;
        }

        public String displayLabel() {
            return displayLabel;
        }

        public static ContributionActivationStatus parseOrDefault(
            String raw, ContributionActivationStatus fallback
        ) {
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
