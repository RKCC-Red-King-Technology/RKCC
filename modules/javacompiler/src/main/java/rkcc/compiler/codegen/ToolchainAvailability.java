package rkcc.compiler.codegen;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Describes detected availability of the Linux x86-64 NASM, GNU {@code ld}, and optional
 * {@code gcc} + {@code libm} toolchain required to assemble, link, and execute ELF64 programs.
 */
public record ToolchainAvailability(
        boolean available,
        String operatingSystem,
        ToolchainMode mode,
        Optional<String> nasmVersion,
        Optional<String> linkerVersion,
        String summary,
        List<String> missingTools,
        List<String> installInstructions,
        Optional<String> gccVersion) {

    public enum ToolchainMode {
        DIRECT_LINUX,
        WSL_LINUX,
        UNAVAILABLE
    }

    public ToolchainAvailability(
            boolean available,
            String operatingSystem,
            ToolchainMode mode,
            Optional<String> nasmVersion,
            Optional<String> linkerVersion,
            String summary,
            List<String> missingTools,
            List<String> installInstructions) {
        this(
                available,
                operatingSystem,
                mode,
                nasmVersion,
                linkerVersion,
                summary,
                missingTools,
                installInstructions,
                Optional.empty());
    }

    public ToolchainAvailability {
        operatingSystem = Objects.requireNonNull(operatingSystem, "operatingSystem");
        mode = Objects.requireNonNull(mode, "mode");
        nasmVersion = nasmVersion == null ? Optional.empty() : nasmVersion;
        linkerVersion = linkerVersion == null ? Optional.empty() : linkerVersion;
        summary = Objects.requireNonNull(summary, "summary");
        missingTools = List.copyOf(Objects.requireNonNull(missingTools, "missingTools"));
        installInstructions = List.copyOf(Objects.requireNonNull(installInstructions, "installInstructions"));
        gccVersion = gccVersion == null ? Optional.empty() : gccVersion;
    }

    /** Returns {@code true} when {@code gcc} is available to link libc/libm programs. */
    public boolean supportsLibcMath() {
        return available && gccVersion.isPresent();
    }
}
