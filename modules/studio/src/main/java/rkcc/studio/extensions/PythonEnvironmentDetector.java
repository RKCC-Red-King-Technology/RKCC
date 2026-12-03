package rkcc.studio.extensions;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

/**
 * Detects an available Python 3 interpreter and locates RKCC Studio's extension capture script
 * without relying on shell command concatenation or personal machine paths.
 */
public final class PythonEnvironmentDetector {

    public record PythonInstallation(
        List<String> commandPrefix,
        String versionOutput
    ) {
        public PythonInstallation {
            commandPrefix = List.copyOf(commandPrefix);
            versionOutput = versionOutput == null ? "" : versionOutput;
        }
    }

    private static final long PROBE_TIMEOUT_SECONDS = 5;

    private final List<List<String>> candidateCommands;

    public PythonEnvironmentDetector() {
        this(isWindows()
            ? List.of(List.of("python"), List.of("py", "-3"), List.of("python3"))
            : List.of(List.of("python3"), List.of("python")));
    }

    public PythonEnvironmentDetector(List<List<String>> candidateCommands) {
        this.candidateCommands = List.copyOf(Objects.requireNonNull(
            candidateCommands, "candidateCommands must not be null"));
    }

    public Optional<PythonInstallation> detectPython() {
        return detectPython(candidateCommands);
    }

    Optional<PythonInstallation> detectPython(List<List<String>> candidates) {
        Objects.requireNonNull(candidates, "candidates must not be null");
        for (List<String> prefix : candidates) {
            Optional<PythonInstallation> found = probeCandidate(prefix);
            if (found.isPresent()) {
                return found;
            }
        }
        return Optional.empty();
    }

    public Optional<Path> locateCaptureScript() {
        List<Path> candidates = List.of(
            Path.of("scripts", "capture-vscode-extensions.py"),
            Path.of("modules", "studio", "scripts", "capture-vscode-extensions.py"),
            Path.of("..", "scripts", "capture-vscode-extensions.py")
        );
        for (Path rel : candidates) {
            Path resolved = rel.toAbsolutePath().normalize();
            if (Files.isRegularFile(resolved)) {
                return Optional.of(resolved);
            }
        }
        return Optional.empty();
    }

    private Optional<PythonInstallation> probeCandidate(List<String> prefix) {
        if (prefix.isEmpty()) {
            return Optional.empty();
        }
        try {
            List<String> cmd = new java.util.ArrayList<>(prefix);
            cmd.add("--version");
            Process proc = new ProcessBuilder(cmd)
                .redirectErrorStream(true)
                .start();
            boolean finished = proc.waitFor(PROBE_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            if (!finished) {
                proc.destroyForcibly();
                return Optional.empty();
            }
            String out = new String(proc.getInputStream().readAllBytes(), StandardCharsets.UTF_8).trim();
            if (proc.exitValue() == 0 && out.startsWith("Python 3.")) {
                return Optional.of(new PythonInstallation(prefix, out));
            }
            return Optional.empty();
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return Optional.empty();
        } catch (IOException ex) {
            return Optional.empty();
        }
    }

    private static boolean isWindows() {
        return System.getProperty("os.name", "")
            .toLowerCase(java.util.Locale.ROOT)
            .contains("win");
    }
}
