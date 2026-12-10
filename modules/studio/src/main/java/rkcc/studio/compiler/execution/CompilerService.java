package rkcc.studio.compiler.execution;

import javafx.beans.property.ObjectProperty;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.SimpleObjectProperty;
import rkcc.studio.compiler.acceleration.AccelerationConfiguration;
import rkcc.studio.compiler.artifacts.CompilerArtifact;
import rkcc.studio.compiler.benchmark.BenchmarkRequest;
import rkcc.studio.compiler.benchmark.BenchmarkResult;
import rkcc.studio.compiler.benchmark.BenchmarkStatistics;
import rkcc.studio.compiler.benchmark.PerformanceHistoryService;
import rkcc.studio.compiler.capabilities.CompilationState;
import rkcc.studio.compiler.capabilities.CompilerCapabilities;
import rkcc.studio.compiler.capabilities.OptimizationLevel;
import rkcc.studio.compiler.capabilities.TargetPlatform;
import rkcc.studio.compiler.configuration.CompilerConfiguration;
import rkcc.studio.compiler.configuration.PortableCompilerConfigRepository;
import rkcc.studio.compiler.configuration.SafeBuildCleanupService;
import rkcc.studio.compiler.optimization.AssemblyComparison;
import rkcc.studio.compiler.optimization.OptimizationConfiguration;
import rkcc.studio.compiler.provider.CompilerProvider;
import rkcc.studio.compiler.provider.CompilerProviderRegistry;
import rkcc.studio.compiler.toolchain.ToolchainDetector;
import rkcc.studio.compiler.toolchain.ToolchainReport;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * Central compiler lifecycle coordinator uniting provider capability discovery, toolchain probing,
 * asynchronous compilation/execution/benchmarking, reliable process cancellation, safe artifact
 * cleanup, and team-ready observable state without requiring JavaFX UI nodes.
 */
public final class CompilerService {

    private final CompilerProviderRegistry providerRegistry;
    private final ToolchainDetector toolchainDetector;
    private final PortableCompilerConfigRepository configRepository;
    private final SafeBuildCleanupService cleanupService;
    private final CompilerProcessManager processManager;
    private final PerformanceHistoryService performanceHistory;
    private final Path localOverrideFile;

    private final ExecutorService executor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "rkcc-compiler-worker");
        t.setDaemon(true);
        return t;
    });

    private final ObjectProperty<CompilationState> stateProperty = new SimpleObjectProperty<>(CompilationState.IDLE);
    private final AtomicBoolean benchmarkCancelFlag = new AtomicBoolean(false);
    private final List<Consumer<CompilationResult>> compilationListeners = new CopyOnWriteArrayList<>();
    private final List<Consumer<ExecutionResult>> executionListeners = new CopyOnWriteArrayList<>();
    private final List<Consumer<BenchmarkResult>> benchmarkListeners = new CopyOnWriteArrayList<>();
    private final List<Consumer<String>> consoleListeners = new CopyOnWriteArrayList<>();

    private volatile Path currentWorkspaceRoot;
    private volatile CompilerConfiguration configuration;
    private volatile ToolchainReport latestToolchain;
    private volatile CompilerCapabilities activeCapabilities;
    private volatile CompilationResult latestCompilation;
    private volatile ExecutionResult latestExecution;
    private volatile AssemblyComparison latestAssemblyComparison;

    public CompilerService() {
        this(
            CompilerProviderRegistry.createDefault(),
            new ToolchainDetector(),
            new PortableCompilerConfigRepository(),
            new SafeBuildCleanupService(),
            new CompilerProcessManager(),
            new PerformanceHistoryService(),
            PortableCompilerConfigRepository.defaultLocalConfigPath()
        );
    }

    public CompilerService(
        CompilerProviderRegistry providerRegistry,
        ToolchainDetector toolchainDetector,
        PortableCompilerConfigRepository configRepository,
        SafeBuildCleanupService cleanupService,
        CompilerProcessManager processManager,
        PerformanceHistoryService performanceHistory,
        Path localOverrideFile
    ) {
        this.providerRegistry = Objects.requireNonNull(providerRegistry);
        this.toolchainDetector = Objects.requireNonNull(toolchainDetector);
        this.configRepository = Objects.requireNonNull(configRepository);
        this.cleanupService = Objects.requireNonNull(cleanupService);
        this.processManager = Objects.requireNonNull(processManager);
        this.performanceHistory = Objects.requireNonNull(performanceHistory);
        this.localOverrideFile = localOverrideFile;
        this.configuration = configRepository.loadMerged(null, localOverrideFile);
        refreshToolchainAndCapabilities(null);
    }

    public CompilerProviderRegistry providerRegistry() {
        return providerRegistry;
    }

    public PerformanceHistoryService performanceHistory() {
        return performanceHistory;
    }

    public PortableCompilerConfigRepository configRepository() {
        return configRepository;
    }

    public ReadOnlyObjectProperty<CompilationState> stateProperty() {
        return stateProperty;
    }

    public CompilationState state() {
        return stateProperty.get();
    }

    public CompilerConfiguration configuration() {
        return configuration;
    }

    public ToolchainReport latestToolchain() {
        return latestToolchain;
    }

    public CompilerCapabilities activeCapabilities() {
        return activeCapabilities;
    }

    public Optional<CompilationResult> latestCompilation() {
        return Optional.ofNullable(latestCompilation);
    }

    public Optional<ExecutionResult> latestExecution() {
        return Optional.ofNullable(latestExecution);
    }

    public Optional<AssemblyComparison> latestAssemblyComparison() {
        return Optional.ofNullable(latestAssemblyComparison);
    }

    public void addCompilationListener(Consumer<CompilationResult> listener) {
        compilationListeners.add(Objects.requireNonNull(listener));
    }

    public void addExecutionListener(Consumer<ExecutionResult> listener) {
        executionListeners.add(Objects.requireNonNull(listener));
    }

    public void addBenchmarkListener(Consumer<BenchmarkResult> listener) {
        benchmarkListeners.add(Objects.requireNonNull(listener));
    }

    public void addConsoleListener(Consumer<String> listener) {
        consoleListeners.add(Objects.requireNonNull(listener));
    }

    public synchronized void onWorkspaceChanged(Path workspaceRoot) {
        this.currentWorkspaceRoot = workspaceRoot;
        this.configuration = configRepository.loadMerged(workspaceRoot, localOverrideFile);
        refreshToolchainAndCapabilities(workspaceRoot);
    }

    public synchronized void updateConfiguration(CompilerConfiguration nextConfig, boolean saveLocal, boolean savePortable) {
        this.configuration = Objects.requireNonNull(nextConfig);
        try {
            if (saveLocal) {
                configRepository.saveLocalDeveloperOverride(localOverrideFile, nextConfig);
            }
            if (savePortable && currentWorkspaceRoot != null) {
                configRepository.savePortableProjectConfig(currentWorkspaceRoot, nextConfig);
            }
        } catch (IOException ex) {
            emitConsole("[CONFIG WARNING] Could not persist compiler config: " + ex.getMessage());
        }
        refreshToolchainAndCapabilities(currentWorkspaceRoot);
    }

    public synchronized ToolchainReport refreshToolchainAndCapabilities(Path workspaceRoot) {
        if (workspaceRoot != null) {
            this.currentWorkspaceRoot = workspaceRoot;
        }
        ToolchainReport report = toolchainDetector.detectAll(this.currentWorkspaceRoot, this.configuration);
        this.latestToolchain = report;
        CompilerProvider provider = providerRegistry.find(configuration.activeProviderId())
            .orElse(providerRegistry.all().get(0));
        this.activeCapabilities = provider.detectCapabilities(this.currentWorkspaceRoot, configuration, report);
        return report;
    }

    public String previewCompileCommand(Path sourceFile) {
        if (sourceFile == null) {
            return "(open a .java source file to preview the exact compiler command)";
        }
        CompilerConfiguration cfg = this.configuration;
        CompilerProvider provider = providerRegistry.find(cfg.activeProviderId()).orElse(null);
        if (provider == null) {
            return "(no compiler provider selected)";
        }
        Path buildDir = cfg.resolveSafeBuildDirectory(currentWorkspaceRoot, sourceFile);
        if ("standard-java".equals(provider.id())) {
            String javac = latestToolchain != null && latestToolchain.find("javac").map(t -> t.available()).orElse(false)
                ? latestToolchain.find("javac").get().executableOrLocation().toString() : "javac";
            return javac + " -d " + buildDir.resolve("classes") + " " + sourceFile.toAbsolutePath().normalize();
        }
        if ("rkcc-boolean".equals(provider.id())) {
            return "java -cp <modules/boolean classes> compiler.bool.BoolCompiler "
                + sourceFile.toAbsolutePath().normalize() + " --standalone";
        }
        String rkccLoc = latestToolchain != null && latestToolchain.find("rkcc-java").map(t -> t.available()).orElse(false)
            ? String.valueOf(latestToolchain.find("rkcc-java").get().executableOrLocation())
            : "<unconfigured RKCC JavaCompiler>";
        String asmOut = buildDir.resolve(stripExt(sourceFile.getFileName().toString()) + ".asm").toString();
        return "java -cp " + rkccLoc + " " + cfg.rkccMainClass()
            + " --input " + sourceFile.toAbsolutePath().normalize()
            + " --output " + asmOut + " --json";
    }

    public CompletableFuture<CompilationResult> compileAsync(
        Path sourceFile,
        AccelerationConfiguration accelOverride,
        OptimizationConfiguration optOverride
    ) {
        return CompletableFuture.supplyAsync(() -> compileBlocking(sourceFile, accelOverride, optOverride), executor);
    }

    public CompilationResult compileBlocking(
        Path sourceFile,
        AccelerationConfiguration accelOverride,
        OptimizationConfiguration optOverride
    ) {
        Objects.requireNonNull(sourceFile, "sourceFile must not be null");
        processManager.clearCancellation();
        stateProperty.set(CompilationState.VALIDATING);

        CompilerConfiguration cfg = this.configuration;
        ToolchainReport toolchain = this.latestToolchain != null
            ? this.latestToolchain
            : refreshToolchainAndCapabilities(this.currentWorkspaceRoot);
        CompilerProvider provider = providerRegistry.find(cfg.activeProviderId())
            .orElseThrow(() -> new IllegalStateException("Unknown compiler provider: " + cfg.activeProviderId()));
        CompilerCapabilities caps = this.activeCapabilities != null
            ? this.activeCapabilities
            : provider.detectCapabilities(currentWorkspaceRoot, cfg, toolchain);
        this.activeCapabilities = caps;

        // Mark prior build artifacts stale when starting a new compilation
        invalidatePreviousArtifacts();

        Path buildDir = cfg.resolveSafeBuildDirectory(currentWorkspaceRoot, sourceFile);
        CompilationRequest req = new CompilationRequest(
            UUID.randomUUID().toString(),
            provider.id(),
            sourceFile,
            currentWorkspaceRoot,
            buildDir,
            cfg.targetPlatform(),
            cfg,
            accelOverride != null ? accelOverride : cfg.acceleration(),
            optOverride != null ? optOverride : cfg.optimization(),
            true,
            false
        );

        stateProperty.set(CompilationState.COMPILING);
        emitConsole("[" + Instant.now() + "] Compiling " + sourceFile.getFileName()
            + " via " + provider.displayName() + "...");

        CompilationResult result = provider.compile(req, toolchain, caps, processManager);
        this.latestCompilation = result;
        performanceHistory.recordCompilation(result);

        if (result.cancelled()) {
            stateProperty.set(CompilationState.CANCELLED);
        } else if (result.success()) {
            stateProperty.set(CompilationState.COMPLETED);
        } else {
            stateProperty.set(CompilationState.FAILED);
        }

        emitConsole("  Command: " + String.join(" ", result.executedCommand()));
        emitConsole("  Result: " + result.summaryMessage());
        compilationListeners.forEach(l -> l.accept(result));
        return result;
    }

    public CompletableFuture<ExecutionResult> runLastSuccessfulBuildAsync(List<String> programArgs, String stdin) {
        return CompletableFuture.supplyAsync(() -> {
            processManager.clearCancellation();
            CompilationResult latest = this.latestCompilation;
            if (latest == null || !latest.success() || latest.cancelled()) {
                ExecutionResult blocked = new ExecutionResult(
                    "", false, false, -1, Instant.now(), Instant.now(), List.of(),
                    "", "Cannot execute: no valid successful compilation result exists for the active build.",
                    null, "Execution blocked cleanly (compile successfully first)."
                );
                executionListeners.forEach(l -> l.accept(blocked));
                return blocked;
            }
            Optional<CompilerArtifact> runnable = latest.findRunnableArtifact();
            if (runnable.isEmpty()) {
                ExecutionResult blocked = new ExecutionResult(
                    latest.buildId(), false, false, -1, Instant.now(), Instant.now(), List.of(),
                    "", "No runnable artifact for target " + latest.targetPlatform().displayName()
                        + ". (Linux ELF64 .asm requires NASM + linker under Linux/WSL.)",
                    null, "No runnable artifact produced."
                );
                executionListeners.forEach(l -> l.accept(blocked));
                return blocked;
            }

            stateProperty.set(CompilationState.RUNNING);
            ToolchainReport toolchain = refreshToolchainAndCapabilities(currentWorkspaceRoot);
            CompilerProvider provider = providerRegistry.find(latest.providerId()).orElseThrow();
            ExecutionRequest execReq = new ExecutionRequest(
                latest.buildId(),
                latest.providerId(),
                latest.targetPlatform(),
                currentWorkspaceRoot != null ? currentWorkspaceRoot : latest.buildDirectory(),
                latest.sourceFile(),
                runnable.get(),
                programArgs != null ? programArgs : configuration.programArgs(),
                stdin
            );
            ExecutionResult execRes = provider.execute(execReq, configuration, toolchain, processManager);
            this.latestExecution = execRes;
            stateProperty.set(execRes.cancelled()
                ? CompilationState.CANCELLED
                : (execRes.success() ? CompilationState.COMPLETED : CompilationState.FAILED));
            emitConsole("[RUN] " + execRes.summaryMessage());
            if (!execRes.standardOutput().isBlank()) {
                emitConsole(execRes.standardOutput().trim());
            }
            if (!execRes.standardError().isBlank()) {
                emitConsole("[STDERR] " + execRes.standardError().trim());
            }
            executionListeners.forEach(l -> l.accept(execRes));
            return execRes;
        }, executor);
    }

    public CompletableFuture<ExecutionResult> compileAndRunAsync(Path sourceFile, List<String> programArgs, String stdin) {
        return compileAsync(sourceFile, null, null).thenCompose(compRes -> {
            if (!compRes.success() || compRes.cancelled()) {
                return CompletableFuture.completedFuture(new ExecutionResult(
                    compRes.buildId(), false, compRes.cancelled(), compRes.exitCode(),
                    compRes.startedAt(), compRes.completedAt(), List.of(), "",
                    compRes.cancelled() ? "Compile & Run cancelled." : "Compilation failed; execution skipped safely.",
                    null,
                    compRes.summaryMessage()
                ));
            }
            return runLastSuccessfulBuildAsync(programArgs, stdin);
        });
    }

    public CompletableFuture<CompilationResult> compareOptimizationAssemblyAsync(
        Path sourceFile,
        OptimizationConfiguration baselineOpt,
        OptimizationConfiguration targetOpt
    ) {
        return CompletableFuture.supplyAsync(() -> {
            CompilationResult baseRes = compileBlocking(sourceFile, null, baselineOpt);
            if (!baseRes.success() || baseRes.assemblyText() == null) {
                return baseRes;
            }
            CompilationResult optRes = compileBlocking(sourceFile, null, targetOpt);
            if (optRes.success() && optRes.assemblyText() != null) {
                this.latestAssemblyComparison = AssemblyComparison.compare(
                    baseRes.assemblyText(), optRes.assemblyText());
            }
            return optRes;
        }, executor);
    }

    public CompletableFuture<BenchmarkResult> runBenchmarkAsync(BenchmarkRequest req) {
        return CompletableFuture.supplyAsync(() -> {
            Objects.requireNonNull(req, "req must not be null");
            processManager.clearCancellation();
            benchmarkCancelFlag.set(false);
            stateProperty.set(CompilationState.BENCHMARKING);
            emitConsole("[BENCHMARK] Starting " + req.mode().displayName()
                + " (" + req.warmUpIterations() + " warm-up, " + req.measuredIterations() + " measured)...");

            CompilerConfiguration cfg = req.configuration().withProviderAndTarget(req.providerId(), req.targetPlatform());
            ToolchainReport toolchain = toolchainDetector.detectAll(req.workspaceRoot(), cfg);
            CompilerProvider provider = providerRegistry.find(req.providerId()).orElse(null);
            if (provider == null) {
                BenchmarkResult failed = failedBenchmark(req, "Unknown compiler provider: " + req.providerId(), false);
                stateProperty.set(CompilationState.FAILED);
                benchmarkListeners.forEach(l -> l.accept(failed));
                return failed;
            }
            CompilerCapabilities caps = provider.detectCapabilities(req.workspaceRoot(), cfg, toolchain);
            if (!caps.available()) {
                BenchmarkResult failed = failedBenchmark(req, caps.unavailableReason(), false);
                stateProperty.set(CompilationState.FAILED);
                benchmarkListeners.forEach(l -> l.accept(failed));
                return failed;
            }

            List<Double> primarySamples = new ArrayList<>();
            List<Double> comparisonSamples = new ArrayList<>();
            Path buildDir = cfg.resolveSafeBuildDirectory(req.workspaceRoot(), req.sourceFile());
            Boolean equivalentOut = null;

            for (int i = 0; i < req.warmUpIterations(); i++) {
                if (benchmarkCancelFlag.get()) {
                    return finishCancelledBenchmark(req, caps, primarySamples, comparisonSamples);
                }
                CompilationResult warm = runSingleIteration(provider, req, buildDir, toolchain, caps, false, false);
                if (!warm.success()) {
                    BenchmarkResult err = failedBenchmark(req, "Warm-up compilation failed: " + warm.summaryMessage(), warm.cancelled());
                    stateProperty.set(warm.cancelled() ? CompilationState.CANCELLED : CompilationState.FAILED);
                    benchmarkListeners.forEach(l -> l.accept(err));
                    return err;
                }
            }

            for (int i = 0; i < req.measuredIterations(); i++) {
                if (benchmarkCancelFlag.get()) {
                    return finishCancelledBenchmark(req, caps, primarySamples, comparisonSamples);
                }
                if (req.mode() == BenchmarkRequest.BenchmarkMode.EXECUTION_BENCHMARK) {
                    CompilationResult compiled = runSingleIteration(provider, req, buildDir, toolchain, caps, false, false);
                    if (!compiled.success() || compiled.findRunnableArtifact().isEmpty()) {
                        BenchmarkResult err = failedBenchmark(req, "Compilation/runnable artifact failed.", compiled.cancelled());
                        stateProperty.set(CompilationState.FAILED);
                        benchmarkListeners.forEach(l -> l.accept(err));
                        return err;
                    }
                    ExecutionResult exec = provider.execute(
                        new ExecutionRequest(compiled.buildId(), provider.id(), req.targetPlatform(),
                            req.workspaceRoot() != null ? req.workspaceRoot() : buildDir,
                            req.sourceFile(), compiled.findRunnableArtifact().get(), req.programArgs(), ""),
                        cfg, toolchain, processManager
                    );
                    if (!exec.success()) {
                        BenchmarkResult err = failedBenchmark(req, "Program execution failed (exit " + exec.exitCode() + ").", exec.cancelled());
                        stateProperty.set(exec.cancelled() ? CompilationState.CANCELLED : CompilationState.FAILED);
                        benchmarkListeners.forEach(l -> l.accept(err));
                        return err;
                    }
                    primarySamples.add(exec.metrics().editorMeasuredRuntimeMs());
                } else if (req.mode() == BenchmarkRequest.BenchmarkMode.ACCELERATED_VS_BASELINE) {
                    CompilationResult base = runSingleIteration(provider, req, buildDir, toolchain, caps, false, false);
                    CompilationResult acc = runSingleIteration(provider, req, buildDir, toolchain, caps, true, false);
                    if (!base.success() || !acc.success()) {
                        BenchmarkResult err = failedBenchmark(req, "Comparison compile failed.", base.cancelled() || acc.cancelled());
                        stateProperty.set(CompilationState.FAILED);
                        benchmarkListeners.forEach(l -> l.accept(err));
                        return err;
                    }
                    comparisonSamples.add(base.metrics().editorMeasuredTotalMs());
                    primarySamples.add(acc.metrics().editorMeasuredTotalMs());
                } else if (req.mode() == BenchmarkRequest.BenchmarkMode.OPTIMIZED_VS_BASELINE) {
                    CompilationResult baseC = runSingleIteration(provider, req, buildDir, toolchain, caps, false, false);
                    CompilationResult optC = runSingleIteration(provider, req, buildDir, toolchain, caps, false, true);
                    if (!baseC.success() || !optC.success()
                        || baseC.findRunnableArtifact().isEmpty() || optC.findRunnableArtifact().isEmpty()) {
                        BenchmarkResult err = failedBenchmark(req, "Optimized/baseline build lacked runnable artifact.", false);
                        stateProperty.set(CompilationState.FAILED);
                        benchmarkListeners.forEach(l -> l.accept(err));
                        return err;
                    }
                    ExecutionResult baseRun = provider.execute(
                        new ExecutionRequest(baseC.buildId(), provider.id(), req.targetPlatform(),
                            buildDir, req.sourceFile(), baseC.findRunnableArtifact().get(), req.programArgs(), ""),
                        cfg, toolchain, processManager);
                    ExecutionResult optRun = provider.execute(
                        new ExecutionRequest(optC.buildId(), provider.id(), req.targetPlatform(),
                            buildDir, req.sourceFile(), optC.findRunnableArtifact().get(), req.programArgs(), ""),
                        cfg, toolchain, processManager);
                    if (!baseRun.success() || !optRun.success()) {
                        BenchmarkResult err = failedBenchmark(req, "Program execution comparison failed.", false);
                        stateProperty.set(CompilationState.FAILED);
                        benchmarkListeners.forEach(l -> l.accept(err));
                        return err;
                    }
                    equivalentOut = Objects.equals(baseRun.standardOutput(), optRun.standardOutput());
                    comparisonSamples.add(baseRun.metrics().editorMeasuredRuntimeMs());
                    primarySamples.add(optRun.metrics().editorMeasuredRuntimeMs());
                } else {
                    CompilationResult res = runSingleIteration(
                        provider, req, buildDir, toolchain, caps,
                        req.accelerationConfig().enabled(), req.optimizationConfig().enabled());
                    if (!res.success()) {
                        BenchmarkResult err = failedBenchmark(req, "Compilation failed: " + res.summaryMessage(), res.cancelled());
                        stateProperty.set(res.cancelled() ? CompilationState.CANCELLED : CompilationState.FAILED);
                        benchmarkListeners.forEach(l -> l.accept(err));
                        return err;
                    }
                    primarySamples.add(res.metrics().editorMeasuredTotalMs());
                }
            }

            BenchmarkStatistics primaryStats = BenchmarkStatistics.compute(primarySamples);
            BenchmarkStatistics compStats = comparisonSamples.isEmpty() ? null : BenchmarkStatistics.compute(comparisonSamples);
            double speedup = compStats != null
                ? BenchmarkStatistics.speedupRatio(compStats.meanMs(), primaryStats.meanMs()) : Double.NaN;
            double pct = compStats != null
                ? BenchmarkStatistics.percentageImprovement(compStats.meanMs(), primaryStats.meanMs()) : Double.NaN;

            String methodology = req.warmUpIterations() > 0
                ? "Warm (" + req.warmUpIterations() + " warm-up; Cache State Unverified)"
                : "Cold Start (0 warm-up; Cache State Unverified)";

            BenchmarkResult finished = new BenchmarkResult(
                UUID.randomUUID().toString(),
                Instant.now(),
                provider.id(),
                provider.displayName(),
                caps.compilerVersion(),
                System.getProperty("os.name", "Unknown"),
                System.getProperty("os.arch", "Unknown"),
                req.targetPlatform(),
                req.sourceFile().getFileName().toString(),
                req.mode(),
                methodology,
                req.warmUpIterations(),
                req.measuredIterations(),
                req.accelerationConfig().enabled(),
                req.optimizationConfig().enabled(),
                req.optimizationConfig().level(),
                true,
                false,
                String.format("Completed %d iterations: mean %.2f ms (min %.2f ms, max %.2f ms).",
                    primaryStats.validSampleCount(), primaryStats.meanMs(), primaryStats.minMs(), primaryStats.maxMs()),
                primarySamples,
                primaryStats,
                comparisonSamples,
                compStats,
                speedup,
                pct,
                equivalentOut
            );
            performanceHistory.recordBenchmark(finished);
            stateProperty.set(CompilationState.COMPLETED);
            emitConsole("[BENCHMARK] " + finished.statusMessage());
            benchmarkListeners.forEach(l -> l.accept(finished));
            return finished;
        }, executor);
    }

    public CompletableFuture<SafeBuildCleanupService.CleanResult> cleanBuildAsync(Path sourceFile) {
        return CompletableFuture.supplyAsync(() -> {
            Path buildDir = configuration.resolveSafeBuildDirectory(currentWorkspaceRoot, sourceFile);
            invalidatePreviousArtifacts();
            var res = cleanupService.cleanBuildDirectory(currentWorkspaceRoot, buildDir);
            emitConsole("[CLEAN] " + res.summary());
            return res;
        }, executor);
    }

    public CompletableFuture<CompilationResult> rebuildAsync(Path sourceFile) {
        return cleanBuildAsync(sourceFile).thenCompose(clean -> compileAsync(sourceFile, null, null));
    }

    public CompletableFuture<CompilerProcessManager.ProcessOutput> runCommandInWorkspaceAsync(
        List<String> command,
        Path workingDirectory
    ) {
        return CompletableFuture.supplyAsync(() -> {
            processManager.clearCancellation();
            stateProperty.set(CompilationState.RUNNING);
            try {
                var out = processManager.runBlocking(command, workingDirectory, "", 60);
                stateProperty.set(out.cancelled() ? CompilationState.CANCELLED
                    : (out.exitCode() == 0 ? CompilationState.COMPLETED : CompilationState.FAILED));
                return out;
            } catch (IOException ex) {
                stateProperty.set(CompilationState.FAILED);
                return new CompilerProcessManager.ProcessOutput(
                    false, false, false, -1, Instant.now(), Instant.now(), 0,
                    "", ex.getMessage(), command
                );
            }
        }, executor);
    }

    public boolean cancelCurrentOperation() {
        benchmarkCancelFlag.set(true);
        boolean killed = processManager.cancelActiveProcess();
        if (killed) {
            stateProperty.set(CompilationState.CANCELLED);
            emitConsole("[STOP] Active compiler/runtime process cancelled.");
        }
        return killed;
    }

    public void shutdown() {
        cancelCurrentOperation();
        executor.shutdownNow();
    }

    private CompilationResult runSingleIteration(
        CompilerProvider provider,
        BenchmarkRequest req,
        Path buildDir,
        ToolchainReport toolchain,
        CompilerCapabilities caps,
        boolean useAccel,
        boolean useOpt
    ) {
        CompilationRequest cr = new CompilationRequest(
            UUID.randomUUID().toString(),
            provider.id(),
            req.sourceFile(),
            req.workspaceRoot(),
            buildDir,
            req.targetPlatform(),
            req.configuration(),
            useAccel ? req.accelerationConfig() : AccelerationConfiguration.disabled(),
            useOpt ? req.optimizationConfig() : OptimizationConfiguration.disabled(),
            true,
            true
        );
        return provider.compile(cr, toolchain, caps, processManager);
    }

    private BenchmarkResult finishCancelledBenchmark(
        BenchmarkRequest req,
        CompilerCapabilities caps,
        List<Double> primary,
        List<Double> comparison
    ) {
        stateProperty.set(CompilationState.CANCELLED);
        BenchmarkResult res = new BenchmarkResult(
            UUID.randomUUID().toString(), Instant.now(), req.providerId(), caps.compilerName(),
            caps.compilerVersion(), System.getProperty("os.name", ""), System.getProperty("os.arch", ""),
            req.targetPlatform(), req.sourceFile().getFileName().toString(), req.mode(),
            "Cancelled", req.warmUpIterations(), req.measuredIterations(),
            req.accelerationConfig().enabled(), req.optimizationConfig().enabled(),
            req.optimizationConfig().level(), false, true, "Benchmark cancelled.",
            primary, BenchmarkStatistics.compute(primary), comparison,
            comparison.isEmpty() ? null : BenchmarkStatistics.compute(comparison),
            Double.NaN, Double.NaN, null
        );
        benchmarkListeners.forEach(l -> l.accept(res));
        return res;
    }

    private static BenchmarkResult failedBenchmark(BenchmarkRequest req, String msg, boolean cancelled) {
        return new BenchmarkResult(
            UUID.randomUUID().toString(), Instant.now(), req.providerId(), req.providerId(), "",
            System.getProperty("os.name", ""), System.getProperty("os.arch", ""), req.targetPlatform(),
            req.sourceFile().getFileName().toString(), req.mode(), "Aborted",
            req.warmUpIterations(), req.measuredIterations(),
            req.accelerationConfig().enabled(), req.optimizationConfig().enabled(),
            req.optimizationConfig().level(), false, cancelled, msg,
            List.of(), BenchmarkStatistics.compute(List.of()), List.of(), null, Double.NaN, Double.NaN, null
        );
    }

    private void invalidatePreviousArtifacts() {
        CompilationResult prev = this.latestCompilation;
        if (prev != null && !prev.artifacts().isEmpty()) {
            List<CompilerArtifact> stale = prev.artifacts().stream().map(CompilerArtifact::markStale).toList();
            this.latestCompilation = new CompilationResult(
                prev.buildId(), prev.providerId(), prev.providerDisplayName(), prev.compilerVersion(),
                prev.targetPlatform(), prev.sourceFile(), prev.buildDirectory(), false, prev.cancelled(),
                prev.exitCode(), prev.failedStage(), prev.startedAt(), prev.completedAt(),
                prev.executedCommand(), prev.standardOutput(), prev.standardError(), prev.diagnostics(),
                stale, prev.assemblyText(), prev.primaryAssemblyFile(), prev.tokens(), prev.astRoot(),
                prev.irArtifacts(), prev.metrics(), prev.accelerationReport(), prev.optimizationReport(),
                prev.summaryMessage()
            );
        }
    }

    private void emitConsole(String line) {
        consoleListeners.forEach(l -> l.accept(line));
    }

    private static String stripExt(String name) {
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }
}
