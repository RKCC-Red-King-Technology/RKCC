package rkcc.compiler.codegen;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

/**
 * Assembles, links, and executes generated Linux x86-64 NASM programs in an
 * isolated temporary workspace using validated {@link ProcessBuilder} arguments
 * and strict timeouts.
 */
public final class NativeExecutionService {

    /**
     * Abstraction over external process execution for deterministic testing.
     */
    @FunctionalInterface
    public interface ProcessRunner {
        ProcessExecutionResult run(List<String> command, Path workingDirectory, Duration timeout)
                throws IOException, InterruptedException;
    }

    private final ToolchainAvailability availability;
    private final ProcessRunner processRunner;

    /**
     * Creates a service using live {@link NativeToolchainDetector} results and OS processes.
     */
    public NativeExecutionService() {
        this(new NativeToolchainDetector().detect(), NativeExecutionService::runOsProcess);
    }

    /**
     * Creates a service with explicit toolchain metadata and process runner.
     */
    public NativeExecutionService(ToolchainAvailability availability, ProcessRunner processRunner) {
        this.availability = Objects.requireNonNull(availability, "availability must not be null");
        this.processRunner = Objects.requireNonNull(processRunner, "processRunner must not be null");
    }

    /**
     * Returns the detected toolchain availability for this service.
     */
    public ToolchainAvailability getAvailability() {
        return availability;
    }

    /**
     * Writes {@code assemblySource}, assembles with NASM ({@code -f elf64}), links with GNU {@code ld},
     * runs the resulting binary, and cleans up temporary files safely.
     */
    public AssemblyExecutionResult execute(AssemblyExecutionRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("request must not be null");
        }
        if (!availability.available() || availability.mode() == ToolchainAvailability.ToolchainMode.UNAVAILABLE) {
            throw new NativeExecutionException(availability.summary()
                    + " Install prerequisites: " + String.join(" ; ", availability.installInstructions()));
        }

        Instant totalStart = Instant.now();
        Path workDir = null;
        try {
            workDir = Files.createTempDirectory("rkcc-native-");
            Path asmFile = workDir.resolve(request.programName() + ".asm");
            Path objFile = workDir.resolve(request.programName() + ".o");
            Path exeFile = workDir.resolve(request.programName());

            String lfAssembly = request.assemblySource().replace("\r\n", "\n");
            Files.writeString(asmFile, lfAssembly, StandardCharsets.UTF_8);

            String asmArg = NativeToolchainDetector.toExecutionPath(asmFile, availability.mode());
            String objArg = NativeToolchainDetector.toExecutionPath(objFile, availability.mode());
            String exeArg = NativeToolchainDetector.toExecutionPath(exeFile, availability.mode());

            List<String> nasmCmd = wrapCommand(
                    availability.mode(),
                    List.of("nasm", "-f", "elf64", asmArg, "-o", objArg));
            ProcessExecutionResult nasmRes = processRunner.run(nasmCmd, workDir, request.toolTimeout());
            if (!nasmRes.succeeded()) {
                return new AssemblyExecutionResult(
                        false,
                        false,
                        false,
                        availability,
                        Optional.of(nasmRes),
                        Optional.empty(),
                        Optional.empty(),
                        Duration.between(totalStart, Instant.now()));
            }

            List<String> linkBaseCmd = requiresLibcLinking(lfAssembly)
                    ? List.of("gcc", "-no-pie", objArg, "-lm", "-o", exeArg)
                    : List.of("ld", objArg, "-o", exeArg);
            List<String> ldCmd = wrapCommand(availability.mode(), linkBaseCmd);
            ProcessExecutionResult ldRes = processRunner.run(ldCmd, workDir, request.toolTimeout());
            if (!ldRes.succeeded()) {
                return new AssemblyExecutionResult(
                        true,
                        false,
                        false,
                        availability,
                        Optional.of(nasmRes),
                        Optional.of(ldRes),
                        Optional.empty(),
                        Duration.between(totalStart, Instant.now()));
            }

            List<String> execCmd = wrapCommand(availability.mode(), List.of(exeArg));
            ProcessExecutionResult execRes = processRunner.run(execCmd, workDir, request.executionTimeout());
            return new AssemblyExecutionResult(
                    true,
                    true,
                    !execRes.timedOut(),
                    availability,
                    Optional.of(nasmRes),
                    Optional.of(ldRes),
                    Optional.of(execRes),
                    Duration.between(totalStart, Instant.now()));
        } catch (IOException ex) {
            throw new NativeExecutionException("I/O error during native execution: " + ex.getMessage(), ex);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new NativeExecutionException("Interrupted while running native execution workflow", ex);
        } finally {
            deleteDirectoryQuietly(workDir);
        }
    }

    static boolean requiresLibcLinking(String assemblySource) {
        if (assemblySource == null || assemblySource.isBlank()) {
            return false;
        }
        for (String line : assemblySource.split("\n")) {
            String trimmed = line.trim();
            if (trimmed.equals("global main") || trimmed.startsWith("extern ")) {
                return true;
            }
        }
        return false;
    }

    static List<String> wrapCommand(ToolchainAvailability.ToolchainMode mode, List<String> baseArgs) {
        if (mode == ToolchainAvailability.ToolchainMode.WSL_LINUX) {
            List<String> wrapped = new ArrayList<>(baseArgs.size() + 2);
            wrapped.add("wsl");
            wrapped.add("-e");
            wrapped.addAll(baseArgs);
            return List.copyOf(wrapped);
        }
        return List.copyOf(baseArgs);
    }

    private static ProcessExecutionResult runOsProcess(
            List<String> command,
            Path workingDirectory,
            Duration timeout) throws IOException, InterruptedException {
        Instant start = Instant.now();
        ProcessBuilder pb = new ProcessBuilder(command);
        pb.directory(workingDirectory.toFile());
        Process proc = pb.start();

        ByteArrayOutputStream stdoutBuf = new ByteArrayOutputStream();
        ByteArrayOutputStream stderrBuf = new ByteArrayOutputStream();
        Thread outReader = startStreamPump(proc.getInputStream(), stdoutBuf);
        Thread errReader = startStreamPump(proc.getErrorStream(), stderrBuf);

        boolean finished = proc.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS);
        boolean timedOut = !finished;
        if (timedOut) {
            proc.destroyForcibly();
            proc.waitFor(2, TimeUnit.SECONDS);
        }
        outReader.join(2000);
        errReader.join(2000);

        int exitCode = timedOut ? -1 : proc.exitValue();
        return new ProcessExecutionResult(
                exitCode,
                stdoutBuf.toString(StandardCharsets.UTF_8),
                stderrBuf.toString(StandardCharsets.UTF_8),
                Duration.between(start, Instant.now()),
                timedOut,
                command);
    }

    private static Thread startStreamPump(InputStream in, ByteArrayOutputStream out) {
        Thread thread = new Thread(() -> {
            try (in) {
                in.transferTo(out);
            } catch (IOException ignored) {
                // Stream closes when process terminates.
            }
        });
        thread.setDaemon(true);
        thread.start();
        return thread;
    }

    private static void deleteDirectoryQuietly(Path dir) {
        if (dir == null || !Files.exists(dir)) {
            return;
        }
        try (Stream<Path> walk = Files.walk(dir)) {
            walk.sorted(Comparator.reverseOrder()).forEach(path -> {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException ignored) {
                    // Best-effort cleanup.
                }
            });
        } catch (IOException ignored) {
            // Best-effort cleanup.
        }
    }
}
