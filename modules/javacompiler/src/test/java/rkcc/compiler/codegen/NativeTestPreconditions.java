package rkcc.compiler.codegen;

import static org.junit.jupiter.api.Assertions.fail;

import java.util.Objects;
import org.junit.jupiter.api.Assumptions;

/**
 * Shared test precondition gate for Linux x86-64 native execution tests.
 *
 * <p>On developer workstations (such as Windows without WSL/NASM), missing tools
 * trigger an honest JUnit assumption skip. When strict mode is enabled via
 * {@code -Drkcc.native.required=true} or {@code RKCC_NATIVE_REQUIRED=true}
 * (used by Linux CI), missing toolchain dependencies fail loudly instead of
 * silently skipping.</p>
 */
public final class NativeTestPreconditions {

    public static final String SYS_PROP_REQUIRED = "rkcc.native.required";
    public static final String ENV_REQUIRED = "RKCC_NATIVE_REQUIRED";

    private NativeTestPreconditions() {}

    /**
     * Returns {@code true} when strict native verification mode is active via
     * system property or environment variable.
     */
    public static boolean isStrictMode() {
        return isStrictMode(
                System.getProperty(SYS_PROP_REQUIRED),
                System.getenv(ENV_REQUIRED));
    }

    static boolean isStrictMode(String sysProp, String envVar) {
        return "true".equalsIgnoreCase(sysProp) || "true".equalsIgnoreCase(envVar);
    }

    /**
     * Requires {@code availability.available()} in strict mode (failing the test
     * if missing) or assumes it in standard mode (skipping cleanly on Windows).
     */
    public static void requireOrAssume(ToolchainAvailability availability) {
        requireOrAssume(availability, isStrictMode());
    }

    /**
     * Requires both native execution tools and {@code gcc} + {@code libm} support
     * for floating-point native verification.
     */
    public static void requireLibcMathOrAssume(ToolchainAvailability availability) {
        Objects.requireNonNull(availability, "availability must not be null");
        if (availability.supportsLibcMath()) {
            return;
        }
        String message = "Linux x86-64 NASM + gcc/libm toolchain unavailable: " + availability.summary();
        if (isStrictMode()) {
            fail(message + " (strict native verification enabled; install: sudo apt install -y nasm binutils gcc)");
        }
        Assumptions.assumeTrue(false, message);
    }

    static void requireOrAssume(ToolchainAvailability availability, boolean strict) {
        Objects.requireNonNull(availability, "availability must not be null");
        if (availability.available()) {
            return;
        }
        String message = "Linux x86-64 NASM/ld toolchain unavailable: " + availability.summary();
        if (strict) {
            fail(message + " (strict native verification enabled; install: "
                    + String.join(" ; ", availability.installInstructions()) + ")");
        }
        Assumptions.assumeTrue(false, message);
    }
}
