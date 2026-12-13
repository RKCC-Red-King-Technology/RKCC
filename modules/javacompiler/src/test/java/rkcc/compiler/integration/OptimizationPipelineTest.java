package rkcc.compiler.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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
import rkcc.compiler.semantic.OptimizationLevel;

class OptimizationPipelineTest {
    private final CompilerPipeline pipeline = new CompilerPipeline();
    private final CompilerCli cli = new CompilerCli(pipeline);
    private final ToolchainAvailability toolchain = new NativeToolchainDetector().detect();

    @Test
    void o0PreservesUnoptimizedBaselineWhileO1ShrinksAssemblyAndKeepsAstIntact() {
        String source = """
                int a = 10;
                int b = 20;
                a = 30;
                int c = (a + b) * 4 - 5;
                """;

        CompilationResult o0 = pipeline.compile(CompilationRequest.of("opt.java", source, OptimizationLevel.NONE));
        CompilationResult o1 = pipeline.compile(CompilationRequest.of("opt.java", source, OptimizationLevel.STANDARD));

        assertTrue(o0.success(), () -> o0.formatDiagnostics(source));
        assertTrue(o1.success(), () -> o1.formatDiagnostics(source));

        // Original AST and TypedAst in CompilationResult stay identical
        assertEquals(o0.formattedAst(), o1.formattedAst());
        assertEquals(
                o0.semanticResult().orElseThrow().visibleSymbols().keySet(),
                o1.semanticResult().orElseThrow().visibleSymbols().keySet());

        String asmO0 = o0.assembly().orElseThrow();
        String asmO1 = o1.assembly().orElseThrow();
        assertTrue(asmO0.contains("imul "));
        assertFalse(asmO1.contains("imul "));
        // Initial dead store of 10 into a is eliminated, and c = (30 + 20) * 4 - 5 = 195 is folded
        assertFalse(asmO1.contains("mov ebx, 10"));
        assertTrue(asmO1.contains("195"));
        assertTrue(asmO1.lines().count() < asmO0.lines().count());
    }

    @Test
    void o1UsesImmediateInstructionsAndPreservesDivZeroTrap() {
        String source = """
                int zero = 0;
                int x = 10 / zero;
                int y = (x + 5) * 4 - 3;
                int z = y << 33;
                int q = z / 3;
                """;
        CompilationResult o1 = pipeline.compile(CompilationRequest.of("trap.java", source, OptimizationLevel.STANDARD));
        assertTrue(o1.success());
        String asm = o1.assembly().orElseThrow();
        // zero propagated into 10 / 0 remains un-folded and keeps __div_zero check
        assertTrue(asm.contains("jz __div_zero"));
        // Non-constant expressions use immediate ALU/shift lowering and constant-divisor idiv
        assertTrue(asm.contains("add ebx, 5") || asm.contains("add "), asm);
        assertTrue(asm.contains("shl ebx, 2"));
        assertTrue(asm.contains("sub ebx, 3"));
        assertTrue(asm.contains("shl ebx, 1"));
        assertTrue(asm.contains("idiv ecx"));
        assertFalse(asm.contains("and ecx, 31"));
        assertFalse(asm.contains("imul "));
    }

    @Test
    void cliSupportsO1AndO0Flags(@TempDir Path tempDir) throws Exception {
        Path src = tempDir.resolve("OptCli.java");
        Files.writeString(src, "int a = 6 * 7;\n", StandardCharsets.UTF_8);

        ByteArrayOutputStream o0Out = new ByteArrayOutputStream();
        ByteArrayOutputStream o1Out = new ByteArrayOutputStream();
        ByteArrayOutputStream err = new ByteArrayOutputStream();

        int exit0 = cli.run(
                new String[] {"--input", src.toString(), "-O0"},
                new PrintStream(o0Out, true, StandardCharsets.UTF_8),
                new PrintStream(err, true, StandardCharsets.UTF_8));
        int exit1 = cli.run(
                new String[] {"--input", src.toString(), "-O1"},
                new PrintStream(o1Out, true, StandardCharsets.UTF_8),
                new PrintStream(err, true, StandardCharsets.UTF_8));

        assertEquals(CompilerCli.EXIT_SUCCESS, exit0);
        assertEquals(CompilerCli.EXIT_SUCCESS, exit1);
        assertTrue(o0Out.toString(StandardCharsets.UTF_8).contains("imul "));
        assertFalse(o1Out.toString(StandardCharsets.UTF_8).contains("imul "));
        assertTrue(o1Out.toString(StandardCharsets.UTF_8).contains("42"));
    }

    @Test
    void executesO1ProgramsNativelyWithIdenticalResultsToO0WhenToolchainPresent() {
        NativeTestPreconditions.requireOrAssume(toolchain);

        String source = """
                int a = 10;
                int b = 20;
                int c = (a + b) * 4 - 5;
                long l = 1L << 65;
                double d = (1.5 + 2.5) * 3.0;
                """;
        CompilationResult o0 = pipeline.compile(CompilationRequest.of("native_o0.java", source, OptimizationLevel.NONE));
        CompilationResult o1 = pipeline.compile(CompilationRequest.of("native_o1.java", source, OptimizationLevel.STANDARD));
        assertTrue(o0.success());
        assertTrue(o1.success());

        NativeExecutionService exec = new NativeExecutionService();
        AssemblyExecutionResult r0 = exec.execute(new AssemblyExecutionRequest("o0", o0.assembly().orElseThrow()));
        AssemblyExecutionResult r1 = exec.execute(new AssemblyExecutionRequest("o1", o1.assembly().orElseThrow()));
        assertEquals(0, r0.exitCode(), r0.stderr());
        assertEquals(0, r1.exitCode(), r1.stderr());
        assertEquals(r0.stdout(), r1.stdout());
    }
}
