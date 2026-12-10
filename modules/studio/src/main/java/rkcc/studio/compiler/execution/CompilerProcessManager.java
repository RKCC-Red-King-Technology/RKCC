package rkcc.studio.compiler.execution;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Bounded, cancellable ProcessBuilder runner preventing command-line shell injection, terminating
 * child trees cleanly on Stop, capping retained output bytes, and timing runs via {@code System.nanoTime()}.
 */
public final class CompilerProcessManager {

    public record ProcessOutput(
        boolean completed,
        boolean cancelled,
        boolean timedOut,
        int exitCode,
        Instant startedAt,
        Instant completedAt,
        double elapsedMs,
        String standardOutput,
        String standardError,
        List<String> command
    ) {
    }

    private static final int MAX_STREAM_BYTES = 1024 * 1024; // 1 MB cap per stream
    private static final long DEFAULT_TIMEOUT_SECONDS = 60;

    private final AtomicReference<Process> activeProcess = new AtomicReference<>();
    private final AtomicBoolean cancelRequested = new AtomicBoolean(false);

    public boolean isRunning() {
        Process p = activeProcess.get();
        return p != null && p.isAlive();
    }

    public void clearCancellation() {
        cancelRequested.set(false);
    }

    public boolean cancelActiveProcess() {
        cancelRequested.set(true);
        Process p = activeProcess.getAndSet(null);
        if (p == null) {
            return false;
        }
        terminateProcessTree(p);
        return true;
    }

    public ProcessOutput runBlocking(
        List<String> command,
        Path workingDirectory,
        String standardInput,
        long timeoutSeconds
    ) throws IOException {
        Objects.requireNonNull(command, "command must not be null");
        if (command.isEmpty()) {
            throw new IllegalArgumentException("command must not be empty");
        }
        long timeout = timeoutSeconds > 0 ? timeoutSeconds : DEFAULT_TIMEOUT_SECONDS;
        if (cancelRequested.get()) {
            Instant now = Instant.now();
            return new ProcessOutput(false, true, false, -1, now, now, 0.0, "", "Cancelled before launch.", command);
        }

        ProcessBuilder pb = new ProcessBuilder(command);
        if (workingDirectory != null) {
            pb.directory(workingDirectory.toFile());
        }

        Instant startedAt = Instant.now();
        long startNs = System.nanoTime();
        Process proc = pb.start();
        if (!activeProcess.compareAndSet(null, proc)) {
            terminateProcessTree(proc);
            throw new IllegalStateException("Another compiler or runtime process is already active.");
        }
        if (cancelRequested.get()) {
            activeProcess.compareAndSet(proc, null);
            terminateProcessTree(proc);
            return new ProcessOutput(
                false, true, false, -1, startedAt, Instant.now(),
                (System.nanoTime() - startNs) / 1_000_000.0, "", "Process cancelled.", command
            );
        }

        try {
            if (standardInput != null && !standardInput.isEmpty()) {
                try (OutputStream os = proc.getOutputStream()) {
                    os.write(standardInput.getBytes(StandardCharsets.UTF_8));
                    os.flush();
                } catch (IOException ignored) {
                }
            } else {
                try {
                    proc.getOutputStream().close();
                } catch (IOException ignored) {
                }
            }

            ByteArrayOutputStream stdoutBuf = new ByteArrayOutputStream();
            ByteArrayOutputStream stderrBuf = new ByteArrayOutputStream();
            Thread outReader = startStreamReader(proc.getInputStream(), stdoutBuf);
            Thread errReader = startStreamReader(proc.getErrorStream(), stderrBuf);

            boolean finished = proc.waitFor(timeout, TimeUnit.SECONDS);
            boolean timedOut = !finished;
            boolean cancelled = cancelRequested.get();
            if (timedOut || cancelled) {
                terminateProcessTree(proc);
            }
            joinQuietly(outReader);
            joinQuietly(errReader);

            long endNs = System.nanoTime();
            Instant completedAt = Instant.now();
            double elapsedMs = (endNs - startNs) / 1_000_000.0;
            int exitCode = finished ? proc.exitValue() : -1;

            return new ProcessOutput(
                finished && !cancelled,
                cancelled,
                timedOut,
                exitCode,
                startedAt,
                completedAt,
                elapsedMs,
                stdoutBuf.toString(StandardCharsets.UTF_8),
                stderrBuf.toString(StandardCharsets.UTF_8),
                List.copyOf(command)
            );
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            terminateProcessTree(proc);
            double elapsedMs = (System.nanoTime() - startNs) / 1_000_000.0;
            return new ProcessOutput(
                false, true, false, -1, startedAt, Instant.now(), elapsedMs, "", "Process interrupted.", command
            );
        } finally {
            activeProcess.compareAndSet(proc, null);
        }
    }

    private static Thread startStreamReader(InputStream stream, ByteArrayOutputStream target) {
        Thread t = new Thread(() -> {
            byte[] buf = new byte[4096];
            int total = 0;
            boolean truncated = false;
            try (stream) {
                int read;
                while ((read = stream.read(buf)) >= 0) {
                    int remaining = MAX_STREAM_BYTES - total;
                    if (remaining > 0) {
                        int toWrite = Math.min(read, remaining);
                        target.write(buf, 0, toWrite);
                        total += toWrite;
                    } else if (!truncated) {
                        truncated = true;
                        target.write("\n...[output truncated at 1 MB limit]...\n"
                            .getBytes(StandardCharsets.UTF_8));
                    }
                }
            } catch (IOException ignored) {
            }
        }, "rkcc-proc-stream");
        t.setDaemon(true);
        t.start();
        return t;
    }

    private static void joinQuietly(Thread t) {
        try {
            t.join(1500);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }

    private static void terminateProcessTree(Process proc) {
        try {
            proc.toHandle().descendants().forEach(ProcessHandle::destroyForcibly);
        } catch (UnsupportedOperationException | SecurityException ignored) {
        }
        proc.destroy();
        try {
            if (!proc.waitFor(800, TimeUnit.MILLISECONDS)) {
                proc.destroyForcibly();
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            proc.destroyForcibly();
        }
    }
}
