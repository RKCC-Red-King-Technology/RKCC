package rkcc.studio.extensions;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Executes the Python VS Code extension capture script cleanly via ProcessBuilder off the UI
 * thread with argument validation, stdout/stderr capture, timeout protection, cancellation, and
 * JSON inventory import fallback when Python is unavailable.
 */
public final class ExtensionCaptureService {

    public record CaptureRequest(
        String sourceMode,
        List<Path> extraDirectories,
        Path outputInventoryFile,
        Duration timeout
    ) {
        public CaptureRequest {
            sourceMode = (sourceMode == null || sourceMode.isBlank()) ? "auto" : sourceMode.trim();
            extraDirectories = extraDirectories == null ? List.of() : List.copyOf(extraDirectories);
            timeout = timeout == null ? Duration.ofSeconds(45) : timeout;
        }
    }

    public record CaptureResult(
        boolean success,
        boolean cancelled,
        boolean usedFallback,
        int exitCode,
        String statusMessage,
        String stdoutLog,
        String stderrLog,
        Path inventoryFile,
        ExtensionInventory inventory
    ) {
    }

    private final ExtensionStoragePaths storagePaths;
    private final ExtensionInventoryRepository repository;
    private final PythonEnvironmentDetector pythonDetector;
    private final ExtensionCompatibilityAnalyzer analyzer;

    private final AtomicReference<Process> activeProcess = new AtomicReference<>();
    private final AtomicBoolean cancelRequested = new AtomicBoolean(false);

    public ExtensionCaptureService(
        ExtensionStoragePaths storagePaths,
        ExtensionInventoryRepository repository,
        PythonEnvironmentDetector pythonDetector,
        ExtensionCompatibilityAnalyzer analyzer
    ) {
        this.storagePaths = Objects.requireNonNull(storagePaths, "storagePaths must not be null");
        this.repository = Objects.requireNonNull(repository, "repository must not be null");
        this.pythonDetector = Objects.requireNonNull(pythonDetector, "pythonDetector must not be null");
        this.analyzer = Objects.requireNonNull(analyzer, "analyzer must not be null");
    }

    public CompletableFuture<CaptureResult> discoverAsync(CaptureRequest request) {
        Objects.requireNonNull(request, "request must not be null");
        cancelRequested.set(false);
        return CompletableFuture.supplyAsync(() -> executeCaptureBlocking(request));
    }

    public boolean cancelActiveCapture() {
        cancelRequested.set(true);
        Process proc = activeProcess.get();
        if (proc != null && proc.isAlive()) {
            proc.descendants().forEach(ProcessHandle::destroyForcibly);
            proc.destroyForcibly();
            return true;
        }
        return false;
    }

    public CaptureResult executeCaptureBlocking(CaptureRequest request) {
        Objects.requireNonNull(request, "request must not be null");
        Path targetOutput = request.outputInventoryFile() != null
            ? request.outputInventoryFile().toAbsolutePath().normalize()
            : storagePaths.defaultInventoryFile();

        try {
            storagePaths.ensureDirectoriesExist();
        } catch (IOException ex) {
            return new CaptureResult(
                false, false, false, -1,
                "Failed to prepare extension storage directory: " + ex.getMessage(),
                "", ex.getMessage(), targetOutput, ExtensionInventory.empty()
            );
        }

        Optional<PythonEnvironmentDetector.PythonInstallation> python = pythonDetector.detectPython();
        Optional<Path> script = pythonDetector.locateCaptureScript();
        if (python.isEmpty() || script.isEmpty()) {
            String reason = python.isEmpty()
                ? "Python 3 interpreter not detected on PATH"
                : "Capture script capture-vscode-extensions.py not found";
            return fallbackJavaDirectoryScan(request, targetOutput, reason);
        }

        List<String> command = buildValidatedCommand(
            python.get().commandPrefix(),
            script.get(),
            request,
            targetOutput
        );
        return runExternalCaptureCommand(command, request.timeout(), targetOutput);
    }

    CaptureResult runCommandForTesting(List<String> command, Duration timeout, Path outputInventoryFile) {
        cancelRequested.set(false);
        return runExternalCaptureCommand(command, timeout, outputInventoryFile);
    }

    private CaptureResult runExternalCaptureCommand(
        List<String> command,
        Duration timeout,
        Path targetOutput
    ) {
        Process process = null;
        try {
            ProcessBuilder pb = new ProcessBuilder(command);
            process = pb.start();
            activeProcess.set(process);

            final Process running = process;
            CompletableFuture<String> stdoutFuture = CompletableFuture.supplyAsync(() ->
                readStream(running.getInputStream()));
            CompletableFuture<String> stderrFuture = CompletableFuture.supplyAsync(() ->
                readStream(running.getErrorStream()));

            long timeoutMs = Math.max(1_000L, timeout.toMillis());
            boolean finished = false;
            long deadline = System.currentTimeMillis() + timeoutMs;
            while (System.currentTimeMillis() < deadline) {
                if (cancelRequested.get()) {
                    running.descendants().forEach(ProcessHandle::destroyForcibly);
                    running.destroyForcibly();
                    return new CaptureResult(
                        false, true, false, -1,
                        "Extension discovery cancelled by user.",
                        safeJoin(stdoutFuture), safeJoin(stderrFuture),
                        targetOutput, ExtensionInventory.empty()
                    );
                }
                if (running.waitFor(100, TimeUnit.MILLISECONDS)) {
                    finished = true;
                    break;
                }
            }

            if (!finished) {
                running.descendants().forEach(ProcessHandle::destroyForcibly);
                running.destroyForcibly();
                return new CaptureResult(
                    false, false, false, -1,
                    "Extension capture timed out after " + timeout.toSeconds() + "s.",
                    safeJoin(stdoutFuture), safeJoin(stderrFuture),
                    targetOutput, ExtensionInventory.empty()
                );
            }

            String stdout = safeJoin(stdoutFuture);
            String stderr = safeJoin(stderrFuture);
            int exitCode = running.exitValue();
            if (exitCode != 0) {
                return new CaptureResult(
                    false, false, false, exitCode,
                    "Capture script failed (exit code " + exitCode + ").",
                    stdout, stderr, targetOutput, ExtensionInventory.empty()
                );
            }

            if (!Files.isRegularFile(targetOutput)) {
                return new CaptureResult(
                    false, false, false, exitCode,
                    "Capture exited cleanly but inventory file was not written: " + targetOutput,
                    stdout, stderr, targetOutput, ExtensionInventory.empty()
                );
            }

            ExtensionInventory inventory = repository.load(targetOutput);
            return new CaptureResult(
                true, false, false, exitCode,
                "Discovered " + inventory.summary().totalDiscovered() + " extensions.",
                stdout, stderr, targetOutput, inventory
            );
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return new CaptureResult(
                false, true, false, -1,
                "Extension discovery interrupted.",
                "", ex.getMessage(), targetOutput, ExtensionInventory.empty()
            );
        } catch (IOException ex) {
            return new CaptureResult(
                false, false, false, -1,
                "Failed to run capture process or read inventory: " + ex.getMessage(),
                "", ex.getMessage(), targetOutput, ExtensionInventory.empty()
            );
        } finally {
            activeProcess.compareAndSet(process, null);
        }
    }

    /**
     * Fallback read-only directory scan in pure Java when Python is missing on the user's host,
     * keeping behavior transparent and saving structured JSON inventory for persistence.
     */
    private CaptureResult fallbackJavaDirectoryScan(
        CaptureRequest request,
        Path targetOutput,
        String reason
    ) {
        List<Path> dirsToScan = new ArrayList<>();
        if (!request.extraDirectories().isEmpty()) {
            dirsToScan.addAll(request.extraDirectories());
        } else {
            dirsToScan.add(Path.of(System.getProperty("user.home"), ".vscode", "extensions"));
        }

        List<ExtensionDescriptor> discovered = new ArrayList<>();
        List<ExtensionSource.DiscoverySourceInfo> sources = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        warnings.add("Fallback Java directory scanner used (" + reason + "); VS Code CLI was skipped.");

        for (int i = 0; i < dirsToScan.size(); i++) {
            Path dir = dirsToScan.get(i).toAbsolutePath().normalize();
            if (!Files.isDirectory(dir)) {
                sources.add(new ExtensionSource.DiscoverySourceInfo(
                    "fallback-dir-" + (i + 1),
                    ExtensionSource.Kind.USER_EXTENSIONS_DIR,
                    dir.toString(),
                    false,
                    0,
                    "Directory does not exist."
                ));
                continue;
            }
            int dirCount = 0;
            try (var stream = Files.list(dir)) {
                List<Path> children = stream.filter(Files::isDirectory).sorted().toList();
                for (Path child : children) {
                    if (cancelRequested.get()) {
                        return new CaptureResult(
                            false, true, true, -1,
                            "Fallback discovery cancelled.", "", "", targetOutput, ExtensionInventory.empty());
                    }
                    Path pkg = child.resolve("package.json");
                    if (child.getFileName().toString().startsWith(".") && !Files.isRegularFile(pkg)) {
                        continue;
                    }
                    dirCount++;
                    ExtensionManifest manifest = Files.isRegularFile(pkg)
                        ? analyzer.parsePackageManifestJson(
                            Files.readString(pkg, StandardCharsets.UTF_8), child.getFileName().toString())
                        : analyzer.parsePackageManifestJson("", child.getFileName().toString());
                    ExtensionCompatibilityReport compat = analyzer.analyze(manifest, false);
                    discovered.add(new ExtensionDescriptor(
                        manifest,
                        ExtensionSource.Kind.USER_EXTENSIONS_DIR,
                        child,
                        List.of(),
                        List.of(),
                        false,
                        compat,
                        false
                    ));
                }
            } catch (IOException ex) {
                warnings.add("Error scanning " + dir + ": " + ex.getMessage());
            }
            sources.add(new ExtensionSource.DiscoverySourceInfo(
                "fallback-dir-" + (i + 1),
                ExtensionSource.Kind.USER_EXTENSIONS_DIR,
                dir.toString(),
                true,
                dirCount,
                "Scanned in Java fallback mode."
            ));
        }

        int valid = (int) discovered.stream().filter(d -> d.manifest().manifestValid()).count();
        int invalid = discovered.size() - valid;
        int candidates = (int) discovered.stream()
            .filter(d -> d.compatibility().state() == ExtensionStatus.CompatibilityState.IMPORT_CANDIDATE)
            .count();
        int hosts = (int) discovered.stream()
            .filter(d -> d.compatibility().state() == ExtensionStatus.CompatibilityState.REQUIRES_HOST)
            .count();

        ExtensionInventory inventory = new ExtensionInventory(
            ExtensionInventory.CURRENT_SCHEMA_VERSION,
            java.time.OffsetDateTime.now().toString(),
            System.getProperty("os.name", "unknown"),
            sources,
            new ExtensionInventory.InventorySummary(
                discovered.size(),
                (int) discovered.stream().map(ExtensionDescriptor::extensionId).distinct().count(),
                valid, invalid, 0, candidates, hosts, 0, Math.max(0, discovered.size() - invalid - candidates - hosts)
            ),
            warnings,
            List.of(),
            discovered
        );
        try {
            repository.save(targetOutput, inventory);
        } catch (IOException ex) {
            warnings.add("Could not persist fallback inventory: " + ex.getMessage());
        }
        return new CaptureResult(
            true,
            false,
            true,
            0,
            "Fallback scan complete (" + reason + "): " + discovered.size() + " extensions.",
            String.join(System.lineSeparator(), warnings),
            "",
            targetOutput,
            inventory
        );
    }

    private static List<String> buildValidatedCommand(
        List<String> pythonPrefix,
        Path scriptPath,
        CaptureRequest request,
        Path outputFile
    ) {
        List<String> cmd = new ArrayList<>(pythonPrefix);
        cmd.add(scriptPath.toString());
        cmd.add("--source");
        cmd.add(request.sourceMode());
        for (Path extra : request.extraDirectories()) {
            cmd.add("--extensions-dir");
            cmd.add(extra.toAbsolutePath().normalize().toString());
        }
        cmd.add("--format");
        cmd.add("json");
        cmd.add("--output");
        cmd.add(outputFile.toString());
        return cmd;
    }

    private static String readStream(java.io.InputStream in) {
        try {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException ex) {
            return "";
        }
    }

    private static String safeJoin(CompletableFuture<String> future) {
        try {
            return future.get(2, TimeUnit.SECONDS);
        } catch (Exception ignored) {
            return "";
        }
    }
}
