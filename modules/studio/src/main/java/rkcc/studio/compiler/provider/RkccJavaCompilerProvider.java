package rkcc.studio.compiler.provider;

import rkcc.studio.compiler.acceleration.AccelerationReport;
import rkcc.studio.compiler.artifacts.ArtifactType;
import rkcc.studio.compiler.artifacts.CompilerArtifact;
import rkcc.studio.compiler.benchmark.CompilationMetrics;
import rkcc.studio.compiler.benchmark.ExecutionMetrics;
import rkcc.studio.compiler.capabilities.AccelerationCapabilities;
import rkcc.studio.compiler.capabilities.CompilationStage;
import rkcc.studio.compiler.capabilities.CompilerCapabilities;
import rkcc.studio.compiler.capabilities.CompilerCapabilityContractParser;
import rkcc.studio.compiler.capabilities.OptimizationCapabilities;
import rkcc.studio.compiler.capabilities.OptimizationLevel;
import rkcc.studio.compiler.capabilities.TargetPlatform;
import rkcc.studio.compiler.configuration.CompilerConfiguration;
import rkcc.studio.compiler.diagnostics.CompilerContractResultParser;
import rkcc.studio.compiler.diagnostics.CompilerDiagnostic;
import rkcc.studio.compiler.diagnostics.DiagnosticSeverity;
import rkcc.studio.compiler.execution.CompilationRequest;
import rkcc.studio.compiler.execution.CompilationResult;
import rkcc.studio.compiler.execution.CompilerProcessManager;
import rkcc.studio.compiler.execution.ExecutionRequest;
import rkcc.studio.compiler.execution.ExecutionResult;
import rkcc.studio.compiler.optimization.OptimizationReport;
import rkcc.studio.compiler.toolchain.ToolchainReport;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Primary provider integrating the modular RKCC Java Compiler (`rkcc.compiler.integration.CompilerCli`)
 * or developer-configured local RKCC compiler build, supporting JSON stage snapshots (`--json`),
 * x86-64 NASM assembly output (`--output`), capability-gated acceleration/optimization flags, and
 * honest unavailability reporting when not configured locally.
 */
public final class RkccJavaCompilerProvider implements CompilerProvider {

    public static final String ID = "rkcc-java";

    @Override
    public String id() {
        return ID;
    }

    @Override
    public String displayName() {
        return "RKCC Java Compiler";
    }

    @Override
    public String description() {
        return "Modular RKCC Java-to-x86-64 NASM compiler (`modules/javacompiler` or local build)";
    }

    @Override
    public CompilerCapabilities detectCapabilities(
        Path workspaceRoot,
        CompilerConfiguration config,
        ToolchainReport toolchain
    ) {
        var rkccTool = toolchain.find("rkcc-java");
        if (rkccTool.isEmpty() || !rkccTool.get().available()) {
            String reason = rkccTool.map(t -> t.statusMessage() + " " + t.setupGuidance())
                .orElse("RKCC Java Compiler is not configured or detected locally.");
            return CompilerCapabilities.unavailable(ID, displayName(), reason.trim());
        }

        // Optional capability handshake when developer supplies a compiler supporting Schema v1 JSON flags
        if (!config.rkccCapabilitiesFlag().isBlank()) {
            try {
                List<String> probeCmd = new ArrayList<>(baseInvocationCommand(config, toolchain));
                probeCmd.add(config.rkccCapabilitiesFlag());
                CompilerProcessManager probeRunner = new CompilerProcessManager();
                var out = probeRunner.runBlocking(probeCmd, workspaceRoot, "", 5);
                if (out.completed() && out.exitCode() == 0 && !out.standardOutput().isBlank()) {
                    return CompilerCapabilityContractParser.parse(ID, out.standardOutput());
                }
            } catch (IOException | RuntimeException ignored) {
                // Fall back honestly to verified baseline CompilerCli capabilities below
            }
        }

        boolean wslReady = toolchain.isAvailable("wsl");
        boolean linuxNativeTools = System.getProperty("os.name", "").toLowerCase().contains("linux")
            && toolchain.isAvailable("nasm") && toolchain.isAvailable("ld");
        boolean canExecNative = linuxNativeTools || wslReady;

        return new CompilerCapabilities(
            CompilerCapabilities.CURRENT_SCHEMA_VERSION,
            ID,
            displayName(),
            rkccTool.get().version(),
            true,
            "",
            true,   // sourceCompilation
            true,   // tokenExport (--json tokens)
            true,   // astExport (--json ast)
            true,   // semanticExport (--json semantic)
            false,  // irExport (reserved for future IR/MLIR backend)
            true,   // assemblyGeneration (--output .asm / --json assembly)
            canExecNative,
            canExecNative,
            canExecNative,
            true,   // structuredDiagnostics (--json diagnostics)
            false,  // stageProfiling (pending Ankit acceleration integration)
            Set.of(TargetPlatform.LINUX_X86_64),
            List.of("byte", "short", "char", "int", "long", "float", "double", "casts", "arithmetic", "bitwise"),
            AccelerationCapabilities.unsupported(
                "Compilation acceleration (caching/incremental/parallel/profiling) awaits Ankit's compiler integration."
            ),
            OptimizationCapabilities.unsupported(
                "Compiler optimization levels and passes await Janesh's compiler optimization integration."
            ),
            canExecNative
                ? List.of()
                : List.of("Linux x86-64 ELF64 execution requires WSL or Linux with NASM + ld/gcc; assembly generation stays active.")
        );
    }

    @Override
    public CompilationResult compile(
        CompilationRequest request,
        ToolchainReport toolchain,
        CompilerCapabilities capabilities,
        CompilerProcessManager processManager
    ) {
        Instant started = Instant.now();
        if (!capabilities.available()) {
            return failedResult(
                request, started, List.of(), "", capabilities.unavailableReason(),
                CompilationStage.TOOLCHAIN, List.of(new CompilerDiagnostic(
                    DiagnosticSeverity.ERROR, "RKCC-CFG", request.sourceFile(), 0, 0,
                    CompilationStage.TOOLCHAIN, capabilities.unavailableReason(), capabilities.unavailableReason()
                ))
            );
        }

        try {
            Files.createDirectories(request.buildDirectory());
        } catch (IOException ex) {
            String msg = "Failed to prepare build directory: " + ex.getMessage();
            return failedResult(
                request, started, List.of(), "", msg,
                CompilationStage.TOOLCHAIN, List.of(new CompilerDiagnostic(
                    DiagnosticSeverity.ERROR, "RKCC-IO", request.sourceFile(), 0, 0,
                    CompilationStage.TOOLCHAIN, msg, msg
                ))
            );
        }

        String baseName = stripExtension(request.sourceFile().getFileName().toString());
        Path asmOutput = request.buildDirectory().resolve(baseName + ".asm").toAbsolutePath().normalize();

        List<String> command = new ArrayList<>(baseInvocationCommand(request.configuration(), toolchain));
        command.add("--input");
        command.add(request.sourceFile().toString());
        command.add("--output");
        command.add(asmOutput.toString());
        command.add("--json");

        // Append capability-gated acceleration flags only when advertised by backend
        appendCapabilityGatedAccelerationFlags(command, request, capabilities);
        // Append capability-gated optimization flags only when advertised by backend
        appendCapabilityGatedOptimizationFlags(command, request, capabilities);
        // Append safe user extra args
        command.addAll(request.safeExtraArgs());

        try {
            var procOut = processManager.runBlocking(
                command,
                request.workspaceRoot() != null ? request.workspaceRoot() : request.buildDirectory(),
                "",
                60
            );

            if (procOut.cancelled()) {
                return new CompilationResult(
                    request.buildId(), ID, displayName(), capabilities.compilerVersion(),
                    request.targetPlatform(), request.sourceFile(), request.buildDirectory(),
                    false, true, procOut.exitCode(), CompilationStage.UNKNOWN,
                    procOut.startedAt(), procOut.completedAt(), command,
                    procOut.standardOutput(), procOut.standardError(),
                    List.of(), List.of(), null, null, List.of(), null, List.of(),
                    CompilationMetrics.editorOnly(procOut.elapsedMs(), 0),
                    AccelerationReport.unavailable("Compilation cancelled."),
                    OptimizationReport.unavailable("Compilation cancelled."),
                    "RKCC Java Compiler execution cancelled."
                );
            }

            CompilerContractResultParser.ParsedBackendPayload parsed = null;
            List<CompilerDiagnostic> diagnostics = new ArrayList<>();
            if (!procOut.standardOutput().isBlank() && procOut.standardOutput().trim().startsWith("{")) {
                try {
                    parsed = CompilerContractResultParser.parseJsonSnapshot(
                        procOut.standardOutput(), request.sourceFile());
                    diagnostics.addAll(parsed.diagnostics());
                } catch (IOException parseEx) {
                    diagnostics.add(new CompilerDiagnostic(
                        DiagnosticSeverity.WARNING, "RKCC-JSON", request.sourceFile(), 0, 0,
                        CompilationStage.UNKNOWN, "Malformed compiler JSON snapshot: " + parseEx.getMessage(),
                        procOut.standardOutput()
                    ));
                }
            }

            boolean succeeded = procOut.exitCode() == 0 && (parsed == null || parsed.success());
            String assemblyText = null;
            Path verifiedAsm = Files.isRegularFile(asmOutput, LinkOption.NOFOLLOW_LINKS) ? asmOutput : null;
            if (verifiedAsm != null) {
                assemblyText = Files.readString(verifiedAsm, StandardCharsets.UTF_8);
            } else if (parsed != null && parsed.assemblyText() != null) {
                assemblyText = parsed.assemblyText();
                Files.writeString(asmOutput, assemblyText, StandardCharsets.UTF_8);
                verifiedAsm = asmOutput;
            }

            List<CompilerArtifact> artifacts = new ArrayList<>();
            long totalBytes = 0;
            if (verifiedAsm != null && Files.isRegularFile(verifiedAsm)) {
                long size = Files.size(verifiedAsm);
                totalBytes += size;
                artifacts.add(new CompilerArtifact(
                    verifiedAsm,
                    ArtifactType.ASSEMBLY,
                    size,
                    Files.getLastModifiedTime(verifiedAsm).toInstant(),
                    request.buildId(),
                    false,
                    false,
                    "RKCC x86-64 NASM assembly"
                ));
            }
            if (!succeeded && diagnostics.isEmpty() && !procOut.standardError().isBlank()) {
                diagnostics.add(new CompilerDiagnostic(
                    DiagnosticSeverity.ERROR, "RKCC-ERR", request.sourceFile(), 0, 0,
                    parsed != null ? parsed.failedStage() : CompilationStage.UNKNOWN,
                    procOut.standardError().trim(), procOut.standardError().trim()
                ));
            }

            CompilationMetrics metrics = new CompilationMetrics(
                procOut.elapsedMs(),
                parsed != null ? parsed.compilerReportedTotalMs() : null,
                parsed != null ? parsed.stageTimingsMs() : Map.of(),
                totalBytes
            );

            return new CompilationResult(
                request.buildId(),
                ID,
                displayName(),
                capabilities.compilerVersion(),
                request.targetPlatform(),
                request.sourceFile(),
                request.buildDirectory(),
                succeeded,
                false,
                procOut.exitCode(),
                parsed != null ? parsed.failedStage() : (succeeded ? CompilationStage.UNKNOWN : CompilationStage.SYNTAX),
                procOut.startedAt(),
                procOut.completedAt(),
                command,
                procOut.standardOutput(),
                procOut.standardError(),
                diagnostics,
                artifacts,
                assemblyText,
                verifiedAsm,
                parsed != null ? parsed.tokens() : List.of(),
                parsed != null ? parsed.astRoot() : null,
                parsed != null ? parsed.irArtifacts() : List.of(),
                metrics,
                parsed != null && parsed.accelerationReport() != null
                    ? parsed.accelerationReport()
                    : AccelerationReport.unavailable(capabilities.acceleration().unavailableReason()),
                parsed != null && parsed.optimizationReport() != null
                    ? parsed.optimizationReport()
                    : OptimizationReport.unavailable(capabilities.optimization().unavailableReason()),
                succeeded
                    ? String.format("RKCC compiled cleanly in %.1f ms.", procOut.elapsedMs())
                    : "RKCC compilation failed (exit " + procOut.exitCode() + ")."
            );
        } catch (IOException ex) {
            return failedResult(
                request, started, command, "", ex.getMessage(), CompilationStage.TOOLCHAIN,
                List.of(new CompilerDiagnostic(
                    DiagnosticSeverity.ERROR, "RKCC-EXEC", request.sourceFile(), 0, 0,
                    CompilationStage.TOOLCHAIN, "Failed to run RKCC compiler: " + ex.getMessage(), ex.getMessage()
                ))
            );
        }
    }

    @Override
    public ExecutionResult execute(
        ExecutionRequest request,
        CompilerConfiguration config,
        ToolchainReport toolchain,
        CompilerProcessManager processManager
    ) {
        if (!request.artifact().runnable() || !Files.isRegularFile(request.artifact().path())) {
            return new ExecutionResult(
                request.buildId(), false, false, -1, Instant.now(), Instant.now(), List.of(),
                "", "Native Linux ELF64 assembly cannot execute directly without assembling and linking on Linux/WSL.",
                new ExecutionMetrics(0, null, -1),
                "Execution unavailable: assemble and link ELF64 under Linux/WSL with nasm + ld/gcc."
            );
        }
        List<String> cmd = new ArrayList<>();
        cmd.add(request.artifact().path().toString());
        cmd.addAll(request.programArgs());
        try {
            var out = processManager.runBlocking(cmd, request.workingDirectory(), request.standardInput(), 30);
            return new ExecutionResult(
                request.buildId(),
                out.completed() && out.exitCode() == 0,
                out.cancelled(),
                out.exitCode(),
                out.startedAt(),
                out.completedAt(),
                cmd,
                out.standardOutput(),
                out.standardError(),
                new ExecutionMetrics(out.elapsedMs(), null, out.exitCode()),
                out.cancelled() ? "Execution cancelled." : "Native execution exited with " + out.exitCode()
            );
        } catch (IOException ex) {
            return new ExecutionResult(
                request.buildId(), false, false, -1, Instant.now(), Instant.now(), cmd,
                "", ex.getMessage(), new ExecutionMetrics(0, null, -1),
                "Execution failed: " + ex.getMessage()
            );
        }
    }

    private List<String> baseInvocationCommand(CompilerConfiguration config, ToolchainReport toolchain) {
        if (!config.rkccExecutablePath().isBlank()) {
            return List.of(Path.of(config.rkccExecutablePath()).toAbsolutePath().normalize().toString());
        }
        String javaExe = toolchain.find("java")
            .filter(t -> t.available() && t.executableOrLocation() != null)
            .map(t -> t.executableOrLocation().toString())
            .orElse("java");
        Path loc = toolchain.find("rkcc-java")
            .map(t -> t.executableOrLocation())
            .orElse(Path.of(config.rkccCompilerLocation()));
        if (loc != null && loc.getFileName() != null
            && loc.getFileName().toString().toLowerCase().endsWith(".jar")) {
            return List.of(javaExe, "-jar", loc.toString());
        }
        return List.of(javaExe, "-cp", loc.toString(), config.rkccMainClass());
    }

    private static void appendCapabilityGatedAccelerationFlags(
        List<String> command,
        CompilationRequest request,
        CompilerCapabilities capabilities
    ) {
        var accCaps = capabilities.acceleration();
        var accCfg = request.accelerationOverride();
        if (!accCaps.supported() || !accCfg.enabled()) {
            return;
        }
        if (accCaps.caching() && accCfg.cachingEnabled() && !accCaps.cacheFlag().isEmpty()) {
            command.add(accCaps.cacheFlag());
            if (accCfg.cacheDirectory() != null && !accCaps.cacheDirFlag().isEmpty()) {
                command.add(accCaps.cacheDirFlag());
                command.add(accCfg.cacheDirectory().toString());
            }
        }
        if (accCaps.incrementalCompilation() && accCfg.incrementalEnabled() && !accCaps.incrementalFlag().isEmpty()) {
            command.add(accCaps.incrementalFlag());
        }
        if (accCaps.parallelCompilation() && accCfg.parallelEnabled() && !accCaps.parallelFlag().isEmpty()) {
            command.add(accCaps.parallelFlag());
            if (accCfg.workerCount() > 0 && !accCaps.workersFlag().isEmpty()) {
                command.add(accCaps.workersFlag());
                command.add(Integer.toString(accCfg.workerCount()));
            }
        }
        if (accCaps.stageProfiling() && accCfg.stageProfilingEnabled() && !accCaps.profileFlag().isEmpty()) {
            command.add(accCaps.profileFlag());
        }
    }

    private static void appendCapabilityGatedOptimizationFlags(
        List<String> command,
        CompilationRequest request,
        CompilerCapabilities capabilities
    ) {
        var optCaps = capabilities.optimization();
        var optCfg = request.optimizationOverride();
        if (!optCaps.supported() || !optCfg.enabled()) {
            return;
        }
        OptimizationLevel level = optCfg.level();
        if (optCaps.supportedLevels().contains(level) && optCaps.levelFlags().containsKey(level)) {
            command.add(optCaps.levelFlags().get(level));
        }
        if (optCaps.passSelectionSupported()) {
            for (String passId : optCfg.selectedPassIds()) {
                optCaps.supportedPasses().stream()
                    .filter(p -> p.id().equals(passId))
                    .findFirst()
                    .ifPresent(pass -> {
                        if (!pass.cliFlag().isEmpty()) {
                            command.add(pass.cliFlag());
                        } else if (!optCaps.passFlagPrefix().isEmpty()) {
                            command.add(optCaps.passFlagPrefix() + pass.id());
                        }
                    });
            }
        }
        if (optCaps.optimizationReportSupported() && optCfg.requestReport() && !optCaps.reportFlag().isEmpty()) {
            command.add(optCaps.reportFlag());
        }
    }

    private CompilationResult failedResult(
        CompilationRequest req,
        Instant started,
        List<String> cmd,
        String stdout,
        String stderr,
        CompilationStage stage,
        List<CompilerDiagnostic> diags
    ) {
        return new CompilationResult(
            req.buildId(), ID, displayName(), "", req.targetPlatform(),
            req.sourceFile(), req.buildDirectory(), false, false, -1, stage,
            started, Instant.now(), cmd, stdout, stderr, diags, List.of(),
            null, null, List.of(), null, List.of(),
            CompilationMetrics.editorOnly(0, 0),
            AccelerationReport.unavailable(""),
            OptimizationReport.unavailable(""),
            stderr
        );
    }

    private static String stripExtension(String fileName) {
        int dot = fileName.lastIndexOf('.');
        return dot > 0 ? fileName.substring(0, dot) : fileName;
    }
}
