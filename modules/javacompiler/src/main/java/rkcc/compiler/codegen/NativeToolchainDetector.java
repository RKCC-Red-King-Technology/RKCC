package rkcc.compiler.codegen;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

/**
 * Detects whether a Linux x86-64 NASM + GNU {@code ld} execution environment is
 * available directly on Linux or via Windows Subsystem for Linux (WSL).
 */
public final class NativeToolchainDetector {

    private static final Duration PROBE_TIMEOUT = Duration.ofSeconds(5);

    /**
     * Inspects the current host environment for Linux x86-64 assembly and execution tools.
     *
     * @return structured availability summary with missing prerequisites and exact setup commands
     */
    public ToolchainAvailability detect() {
        String osName = System.getProperty("os.name", "unknown");
        boolean windows = osName.toLowerCase(Locale.ROOT).contains("win");
        if (windows) {
            return detectViaWsl(osName);
        }
        return detectDirectLinux(osName);
    }

    private ToolchainAvailability detectDirectLinux(String osName) {
        String arch = System.getProperty("os.arch", "").toLowerCase(Locale.ROOT);
        boolean isLinux = osName.toLowerCase(Locale.ROOT).contains("linux");
        boolean isX64 = arch.contains("amd64") || arch.contains("x86_64");
        if (!isLinux || !isX64) {
            return new ToolchainAvailability(
                    false,
                    osName,
                    ToolchainAvailability.ToolchainMode.UNAVAILABLE,
                    Optional.empty(),
                    Optional.empty(),
                    "Linux x86-64 ELF64 execution is unavailable on " + osName + " (" + arch + ").",
                    List.of("linux-x86_64 host/kernel"),
                    List.of("Run in a Linux x86-64 environment with nasm and binutils (ld) installed."));
        }

        Optional<String> nasmVer = probeVersion(List.of("nasm", "-v"));
        Optional<String> ldVer = probeVersion(List.of("ld", "--version"));
        Optional<String> gccVer = probeVersion(List.of("gcc", "--version"));
        List<String> missing = new ArrayList<>();
        if (nasmVer.isEmpty()) {
            missing.add("nasm");
        }
        if (ldVer.isEmpty()) {
            missing.add("binutils (ld)");
        }
        if (!missing.isEmpty()) {
            return new ToolchainAvailability(
                    false,
                    osName,
                    ToolchainAvailability.ToolchainMode.UNAVAILABLE,
                    nasmVer,
                    ldVer,
                    "Missing native Linux tools: " + String.join(", ", missing),
                    missing,
                    List.of("sudo apt update", "sudo apt install -y nasm binutils gcc gdb"),
                    gccVer);
        }

        String summary = "Direct Linux x86-64 toolchain available ("
                + nasmVer.get() + ", " + ldVer.get()
                + gccVer.map(v -> ", " + v).orElse(", gcc unavailable") + ").";
        return new ToolchainAvailability(
                true,
                osName,
                ToolchainAvailability.ToolchainMode.DIRECT_LINUX,
                nasmVer,
                ldVer,
                summary,
                List.of(),
                List.of(),
                gccVer);
    }

    private ToolchainAvailability detectViaWsl(String osName) {
        Optional<String> wslStatus = probeVersion(List.of("wsl", "--status"));
        if (wslStatus.isEmpty()) {
            return new ToolchainAvailability(
                    false,
                    osName,
                    ToolchainAvailability.ToolchainMode.UNAVAILABLE,
                    Optional.empty(),
                    Optional.empty(),
                    "WSL is not installed on " + osName + "; Linux x86-64 NASM ELF64 execution is blocked.",
                    List.of("WSL (Ubuntu)", "nasm", "binutils (ld)", "gcc"),
                    List.of(
                            "wsl --install -d Ubuntu",
                            "sudo apt update",
                            "sudo apt install -y nasm binutils gcc gdb"));
        }

        Optional<String> nasmVer = probeVersion(List.of("wsl", "-e", "nasm", "-v"));
        Optional<String> ldVer = probeVersion(List.of("wsl", "-e", "ld", "--version"));
        Optional<String> gccVer = probeVersion(List.of("wsl", "-e", "gcc", "--version"));
        List<String> missing = new ArrayList<>();
        if (nasmVer.isEmpty()) {
            missing.add("nasm (inside WSL)");
        }
        if (ldVer.isEmpty()) {
            missing.add("binutils/ld (inside WSL)");
        }
        if (!missing.isEmpty()) {
            return new ToolchainAvailability(
                    false,
                    osName,
                    ToolchainAvailability.ToolchainMode.UNAVAILABLE,
                    nasmVer,
                    ldVer,
                    "WSL detected, but missing Linux tools: " + String.join(", ", missing),
                    missing,
                    List.of("sudo apt update", "sudo apt install -y nasm binutils gcc gdb"),
                    gccVer);
        }

        String summary = "WSL Linux x86-64 toolchain available ("
                + nasmVer.get() + ", " + ldVer.get()
                + gccVer.map(v -> ", " + v).orElse(", gcc unavailable") + ").";
        return new ToolchainAvailability(
                true,
                osName,
                ToolchainAvailability.ToolchainMode.WSL_LINUX,
                nasmVer,
                ldVer,
                summary,
                List.of(),
                List.of(),
                gccVer);
    }

    /**
     * Converts a filesystem {@link Path} into an execution path suitable for the target
     * {@link ToolchainAvailability.ToolchainMode}.
     *
     * <p>Foreign Windows drive, UNC, and drive-relative paths are inspected lexically
     * before calling {@link Path#toAbsolutePath()}, preventing non-Windows hosts (such
     * as Linux CI runners) from prepending the local Linux working directory to a
     * Windows-style path. Host-relative {@link Path} instances are resolved against
     * the local working directory first before translation.</p>
     */
    public static String toExecutionPath(Path path, ToolchainAvailability.ToolchainMode mode) {
        if (path == null) {
            throw new IllegalArgumentException("path must not be null");
        }
        if (mode == null) {
            throw new IllegalArgumentException("mode must not be null");
        }
        String raw = path.toString();
        boolean rootedPosixOnWindows = raw.startsWith("\\") && !raw.startsWith("\\\\");
        if (isUncPath(raw) || isDriveQualifiedPath(raw) || raw.startsWith("/") || rootedPosixOnWindows) {
            return toExecutionPath(raw, mode);
        }
        return toExecutionPath(path.toAbsolutePath().normalize().toString(), mode);
    }

    /**
     * Lexically translates {@code rawPath} for the specified {@link ToolchainAvailability.ToolchainMode}
     * without consulting the host OS filesystem provider.
     *
     * <p>Documented contract:</p>
     * <ul>
     *   <li>Blank/null strings or embedded NUL characters throw {@link IllegalArgumentException}.</li>
     *   <li>UNC paths ({@code \\server\share} or {@code //server/share}) throw {@link IllegalArgumentException}.</li>
     *   <li>Drive-relative paths ({@code C:foo} or bare {@code C:}) throw {@link IllegalArgumentException}.</li>
     *   <li>In {@link ToolchainAvailability.ToolchainMode#WSL_LINUX}, Windows absolute paths
     *       ({@code C:\...} or {@code C:/...}) map to normalized {@code /mnt/<lower-drive>/...};
     *       existing {@code /mnt/...} and Linux absolute paths stay POSIX-normalized;
     *       relative paths normalize separators ({@code \} to {@code /}) and dot segments
     *       lexically without prepending the host working directory.</li>
     *   <li>In non-WSL modes ({@code DIRECT_LINUX}, {@code UNAVAILABLE}), Linux/POSIX paths are
     *       normalized with forward slashes and Windows absolute paths are preserved untouched.</li>
     * </ul>
     */
    public static String toExecutionPath(String rawPath, ToolchainAvailability.ToolchainMode mode) {
        if (mode == null) {
            throw new IllegalArgumentException("mode must not be null");
        }
        validateRawPath(rawPath);
        if (mode == ToolchainAvailability.ToolchainMode.WSL_LINUX) {
            return toWslPath(rawPath);
        }
        if (isUncPath(rawPath) || isDriveRelativePath(rawPath)) {
            throw new IllegalArgumentException("Unsupported path form: " + rawPath);
        }
        if (isWindowsAbsolutePath(rawPath)) {
            return rawPath;
        }
        return normalizePosixSegments(rawPath.replace('\\', '/'), rawPath.startsWith("/"));
    }

    /**
     * Lexically converts a Windows or POSIX path string to a normalized WSL path.
     *
     * @throws IllegalArgumentException for null/blank/NUL inputs, UNC paths, or drive-relative paths
     */
    public static String toWslPath(String rawPath) {
        validateRawPath(rawPath);
        if (isUncPath(rawPath)) {
            throw new IllegalArgumentException("Unsupported UNC path for WSL conversion: " + rawPath);
        }
        if (isDriveRelativePath(rawPath)) {
            throw new IllegalArgumentException(
                    "Unsupported drive-relative Windows path (expected e.g. C:/...): " + rawPath);
        }
        if (isWindowsAbsolutePath(rawPath)) {
            char drive = Character.toLowerCase(rawPath.charAt(0));
            String rest = rawPath.substring(2).replace('\\', '/');
            String normalizedRest = normalizePosixSegments(rest, true);
            if ("/".equals(normalizedRest)) {
                return "/mnt/" + drive + "/";
            }
            return "/mnt/" + drive + normalizedRest;
        }
        String forward = rawPath.replace('\\', '/');
        return normalizePosixSegments(forward, forward.startsWith("/"));
    }

    private static void validateRawPath(String rawPath) {
        if (rawPath == null || rawPath.isBlank()) {
            throw new IllegalArgumentException("Path must not be null or blank");
        }
        if (rawPath.indexOf('\0') >= 0) {
            throw new IllegalArgumentException("Path contains illegal NUL character");
        }
    }

    private static boolean isDriveQualifiedPath(String rawPath) {
        return rawPath.length() >= 2
                && isAsciiLetter(rawPath.charAt(0))
                && rawPath.charAt(1) == ':';
    }

    private static boolean isWindowsAbsolutePath(String rawPath) {
        return isDriveQualifiedPath(rawPath)
                && rawPath.length() >= 3
                && (rawPath.charAt(2) == '\\' || rawPath.charAt(2) == '/');
    }

    private static boolean isDriveRelativePath(String rawPath) {
        return isDriveQualifiedPath(rawPath) && !isWindowsAbsolutePath(rawPath);
    }

    private static boolean isUncPath(String rawPath) {
        return rawPath.startsWith("\\\\") || rawPath.startsWith("//");
    }

    private static boolean isAsciiLetter(char ch) {
        return (ch >= 'a' && ch <= 'z') || (ch >= 'A' && ch <= 'Z');
    }

    private static String normalizePosixSegments(String path, boolean absolute) {
        List<String> stack = new ArrayList<>();
        String[] parts = path.split("/");
        for (String part : parts) {
            if (part.isEmpty() || ".".equals(part)) {
                continue;
            }
            if ("..".equals(part)) {
                if (!stack.isEmpty() && !"..".equals(stack.get(stack.size() - 1))) {
                    stack.remove(stack.size() - 1);
                } else if (!absolute) {
                    stack.add("..");
                }
            } else {
                stack.add(part);
            }
        }
        if (absolute) {
            return stack.isEmpty() ? "/" : "/" + String.join("/", stack);
        }
        return stack.isEmpty() ? "." : String.join("/", stack);
    }

    private Optional<String> probeVersion(List<String> command) {
        try {
            Process proc = new ProcessBuilder(command).redirectErrorStream(true).start();
            boolean finished = proc.waitFor(PROBE_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS);
            if (!finished) {
                proc.destroyForcibly();
                return Optional.empty();
            }
            if (proc.exitValue() != 0) {
                return Optional.empty();
            }
            String raw = new String(proc.getInputStream().readAllBytes(), StandardCharsets.UTF_8)
                    .replace("\u0000", "")
                    .trim();
            if (raw.isEmpty()) {
                return Optional.of("installed");
            }
            int nl = raw.indexOf('\n');
            return Optional.of((nl >= 0 ? raw.substring(0, nl) : raw).trim());
        } catch (IOException | InterruptedException ex) {
            if (ex instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            return Optional.empty();
        }
    }
}
