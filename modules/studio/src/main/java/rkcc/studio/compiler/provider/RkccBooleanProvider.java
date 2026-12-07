package rkcc.studio.compiler.provider;

import rkcc.studio.compiler.acceleration.AccelerationReport;
import rkcc.studio.compiler.artifacts.ArtifactType;
import rkcc.studio.compiler.artifacts.CompilerArtifact;
import rkcc.studio.compiler.benchmark.CompilationMetrics;
import rkcc.studio.compiler.benchmark.ExecutionMetrics;
import rkcc.studio.compiler.capabilities.AccelerationCapabilities;
import rkcc.studio.compiler.capabilities.CompilationStage;
import rkcc.studio.compiler.capabilities.CompilerCapabilities;
import rkcc.studio.compiler.capabilities.OptimizationCapabilities;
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
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Compiler provider wrapping the checked-out `modules/boolean` prototype (`compiler.bool.BoolCompiler`),
 * producing real x86-64 NASM assembly and structured phase/line/column diagnostics.
 */
public final class RkccBooleanProvider implements CompilerProvider {

    public static final String ID = "rkcc-boolean";

    @Override
    public String id() {
        return ID;
    }

    @Override
    public String displayName() {
        return "RKCC Boolean Compiler (modules/boolean)";
    }

    @Override
    public String description() {
        return "Local boolean prototype (`compiler.bool.BoolCompiler`) generating x86-64 NASM ELF64 assembly";
    }

    @Override
    public CompilerCapabilities detectCapabilities(
        Path workspaceRoot,
        CompilerConfiguration config,
        ToolchainReport toolchain
    ) {
        var boolTool = toolchain.find("rkcc-boolean");
        if (boolTool.isEmpty() || !boolTool.get().available()) {
            return CompilerCapabilities.unavailable(
                ID, displayName(),
                boolTool.map(t -> t.statusMessage()).orElse("modules/boolean not found.")
            );
        }
        return new CompilerCapabilities(
            CompilerCapabilities.CURRENT_SCHEMA_VERSION,
            ID,
            displayName(),
            boolTool.get().version(),
            true,
            "",
            true,   // sourceCompilation
            false,  // tokenExport (not exposed by BoolCompiler CLI)
            false,  // astExport
            false,  // semanticExport
            false,  // irExport
            true,   // assemblyGeneration
            false,  // objectGeneration (requires NASM + ld on Linux/WSL)
            false,
            false,
            true,   // structured diagnostics via phase/line/column parser
            false,
            Set.of(TargetPlatform.LINUX_X86_64),
            List.of("boolean", "! && || & | ^", "== !=", "&= |= ^="),
            AccelerationCapabilities.unsupported("modules/boolean does not expose caching or parallel compilation flags."),
            OptimizationCapabilities.unsupported("modules/boolean does not expose optimization passes."),
            List.of("Outputs Linux ELF64 NASM assembly to stdout; native linking/execution requires NASM + Linux/WSL.")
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
        var boolTool = toolchain.find("rkcc-boolean");
        if (boolTool.isEmpty() || !boolTool.get().available() || boolTool.get().executableOrLocation() == null) {
            return failed(request, started, List.of(), "modules/boolean not detected.", CompilationStage.TOOLCHAIN);
        }

        Path boolRoot = boolTool.get().executableOrLocation();
        try {
            Files.createDirectories(request.buildDirectory());
        } catch (IOException ex) {
            return failed(request, started, List.of(), ex.getMessage(), CompilationStage.TOOLCHAIN);
        }

        Path classesDir = ensureCompiledClasses(boolRoot, request.buildDirectory(), toolchain, processManager);
        if (classesDir == null) {
            return failed(
                request, started, List.of(),
                "Failed to compile modules/boolean classes with javac.",
                CompilationStage.TOOLCHAIN
            );
        }

        String javaExe = toolchain.find("java")
            .filter(t -> t.available() && t.executableOrLocation() != null)
            .map(t -> t.executableOrLocation().toString())
            .orElse("java");

        List<String> cmd = List.of(
            javaExe, "-cp", classesDir.toString(), "compiler.bool.BoolCompiler",
            request.sourceFile().toString(), "--standalone"
        );
        try {
            var out = processManager.runBlocking(cmd, request.buildDirectory(), "", 30);
            if (out.cancelled()) {
                return new CompilationResult(
                    request.buildId(), ID, displayName(), capabilities.compilerVersion(),
                    TargetPlatform.LINUX_X86_64, request.sourceFile(), request.buildDirectory(),
                    false, true, out.exitCode(), CompilationStage.UNKNOWN,
                    out.startedAt(), out.completedAt(), cmd, out.standardOutput(), out.standardError(),
                    List.of(), List.of(), null, null, List.of(), null, List.of(),
                    CompilationMetrics.editorOnly(out.elapsedMs(), 0),
                    AccelerationReport.unavailable(""),
                    OptimizationReport.unavailable(""),
                    "Compilation cancelled."
                );
            }

            if (out.exitCode() == 0 && !out.standardOutput().isBlank()) {
                String baseName = stripExt(request.sourceFile().getFileName().toString());
                Path asmFile = request.buildDirectory().resolve(baseName + ".asm").toAbsolutePath().normalize();
                Files.writeString(asmFile, out.standardOutput(), StandardCharsets.UTF_8);
                long size = Files.size(asmFile);
                CompilerArtifact asmArtifact = new CompilerArtifact(
                    asmFile, ArtifactType.ASSEMBLY, size, Files.getLastModifiedTime(asmFile).toInstant(),
                    request.buildId(), false, false, "BoolCompiler Linux x86-64 NASM assembly"
                );
                return new CompilationResult(
                    request.buildId(), ID, displayName(), capabilities.compilerVersion(),
                    TargetPlatform.LINUX_X86_64, request.sourceFile(), request.buildDirectory(),
                    true, false, 0, CompilationStage.UNKNOWN,
                    out.startedAt(), out.completedAt(), cmd, out.standardOutput(), out.standardError(),
                    List.of(), List.of(asmArtifact), out.standardOutput(), asmFile,
                    List.of(), null, List.of(),
                    CompilationMetrics.editorOnly(out.elapsedMs(), size),
                    AccelerationReport.unavailable(capabilities.acceleration().unavailableReason()),
                    OptimizationReport.unavailable(capabilities.optimization().unavailableReason()),
                    String.format("BoolCompiler emitted %d bytes of x86-64 NASM in %.1f ms.", size, out.elapsedMs())
                );
            }

            List<CompilerDiagnostic> diags = CompilerContractResultParser.parseBoolCompilerOutput(
                out.standardError(), request.sourceFile());
            CompilationStage failedStage = diags.isEmpty() ? CompilationStage.SYNTAX : diags.get(0).stage();
            return new CompilationResult(
                request.buildId(), ID, displayName(), capabilities.compilerVersion(),
                TargetPlatform.LINUX_X86_64, request.sourceFile(), request.buildDirectory(),
                false, false, out.exitCode(), failedStage,
                out.startedAt(), out.completedAt(), cmd, out.standardOutput(), out.standardError(),
                diags, List.of(), null, null, List.of(), null, List.of(),
                CompilationMetrics.editorOnly(out.elapsedMs(), 0),
                AccelerationReport.unavailable(""),
                OptimizationReport.unavailable(""),
                "BoolCompiler reported error(s)."
            );
        } catch (IOException ex) {
            return failed(request, started, cmd, ex.getMessage(), CompilationStage.TOOLCHAIN);
        }
    }

    @Override
    public ExecutionResult execute(
        ExecutionRequest request,
        CompilerConfiguration config,
        ToolchainReport toolchain,
        CompilerProcessManager processManager
    ) {
        return new ExecutionResult(
            request.buildId(), false, false, -1, Instant.now(), Instant.now(), List.of(),
            "", "BoolCompiler generates Linux ELF64 NASM text; native execution requires assembling with nasm + ld under Linux/WSL.",
            new ExecutionMetrics(0, null, -1),
            "Execution unsupported directly on Windows without NASM + ELF64 linker."
        );
    }

    private static Path ensureCompiledClasses(
        Path boolRoot,
        Path buildDir,
        ToolchainReport toolchain,
        CompilerProcessManager processManager
    ) {
        Path existingOut = boolRoot.resolve("out");
        if (Files.isRegularFile(existingOut.resolve("compiler/bool/BoolCompiler.class"))) {
            return existingOut;
        }
        Path studioBoolClasses = buildDir.resolve(".rkcc-bool-classes");
        if (Files.isRegularFile(studioBoolClasses.resolve("compiler/bool/BoolCompiler.class"))) {
            return studioBoolClasses;
        }
        String javac = toolchain.find("javac")
            .filter(t -> t.available() && t.executableOrLocation() != null)
            .map(t -> t.executableOrLocation().toString())
            .orElse("javac");
        try {
            Files.createDirectories(studioBoolClasses);
            List<String> javaSources = new ArrayList<>();
            try (var stream = Files.walk(boolRoot.resolve("src/java"))) {
                stream.filter(p -> p.toString().endsWith(".java"))
                    .forEach(p -> javaSources.add(p.toAbsolutePath().normalize().toString()));
            }
            if (javaSources.isEmpty()) {
                return null;
            }
            List<String> cmd = new ArrayList<>();
            cmd.add(javac);
            cmd.add("-d");
            cmd.add(studioBoolClasses.toString());
            cmd.addAll(javaSources);
            var out = processManager.runBlocking(cmd, boolRoot, "", 30);
            return out.completed() && out.exitCode() == 0 ? studioBoolClasses : null;
        } catch (IOException ex) {
            return null;
        }
    }

    private CompilationResult failed(
        CompilationRequest req,
        Instant started,
        List<String> cmd,
        String msg,
        CompilationStage stage
    ) {
        return new CompilationResult(
            req.buildId(), ID, displayName(), "", TargetPlatform.LINUX_X86_64,
            req.sourceFile(), req.buildDirectory(), false, false, -1, stage,
            started, Instant.now(), cmd, "", msg,
            List.of(new CompilerDiagnostic(DiagnosticSeverity.ERROR, "BOOL-ERR", req.sourceFile(), 0, 0, stage, msg, msg)),
            List.of(), null, null, List.of(), null, List.of(),
            CompilationMetrics.editorOnly(0, 0),
            AccelerationReport.unavailable(""),
            OptimizationReport.unavailable(""),
            msg
        );
    }

    private static String stripExt(String name) {
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }
}
