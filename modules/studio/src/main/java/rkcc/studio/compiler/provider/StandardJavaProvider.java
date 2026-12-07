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
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Secondary compiler provider using standard JDK {@code javac} and {@code java} targeting JVM
 * bytecode ({@code .class}). Strictly separated from RKCC native x86-64 compilation.
 */
public final class StandardJavaProvider implements CompilerProvider {

    public static final String ID = "standard-java";
    private static final Pattern PACKAGE_DECL =
        Pattern.compile("^\\s*package\\s+([a-zA-Z_][a-zA-Z0-9_.]*)\\s*;", Pattern.MULTILINE);

    @Override
    public String id() {
        return ID;
    }

    @Override
    public String displayName() {
        return "Standard Java (javac / JVM)";
    }

    @Override
    public String description() {
        return "Standard JDK javac bytecode compiler and JVM launcher (not RKCC native x86-64)";
    }

    @Override
    public CompilerCapabilities detectCapabilities(
        Path workspaceRoot,
        CompilerConfiguration config,
        ToolchainReport toolchain
    ) {
        var javacTool = toolchain.find("javac");
        var javaTool = toolchain.find("java");
        boolean ready = javacTool.map(t -> t.available()).orElse(false)
            && javaTool.map(t -> t.available()).orElse(false);

        if (!ready) {
            return CompilerCapabilities.unavailable(
                ID, displayName(),
                "Standard JDK javac/java executables were not found."
            );
        }

        return new CompilerCapabilities(
            CompilerCapabilities.CURRENT_SCHEMA_VERSION,
            ID,
            displayName(),
            javacTool.get().version(),
            true,
            "",
            true,   // sourceCompilation
            false,  // tokenExport
            false,  // astExport
            false,  // semanticExport
            false,  // irExport
            false,  // assemblyGeneration (JVM bytecode, not x86-64 assembly)
            false,
            false,
            true,   // programExecution on JVM
            true,   // structuredDiagnostics from javac lines
            false,
            Set.of(TargetPlatform.JVM_BYTECODE),
            List.of("Full JDK 21 Java Language & Bytecode Execution"),
            AccelerationCapabilities.unsupported("Standard javac does not use RKCC acceleration infrastructure."),
            OptimizationCapabilities.unsupported("Standard javac does not expose RKCC native optimization passes."),
            List.of("Produces JVM bytecode (.class), not RKCC native x86-64 executables.")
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
        String javac = toolchain.find("javac")
            .filter(t -> t.available() && t.executableOrLocation() != null)
            .map(t -> t.executableOrLocation().toString())
            .orElse("javac");

        Path classesOut = request.buildDirectory().resolve("classes").toAbsolutePath().normalize();
        try {
            Files.createDirectories(classesOut);
        } catch (IOException ex) {
            return new CompilationResult(
                request.buildId(), ID, displayName(), capabilities.compilerVersion(),
                TargetPlatform.JVM_BYTECODE, request.sourceFile(), request.buildDirectory(),
                false, false, -1, CompilationStage.TOOLCHAIN, started, Instant.now(),
                List.of(), "", ex.getMessage(), List.of(), List.of(), null, null, List.of(), null, List.of(),
                CompilationMetrics.editorOnly(0, 0),
                AccelerationReport.unavailable(""),
                OptimizationReport.unavailable(""),
                ex.getMessage()
            );
        }

        List<String> cmd = new ArrayList<>();
        cmd.add(javac);
        cmd.add("-d");
        cmd.add(classesOut.toString());
        cmd.addAll(request.safeExtraArgs());
        cmd.add(request.sourceFile().toString());

        try {
            var out = processManager.runBlocking(cmd, request.buildDirectory(), "", 60);
            if (out.cancelled()) {
                return new CompilationResult(
                    request.buildId(), ID, displayName(), capabilities.compilerVersion(),
                    TargetPlatform.JVM_BYTECODE, request.sourceFile(), request.buildDirectory(),
                    false, true, out.exitCode(), CompilationStage.UNKNOWN,
                    out.startedAt(), out.completedAt(), cmd, out.standardOutput(), out.standardError(),
                    List.of(), List.of(), null, null, List.of(), null, List.of(),
                    CompilationMetrics.editorOnly(out.elapsedMs(), 0),
                    AccelerationReport.unavailable(""),
                    OptimizationReport.unavailable(""),
                    "javac compilation cancelled."
                );
            }

            List<CompilerDiagnostic> diags = CompilerContractResultParser.parseJavacTextOutput(
                out.standardError() + "\n" + out.standardOutput(), request.sourceFile());
            boolean success = out.exitCode() == 0;
            List<CompilerArtifact> artifacts = new ArrayList<>();
            long totalBytes = 0;

            if (success) {
                try (var stream = Files.walk(classesOut, 8)) {
                    for (Path cls : stream.filter(p -> p.toString().endsWith(".class")).toList()) {
                        long size = Files.size(cls);
                        totalBytes += size;
                        artifacts.add(new CompilerArtifact(
                            cls,
                            ArtifactType.BYTECODE,
                            size,
                            Files.getLastModifiedTime(cls).toInstant(),
                            request.buildId(),
                            true,
                            false,
                            "JVM .class bytecode"
                        ));
                    }
                }
            }

            return new CompilationResult(
                request.buildId(),
                ID,
                displayName(),
                capabilities.compilerVersion(),
                TargetPlatform.JVM_BYTECODE,
                request.sourceFile(),
                request.buildDirectory(),
                success,
                false,
                out.exitCode(),
                success ? CompilationStage.UNKNOWN : CompilationStage.SEMANTIC,
                out.startedAt(),
                out.completedAt(),
                cmd,
                out.standardOutput(),
                out.standardError(),
                diags,
                artifacts,
                null,
                null,
                List.of(),
                null,
                List.of(),
                CompilationMetrics.editorOnly(out.elapsedMs(), totalBytes),
                AccelerationReport.unavailable(capabilities.acceleration().unavailableReason()),
                OptimizationReport.unavailable(capabilities.optimization().unavailableReason()),
                success
                    ? String.format("javac compiled %d bytecode file(s) in %.1f ms.", artifacts.size(), out.elapsedMs())
                    : "javac compilation failed (" + diags.size() + " diagnostic(s))."
            );
        } catch (IOException ex) {
            return new CompilationResult(
                request.buildId(), ID, displayName(), capabilities.compilerVersion(),
                TargetPlatform.JVM_BYTECODE, request.sourceFile(), request.buildDirectory(),
                false, false, -1, CompilationStage.TOOLCHAIN, started, Instant.now(),
                cmd, "", ex.getMessage(), List.of(), List.of(), null, null, List.of(), null, List.of(),
                CompilationMetrics.editorOnly(0, 0),
                AccelerationReport.unavailable(""),
                OptimizationReport.unavailable(""),
                "javac invocation failed: " + ex.getMessage()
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
        String javaExe = toolchain.find("java")
            .filter(t -> t.available() && t.executableOrLocation() != null)
            .map(t -> t.executableOrLocation().toString())
            .orElse("java");

        Path classesRoot = resolveClassesRoot(request.artifact().path());
        String mainClass = resolveMainClassName(request.sourceFile());

        List<String> cmd = new ArrayList<>();
        cmd.add(javaExe);
        cmd.add("-cp");
        cmd.add(classesRoot.toString());
        cmd.add(mainClass);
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
                out.cancelled()
                    ? "JVM execution cancelled."
                    : String.format("JVM process exited with %d in %.1f ms.", out.exitCode(), out.elapsedMs())
            );
        } catch (IOException ex) {
            return new ExecutionResult(
                request.buildId(), false, false, -1, Instant.now(), Instant.now(), cmd,
                "", ex.getMessage(), new ExecutionMetrics(0, null, -1),
                "JVM execution failed: " + ex.getMessage()
            );
        }
    }

    private static Path resolveClassesRoot(Path artifactPath) {
        Path p = artifactPath.toAbsolutePath().normalize();
        while (p != null) {
            if (p.getFileName() != null && "classes".equals(p.getFileName().toString())) {
                return p;
            }
            p = p.getParent();
        }
        return artifactPath.getParent() != null ? artifactPath.getParent() : Path.of(".");
    }

    private static String resolveMainClassName(Path sourceFile) {
        String base = sourceFile.getFileName().toString();
        int dot = base.lastIndexOf('.');
        String simple = dot > 0 ? base.substring(0, dot) : base;
        try {
            String content = Files.readString(sourceFile, StandardCharsets.UTF_8);
            Matcher m = PACKAGE_DECL.matcher(content);
            if (m.find()) {
                return m.group(1).trim() + "." + simple;
            }
        } catch (IOException ignored) {
        }
        return simple;
    }
}
