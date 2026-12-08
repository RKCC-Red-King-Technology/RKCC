package rkcc.studio.compiler.toolchain;

import rkcc.studio.compiler.configuration.CompilerConfiguration;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

/**
 * Safely probes local Java, RKCC compiler modules/builds, NASM, GCC, ld, and WSL Linux availability
 * using bounded parameterized ProcessBuilder invocations without modifying system PATH or installing
 * packages automatically.
 */
public final class ToolchainDetector {

    private static final long PROBE_TIMEOUT_SECONDS = 4;

    public ToolchainReport detectAll(Path workspaceRoot, CompilerConfiguration config) {
        CompilerConfiguration cfg = config != null ? config : CompilerConfiguration.defaults();
        List<ToolStatus> statuses = new ArrayList<>();

        statuses.add(detectCommandTool(
            "java",
            "Java Runtime (java)",
            cfg.javaExecutablePath(),
            "java",
            List.of("-version"),
            "JVM Bytecode Execution"
        ));
        statuses.add(detectCommandTool(
            "javac",
            "Standard JDK Compiler (javac)",
            cfg.javacExecutablePath(),
            "javac",
            List.of("-version"),
            "JVM Bytecode (.class)"
        ));
        statuses.add(detectRkccJavaCompiler(workspaceRoot, cfg));
        statuses.add(detectRkccBooleanModule(workspaceRoot));
        statuses.add(detectCommandTool(
            "nasm",
            "NASM Assembler",
            cfg.nasmExecutablePath(),
            "nasm",
            List.of("-v"),
            "x86-64 ELF64 / Win64 Object Generation"
        ));
        statuses.add(detectCommandTool(
            "gcc",
            "GCC Compiler / Driver",
            cfg.gccExecutablePath(),
            "gcc",
            List.of("--version"),
            "C Runtime Linking (libm/libc)"
        ));
        statuses.add(detectCommandTool(
            "ld",
            "GNU Linker (ld)",
            cfg.linkerExecutablePath(),
            "ld",
            List.of("--version"),
            "ELF64 / Object Linking"
        ));
        statuses.add(detectWsl());

        return new ToolchainReport(
            Instant.now(),
            System.getProperty("os.name", "Unknown OS"),
            System.getProperty("os.arch", "Unknown Arch"),
            statuses
        );
    }

    private ToolStatus detectRkccJavaCompiler(Path workspaceRoot, CompilerConfiguration cfg) {
        if (!cfg.rkccExecutablePath().isEmpty()) {
            Path exe = Path.of(cfg.rkccExecutablePath()).toAbsolutePath().normalize();
            if (Files.isRegularFile(exe)) {
                return new ToolStatus(
                    "rkcc-java",
                    "RKCC Java Compiler",
                    exe,
                    "Configured Executable",
                    true,
                    "Linux x86-64 (ELF64 / NASM)",
                    "Configured local compiler binary/script found.",
                    ""
                );
            }
            return new ToolStatus(
                "rkcc-java",
                "RKCC Java Compiler",
                exe,
                "",
                false,
                "Linux x86-64",
                "Configured RKCC compiler executable does not exist: " + exe,
                "Verify or update the RKCC executable path in Compiler Developer Tools."
            );
        }

        List<Path> candidates = new ArrayList<>();
        if (!cfg.rkccCompilerLocation().isEmpty()) {
            candidates.add(Path.of(cfg.rkccCompilerLocation()));
        }
        if (workspaceRoot != null) {
            candidates.add(workspaceRoot.resolve("modules/javacompiler"));
            candidates.add(workspaceRoot.resolve("JavaCompiler"));
        }
        Path cwd = Path.of("").toAbsolutePath().normalize();
        candidates.add(cwd.resolve("modules/javacompiler"));
        if (cwd.getParent() != null) {
            candidates.add(cwd.getParent().resolve("modules/javacompiler"));
            if (cwd.getParent().getParent() != null) {
                candidates.add(cwd.getParent().getParent().resolve("modules/javacompiler"));
            }
        }

        for (Path root : candidates) {
            Path resolvedClasspath = resolveJavaClassesOrJar(root);
            if (resolvedClasspath != null) {
                return new ToolStatus(
                    "rkcc-java",
                    "RKCC Java Compiler",
                    resolvedClasspath,
                    "Local Build Detected",
                    true,
                    "Linux x86-64 (ELF64 / NASM)",
                    "Detected RKCC Java Compiler at " + resolvedClasspath + " (" + cfg.rkccMainClass() + ")",
                    ""
                );
            }
        }

        return new ToolStatus(
            "rkcc-java",
            "RKCC Java Compiler",
            null,
            "",
            false,
            "Linux x86-64 (ELF64 / NASM)",
            "modules/javacompiler is not present in the active workspace and no local RKCC compiler path is configured.",
            "Set a local modules/javacompiler directory, target/classes, JAR, or executable in Compiler Developer Tools."
        );
    }

    private ToolStatus detectRkccBooleanModule(Path workspaceRoot) {
        List<Path> candidates = new ArrayList<>();
        if (workspaceRoot != null) {
            candidates.add(workspaceRoot.resolve("modules/boolean"));
        }
        Path cwd = Path.of("").toAbsolutePath().normalize();
        candidates.add(cwd.resolve("modules/boolean"));
        if (cwd.getParent() != null) {
            candidates.add(cwd.getParent().resolve("modules/boolean"));
            if (cwd.getParent().getParent() != null) {
                candidates.add(cwd.getParent().getParent().resolve("modules/boolean"));
            }
        }
        for (Path dir : candidates) {
            Path boolSrc = dir.resolve("src/java/compiler/bool/BoolCompiler.java");
            if (Files.isRegularFile(boolSrc)) {
                Path outClasses = dir.resolve("out");
                String msg = Files.isDirectory(outClasses)
                    ? "Detected compiled RKCC Boolean compiler module (" + outClasses + ")."
                    : "Detected RKCC Boolean module source (modules/boolean); Studio compiles classes into build dir on demand.";
                return new ToolStatus(
                    "rkcc-boolean",
                    "RKCC Boolean Compiler (modules/boolean)",
                    dir.toAbsolutePath().normalize(),
                    "Prototype v1",
                    true,
                    "Linux x86-64 (ELF64 NASM Boolean subset)",
                    msg,
                    ""
                );
            }
        }
        return new ToolStatus(
            "rkcc-boolean",
            "RKCC Boolean Compiler (modules/boolean)",
            null,
            "",
            false,
            "Linux x86-64",
            "modules/boolean not found relative to workspace.",
            "Open the RKCC repository root to enable the built-in Boolean prototype module."
        );
    }

    public static Path resolveJavaClassesOrJar(Path candidate) {
        if (candidate == null) {
            return null;
        }
        Path norm = candidate.toAbsolutePath().normalize();
        if (Files.isRegularFile(norm) && norm.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".jar")) {
            return norm;
        }
        if (!Files.isDirectory(norm)) {
            return null;
        }
        if (Files.isRegularFile(norm.resolve("rkcc/compiler/integration/CompilerCli.class"))) {
            return norm;
        }
        Path targetClasses = norm.resolve("target/classes");
        if (Files.isRegularFile(targetClasses.resolve("rkcc/compiler/integration/CompilerCli.class"))) {
            return targetClasses;
        }
        if (Files.isRegularFile(norm.resolve("src/main/java/rkcc/compiler/integration/CompilerCli.java"))) {
            return Files.isDirectory(targetClasses) ? targetClasses : norm;
        }
        return null;
    }

    private ToolStatus detectCommandTool(
        String id,
        String displayName,
        String configuredPath,
        String defaultCommand,
        List<String> versionArgs,
        String targetSupport
    ) {
        String command = (configuredPath != null && !configuredPath.isBlank()) ? configuredPath.trim() : defaultCommand;
        if (configuredPath != null && !configuredPath.isBlank()) {
            Path p = Path.of(command).toAbsolutePath().normalize();
            if (!Files.isRegularFile(p)) {
                return new ToolStatus(
                    id,
                    displayName,
                    p,
                    "",
                    false,
                    targetSupport,
                    "Configured executable not found: " + p,
                    "Verify the configured path or leave blank to auto-detect from PATH."
                );
            }
        }

        Path resolvedExe = resolveOnPathOrFile(command);
        if (resolvedExe == null) {
            return new ToolStatus(
                id,
                displayName,
                null,
                "",
                false,
                targetSupport,
                "Executable '" + command + "' not found on PATH.",
                setupHintFor(id)
            );
        }

        List<String> cmd = new ArrayList<>();
        cmd.add(resolvedExe.toString());
        cmd.addAll(versionArgs);
        ProbeOutput output = runProbe(cmd);
        if (output.exitCode != 0 && output.firstLine.isEmpty()) {
            return new ToolStatus(
                id,
                displayName,
                resolvedExe,
                "",
                false,
                targetSupport,
                "Tool failed version probe (exit " + output.exitCode + ").",
                setupHintFor(id)
            );
        }
        return new ToolStatus(
            id,
            displayName,
            resolvedExe,
            output.firstLine.isEmpty() ? "Detected" : output.firstLine,
            true,
            targetSupport,
            "Available at " + resolvedExe,
            ""
        );
    }

    private ToolStatus detectWsl() {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        if (!os.contains("win")) {
            return new ToolStatus(
                "wsl",
                "WSL Linux Bridge",
                null,
                "",
                false,
                "Windows Host Only",
                "Not applicable on non-Windows host (" + System.getProperty("os.name") + ").",
                ""
            );
        }
        Path wslExe = resolveOnPathOrFile("wsl");
        if (wslExe == null) {
            return new ToolStatus(
                "wsl",
                "WSL Linux Distro",
                null,
                "",
                false,
                "Linux ELF64 Execution on Windows",
                "wsl.exe not found on Windows.",
                "Install WSL (`wsl --install`) with nasm + binutils/gcc to execute Linux ELF64 binaries on Windows."
            );
        }
        ProbeOutput probe = runProbe(List.of(wslExe.toString(), "-e", "true"));
        if (probe.exitCode != 0) {
            return new ToolStatus(
                "wsl",
                "WSL Linux Distro",
                wslExe,
                "",
                false,
                "Linux ELF64 Execution on Windows",
                probe.firstLine.isEmpty() ? "WSL has no installed Linux distribution." : probe.firstLine,
                "Run `wsl --install` and install nasm + gcc inside Linux to run Linux ELF64 binaries."
            );
        }
        return new ToolStatus(
            "wsl",
            "WSL Linux Distro",
            wslExe,
            "WSL Ready",
            true,
            "Linux ELF64 Assembly & Execution on Windows",
            "Active WSL distribution detected.",
            ""
        );
    }

    public static Path resolveOnPathOrFile(String command) {
        if (command == null || command.isBlank()) {
            return null;
        }
        Path direct = Path.of(command);
        if (direct.isAbsolute() || command.contains("/") || command.contains("\\")) {
            return Files.isRegularFile(direct.toAbsolutePath().normalize())
                ? direct.toAbsolutePath().normalize()
                : null;
        }
        String pathEnv = System.getenv("PATH");
        if (pathEnv == null) {
            return null;
        }
        boolean isWin = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
        String[] exts = isWin ? new String[]{"", ".exe", ".cmd", ".bat"} : new String[]{""};
        for (String dirStr : pathEnv.split(java.io.File.pathSeparator)) {
            if (dirStr == null || dirStr.isBlank()) {
                continue;
            }
            Path dir = Path.of(dirStr.trim());
            for (String ext : exts) {
                Path candidate = dir.resolve(command + ext);
                if (Files.isRegularFile(candidate)) {
                    return candidate.toAbsolutePath().normalize();
                }
            }
        }
        return null;
    }

    private static ProbeOutput runProbe(List<String> command) {
        ProcessBuilder pb = new ProcessBuilder(command);
        pb.redirectErrorStream(true);
        try {
            Process proc = pb.start();
            String firstLine = "";
            try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(proc.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    String cleaned = line.replace("\0", "").trim();
                    if (!cleaned.isEmpty()) {
                        firstLine = cleaned;
                        break;
                    }
                }
            }
            if (!proc.waitFor(PROBE_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                proc.destroyForcibly();
                return new ProbeOutput(-1, "");
            }
            return new ProbeOutput(proc.exitValue(), firstLine);
        } catch (IOException ex) {
            return new ProbeOutput(-1, "");
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return new ProbeOutput(-1, "");
        }
    }

    private static String setupHintFor(String id) {
        return switch (id) {
            case "nasm" -> "Install NASM 2.15+ (Windows winget/choco or inside Linux/WSL) to assemble .asm outputs.";
            case "gcc" -> "Install GCC/MinGW or Linux build-essential to link libc/libm programs.";
            case "ld" -> "Install GNU binutils ld (or WSL Linux binutils) for ELF64 linking.";
            case "javac", "java" -> "Ensure JDK 21 is on PATH or set explicit Java/Javac executable paths.";
            default -> "";
        };
    }

    private record ProbeOutput(int exitCode, String firstLine) {
    }
}
