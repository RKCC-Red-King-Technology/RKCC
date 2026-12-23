package rkcc.compiler.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import rkcc.compiler.codegen.AssemblyExecutionRequest;
import rkcc.compiler.codegen.AssemblyExecutionResult;
import rkcc.compiler.codegen.NativeExecutionService;
import rkcc.compiler.codegen.NativeTestPreconditions;
import rkcc.compiler.codegen.NativeToolchainDetector;
import rkcc.compiler.codegen.ToolchainAvailability;
import rkcc.compiler.codegen.X86AssemblyGenerator;
import rkcc.compiler.ir.OptimizationLevel;

class IrAndMetricsPipelineTest {
    private final CompilerPipeline pipeline = new CompilerPipeline();
    private final CompilerCli cli = new CompilerCli(pipeline);
    private final CompilerStageJsonExporter jsonExporter = new CompilerStageJsonExporter();
    private final ToolchainAvailability toolchain = new NativeToolchainDetector().detect();

    @Test
    void populatesTacGraphsAndBenchmarkMetricsWithNullForUnsupportedOrDisabledStages() {
        String source = """
                int a = 10;
                int b = 20;
                int c = 5;
                int result = (a + b) * c;
                """;
        CompilationResult o0 = pipeline.compile(CompilationRequest.of("bench.java", source, OptimizationLevel.NONE));
        assertTrue(o0.success());
        assertTrue(o0.tacProgram().isPresent());
        assertTrue(o0.optimizedTacProgram().isEmpty());
        assertTrue(o0.dependencyGraph().isPresent());
        assertTrue(o0.controlFlowGraph().isPresent());
        assertTrue(o0.callGraph().isPresent());
        assertFalse(o0.callGraph().get().supported());

        CompilerMetrics m0 = o0.metrics().orElseThrow();
        assertNotNull(m0.astGenerationTimeNanos());
        assertNotNull(m0.semanticAnalysisTimeNanos());
        assertNotNull(m0.tacGenerationTimeNanos());
        assertNotNull(m0.dependencyGraphTimeNanos());
        assertNotNull(m0.cfgGenerationTimeNanos());
        assertNotNull(m0.assemblyGenerationTimeNanos());
        assertNull(m0.callGraphTimeNanos());
        assertNull(m0.optimizationTimeNanos());
        assertNull(m0.tacInstructionCountAfterOpt());
        assertNull(m0.callGraphNodeCount());
        assertNull(m0.callGraphEdgeCount());

        CompilationResult o1 = pipeline.compile(CompilationRequest.of("bench.java", source, OptimizationLevel.STANDARD));
        assertTrue(o1.success());
        assertTrue(o1.optimizedTacProgram().isPresent());
        CompilerMetrics m1 = o1.metrics().orElseThrow();
        assertNotNull(m1.optimizationTimeNanos());
        assertNotNull(m1.tacInstructionCountAfterOpt());
        assertTrue(m1.tacInstructionCountAfterOpt() < m1.tacInstructionCountBeforeOpt());
    }

    @Test
    void cliSupportsTacGraphsMetricsAndJsonExportBackwardCompatibility(@TempDir Path tempDir) throws Exception {
        Path src = tempDir.resolve("IrCli.java");
        Files.writeString(src, "int a = 6;\nint b = a * 7;\n", StandardCharsets.UTF_8);

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        int exit = cli.run(
                new String[] {"--input", src.toString(), "--tac", "--graphs", "--metrics", "-O1", "--tac-codegen"},
                new PrintStream(out, true, StandardCharsets.UTF_8),
                new PrintStream(err, true, StandardCharsets.UTF_8));
        assertEquals(CompilerCli.EXIT_SUCCESS, exit, err.toString(StandardCharsets.UTF_8));

        String stdout = out.toString(StandardCharsets.UTF_8);
        assertTrue(stdout.contains("=== TYPED TAC (UNOPTIMIZED) ==="));
        assertTrue(stdout.contains("=== TYPED TAC (OPTIMIZED -O1) ==="));
        assertTrue(stdout.contains("=== DEPENDENCY GRAPH"));
        assertTrue(stdout.contains("=== CONTROL FLOW GRAPH"));
        assertTrue(stdout.contains("=== CALL GRAPH (supported=false) ==="));
        assertTrue(stdout.contains("=== BENCHMARK METRICS ==="));

        CompilationResult res = pipeline.compile(
                new CompilationRequest("IrCli.java", "int a = 6;\nint b = a * 7;\n",
                        true, X86AssemblyGenerator.TARGET_NAME, OptimizationLevel.STANDARD, true));
        String json = jsonExporter.toJson(res);
        assertTrue(json.contains("\"tac\": {"));
        assertTrue(json.contains("\"optimizedTac\": {"));
        assertTrue(json.contains("\"dependencyGraph\": {"));
        assertTrue(json.contains("\"controlFlowGraph\": {"));
        assertTrue(json.contains("\"callGraph\": {"));
        assertTrue(json.contains("\"metrics\": {"));
        assertTrue(json.contains("\"capabilities\": {"));
        assertTrue(json.contains("\"callGraphTimeNanos\": null"));
    }

    @Test
    void tacBackendProducesIdenticalNativeExecutionToLegacyAstBackendWhenToolchainPresent() {
        NativeTestPreconditions.requireOrAssume(toolchain);

        String source = """
                byte b = 12;
                char ch = 'A';
                int x = b + ch;
                long l = (x * 4) + 100000L;
                double d = (1.5 + 2.5) * 3.0;
                """;
        CompilationResult legacyO0 = pipeline.compile(CompilationRequest.of("leg.java", source, OptimizationLevel.NONE));
        CompilationResult tacO0 = pipeline.compile(new CompilationRequest(
                "tac0.java", source, true, X86AssemblyGenerator.TARGET_NAME, OptimizationLevel.NONE, true));
        CompilationResult tacO1 = pipeline.compile(
                CompilationRequest.of("tac1.java", source, OptimizationLevel.STANDARD));

        assertTrue(legacyO0.success());
        assertTrue(tacO0.success());
        assertTrue(tacO1.success());

        NativeExecutionService exec = new NativeExecutionService();
        AssemblyExecutionResult rLeg = exec.execute(new AssemblyExecutionRequest("leg", legacyO0.assembly().orElseThrow()));
        AssemblyExecutionResult rTac0 = exec.execute(new AssemblyExecutionRequest("tac0", tacO0.assembly().orElseThrow()));
        AssemblyExecutionResult rTac1 = exec.execute(new AssemblyExecutionRequest("tac1", tacO1.assembly().orElseThrow()));

        assertEquals(0, rLeg.exitCode(), rLeg.stderr());
        assertEquals(rLeg.stdout(), rTac0.stdout());
        assertEquals(rLeg.stdout(), rTac1.stdout());
    }
}
