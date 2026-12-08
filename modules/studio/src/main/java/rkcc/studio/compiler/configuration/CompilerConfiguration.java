package rkcc.studio.compiler.configuration;

import rkcc.studio.compiler.acceleration.AccelerationConfiguration;
import rkcc.studio.compiler.capabilities.TargetPlatform;
import rkcc.studio.compiler.optimization.OptimizationConfiguration;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Compiler workbench configuration separating portable project build settings from local developer
 * toolchain overrides (so machine-specific executable paths stay outside shared project config).
 */
public record CompilerConfiguration(
    String activeProviderId,
    TargetPlatform targetPlatform,
    String relativeBuildDir,
    List<String> extraCompilerArgs,
    List<String> programArgs,
    String rkccCompilerLocation,
    String rkccMainClass,
    String rkccExecutablePath,
    String rkccCapabilitiesFlag,
    String javaExecutablePath,
    String javacExecutablePath,
    String nasmExecutablePath,
    String gccExecutablePath,
    String linkerExecutablePath,
    AccelerationConfiguration acceleration,
    OptimizationConfiguration optimization
) {

    public static final String DEFAULT_RELATIVE_BUILD_DIR = ".rkcc-build";
    public static final String DEFAULT_RKCC_MAIN_CLASS = "rkcc.compiler.integration.CompilerCli";

    public CompilerConfiguration {
        activeProviderId = (activeProviderId == null || activeProviderId.isBlank())
            ? "rkcc-java" : activeProviderId.trim();
        targetPlatform = targetPlatform == null ? TargetPlatform.LINUX_X86_64 : targetPlatform;
        relativeBuildDir = sanitizeRelativeBuildDir(relativeBuildDir);
        extraCompilerArgs = sanitizeArgs(extraCompilerArgs);
        programArgs = sanitizeArgs(programArgs);
        rkccCompilerLocation = trimOrEmpty(rkccCompilerLocation);
        rkccMainClass = (rkccMainClass == null || rkccMainClass.isBlank())
            ? DEFAULT_RKCC_MAIN_CLASS : rkccMainClass.trim();
        rkccExecutablePath = trimOrEmpty(rkccExecutablePath);
        rkccCapabilitiesFlag = trimOrEmpty(rkccCapabilitiesFlag);
        javaExecutablePath = trimOrEmpty(javaExecutablePath);
        javacExecutablePath = trimOrEmpty(javacExecutablePath);
        nasmExecutablePath = trimOrEmpty(nasmExecutablePath);
        gccExecutablePath = trimOrEmpty(gccExecutablePath);
        linkerExecutablePath = trimOrEmpty(linkerExecutablePath);
        acceleration = acceleration == null ? AccelerationConfiguration.disabled() : acceleration;
        optimization = optimization == null ? OptimizationConfiguration.disabled() : optimization;
    }

    public static CompilerConfiguration defaults() {
        return new CompilerConfiguration(
            "rkcc-java",
            TargetPlatform.LINUX_X86_64,
            DEFAULT_RELATIVE_BUILD_DIR,
            List.of(),
            List.of(),
            "",
            DEFAULT_RKCC_MAIN_CLASS,
            "",
            "",
            "",
            "",
            "",
            "",
            "",
            AccelerationConfiguration.disabled(),
            OptimizationConfiguration.disabled()
        );
    }

    public CompilerConfiguration withProviderAndTarget(String providerId, TargetPlatform target) {
        return new CompilerConfiguration(
            providerId,
            target,
            relativeBuildDir,
            extraCompilerArgs,
            programArgs,
            rkccCompilerLocation,
            rkccMainClass,
            rkccExecutablePath,
            rkccCapabilitiesFlag,
            javaExecutablePath,
            javacExecutablePath,
            nasmExecutablePath,
            gccExecutablePath,
            linkerExecutablePath,
            acceleration,
            optimization
        );
    }

    public CompilerConfiguration withAcceleration(AccelerationConfiguration nextAccel) {
        return new CompilerConfiguration(
            activeProviderId,
            targetPlatform,
            relativeBuildDir,
            extraCompilerArgs,
            programArgs,
            rkccCompilerLocation,
            rkccMainClass,
            rkccExecutablePath,
            rkccCapabilitiesFlag,
            javaExecutablePath,
            javacExecutablePath,
            nasmExecutablePath,
            gccExecutablePath,
            linkerExecutablePath,
            nextAccel,
            optimization
        );
    }

    public CompilerConfiguration withOptimization(OptimizationConfiguration nextOpt) {
        return new CompilerConfiguration(
            activeProviderId,
            targetPlatform,
            relativeBuildDir,
            extraCompilerArgs,
            programArgs,
            rkccCompilerLocation,
            rkccMainClass,
            rkccExecutablePath,
            rkccCapabilitiesFlag,
            javaExecutablePath,
            javacExecutablePath,
            nasmExecutablePath,
            gccExecutablePath,
            linkerExecutablePath,
            acceleration,
            nextOpt
        );
    }

    /**
     * Resolves a clean, traversal-safe build directory strictly inside the workspace root (or temp/local
     * build sandbox when compiling a standalone unsaved/external file).
     */
    public Path resolveSafeBuildDirectory(Path workspaceRoot, Path sourceFile) {
        Path base = workspaceRoot != null
            ? workspaceRoot.toAbsolutePath().normalize()
            : (sourceFile != null && sourceFile.toAbsolutePath().getParent() != null
                ? sourceFile.toAbsolutePath().getParent().normalize()
                : Path.of(System.getProperty("java.io.tmpdir"), "rkcc-studio-builds").toAbsolutePath().normalize());

        Path resolved = base.resolve(relativeBuildDir).normalize();
        if (!resolved.startsWith(base) || resolved.equals(base)) {
            return base.resolve(DEFAULT_RELATIVE_BUILD_DIR).normalize();
        }
        return resolved;
    }

    public static List<String> parseSafeArgumentTokens(String rawInput) {
        if (rawInput == null || rawInput.isBlank()) {
            return List.of();
        }
        List<String> tokens = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean inQuotes = false;
        char quoteChar = 0;
        for (int i = 0; i < rawInput.length(); i++) {
            char ch = rawInput.charAt(i);
            if (ch == '\0' || ch == '\r' || ch == '\n') {
                continue;
            }
            if (inQuotes) {
                if (ch == quoteChar) {
                    inQuotes = false;
                } else {
                    current.append(ch);
                }
            } else if (ch == '"' || ch == '\'') {
                inQuotes = true;
                quoteChar = ch;
            } else if (Character.isWhitespace(ch)) {
                if (!current.isEmpty()) {
                    tokens.add(current.toString());
                    current.setLength(0);
                }
            } else {
                current.append(ch);
            }
        }
        if (!current.isEmpty()) {
            tokens.add(current.toString());
        }
        return sanitizeArgs(tokens);
    }

    private static String sanitizeRelativeBuildDir(String raw) {
        if (raw == null || raw.isBlank()) {
            return DEFAULT_RELATIVE_BUILD_DIR;
        }
        String norm = raw.trim().replace('\\', '/');
        if (norm.startsWith("/")
            || norm.contains("..")
            || norm.contains(":")
            || norm.contains("\0")
            || ".".equals(norm)) {
            return DEFAULT_RELATIVE_BUILD_DIR;
        }
        while (norm.startsWith("./")) {
            norm = norm.substring(2);
        }
        return norm.isEmpty() ? DEFAULT_RELATIVE_BUILD_DIR : norm;
    }

    private static List<String> sanitizeArgs(List<String> args) {
        if (args == null || args.isEmpty()) {
            return List.of();
        }
        List<String> clean = new ArrayList<>(args.size());
        for (String arg : args) {
            if (arg == null) {
                continue;
            }
            String trimmed = arg.trim();
            if (trimmed.isEmpty() || trimmed.indexOf('\0') >= 0
                || trimmed.contains("\n") || trimmed.contains("\r")) {
                continue;
            }
            // Reject obvious shell-injection meta-sequences if someone pastes untrusted project flags
            if (trimmed.contains("&&") || trimmed.contains("||")
                || trimmed.contains(";") || trimmed.contains("|")
                || trimmed.contains("`") || trimmed.contains("$(")) {
                continue;
            }
            clean.add(trimmed);
        }
        return List.copyOf(clean);
    }

    private static String trimOrEmpty(String s) {
        return s == null ? "" : s.trim();
    }
}
