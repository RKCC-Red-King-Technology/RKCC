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
import rkcc.compiler.codegen.NativeToolchainDetector;

/**
 * Tests CLI edge cases (spaces in Windows paths, empty files, --run opt-in,
 * atomic file writes), structured JSON exporter fidelity, and repeated compiler
 * isolation/stability.
 */
class CliJsonStabilityTest {

    private final CompilerCli cli = new CompilerCli();
    private final CompilerPipeline pipeline = new CompilerPipeline();
    private final CompilerStageJsonExporter jsonExporter = new CompilerStageJsonExporter();

    @Test
    void handlesPathsWithSpacesEmptySourceAndUnwritableOutputSafely(@TempDir Path tempDir) throws Exception {
        Path spacedDir = tempDir.resolve("dir with spaces");
        Files.createDirectories(spacedDir);
        Path emptyInput = spacedDir.resolve("Empty File.java");
        Files.writeString(emptyInput, "  // only a comment\n", StandardCharsets.UTF_8);
        Path asmOut = spacedDir.resolve("nested out/Empty File.asm");

        ByteArrayOutputStream outBytes = new ByteArrayOutputStream();
        ByteArrayOutputStream errBytes = new ByteArrayOutputStream();

        int exit = cli.run(
                new String[] {"--input", emptyInput.toString(), "--output", asmOut.toString()},
                new PrintStream(outBytes, true, StandardCharsets.UTF_8),
                new PrintStream(errBytes, true, StandardCharsets.UTF_8));
        assertEquals(CompilerCli.EXIT_SUCCESS, exit, errBytes.toString(StandardCharsets.UTF_8));
        assertTrue(Files.exists(asmOut));
        assertTrue(Files.readString(asmOut).contains("mov rax, 60"));

        // Attempting to write to an existing directory must fail with EXIT_IO_ERROR without crashing
        Path dirAsOutput = spacedDir.resolve("existingDir");
        Files.createDirectories(dirAsOutput);
        int ioFail = cli.run(
                new String[] {"--input", emptyInput.toString(), "--output", dirAsOutput.toString()},
                new PrintStream(outBytes, true, StandardCharsets.UTF_8),
                new PrintStream(errBytes, true, StandardCharsets.UTF_8));
        assertEquals(CompilerCli.EXIT_IO_ERROR, ioFail);
    }

    @Test
    void handlesOptInRunFlagAccordingToHostToolchainAvailability(@TempDir Path tempDir) throws Exception {
        Path src = tempDir.resolve("RunSample.java");
        Files.writeString(src, "int a = 7;\nint b = a * 6;\n", StandardCharsets.UTF_8);

        ByteArrayOutputStream outBytes = new ByteArrayOutputStream();
        ByteArrayOutputStream errBytes = new ByteArrayOutputStream();
        int exit = cli.run(
                new String[] {"--input", src.toString(), "--run"},
                new PrintStream(outBytes, true, StandardCharsets.UTF_8),
                new PrintStream(errBytes, true, StandardCharsets.UTF_8));

        boolean available = new NativeToolchainDetector().detect().available();
        if (available) {
            assertEquals(CompilerCli.EXIT_SUCCESS, exit, errBytes.toString(StandardCharsets.UTF_8));
            assertTrue(outBytes.toString(StandardCharsets.UTF_8).contains("b=42"));
        } else {
            assertEquals(CompilerCli.EXIT_CODEGEN_ERROR, exit);
            assertTrue(errBytes.toString(StandardCharsets.UTF_8).contains("Native execution error"));
        }
    }

    @Test
    void exportsAccurateJsonForSuccessAndFailureWithoutStateLeakage(@TempDir Path tempDir) {
        CompilationResult fail = pipeline.compile("bad.java", "int x = \"str\";");
        assertFalse(fail.success());
        String failJson = jsonExporter.toJson(fail);
        assertTrue(failJson.contains("\"success\": false"));
        assertTrue(failJson.contains("\"failedStage\": \"SYNTAX_ANALYSIS\""));
        assertTrue(failJson.contains("\"assembly\": null"));

        CompilationResult ok = pipeline.compile("good.java", "char ch = '\\n';\nlong l = ch + 10L;");
        assertTrue(ok.success());
        String okJson = jsonExporter.toJson(ok);
        assertTrue(okJson.contains("\"success\": true"));
        assertTrue(okJson.contains("\"resolvedType\": \"char\""));
        assertTrue(okJson.contains("\"resolvedType\": \"long\""));
        assertTrue(okJson.contains("\"assembly\": \""));

        // Verify 50 repeated compilations stay completely isolated with no symbol/diagnostic leakage
        for (int i = 0; i < 50; i++) {
            CompilationResult run = pipeline.compile("loop_" + i + ".java", "int x = " + i + "; int y = x + 1;");
            assertTrue(run.success());
            assertEquals(2, run.semanticResult().orElseThrow().visibleSymbols().size());
            assertTrue(run.diagnostics().isEmpty());
        }

        // Verify a 150-statement program compiles cleanly
        StringBuilder large = new StringBuilder("int base = 1;\n");
        for (int i = 1; i <= 150; i++) {
            large.append("int v").append(i).append(" = base + ").append(i).append(";\n");
        }
        CompilationResult largeResult = pipeline.compile("large.java", large.toString());
        assertTrue(largeResult.success());
        assertEquals(151, largeResult.semanticResult().orElseThrow().visibleSymbols().size());
    }

    @Test
    void serializesFloatingPointSpecialsAsValidQuotedJsonAndDisplaysPrecisionInCli(@TempDir Path tempDir)
            throws Exception {
        String source = """
                float f = -0.0f;
                double nanVal = 0.0 / 0.0;
                double infVal = 1.0 / 0.0;
                int truncated = (int) 3.75;
                """;
        CompilationResult result = pipeline.compile("fp_json.java", source);
        assertTrue(result.success());

        String json = jsonExporter.toJson(result);
        assertTrue(json.contains("\"nodeKind\": \"FloatingPointLiteral\""));
        assertTrue(json.contains("\"nodeKind\": \"CastExpression\""));
        assertTrue(json.contains("\"targetType\": \"int\""));
        assertTrue(json.contains("\"constantValue\": \"NaN\""));
        assertTrue(json.contains("\"constantValue\": \"Infinity\""));
        assertTrue(json.contains("\"constantValue\": \"-0.0\""));
        assertTrue(json.contains("\"category\": \"FLOATING_POINT\""));
        assertTrue(json.contains("\"floatingPoint\": true"));
        assertFalse(json.contains(": NaN"));
        assertFalse(json.contains(": Infinity"));

        Path src = tempDir.resolve("fp_cli.java");
        Files.writeString(src, source, StandardCharsets.UTF_8);
        ByteArrayOutputStream outBytes = new ByteArrayOutputStream();
        ByteArrayOutputStream errBytes = new ByteArrayOutputStream();
        int exit = cli.run(
                new String[] {"--input", src.toString(), "--semantic", "--target"},
                new PrintStream(outBytes, true, StandardCharsets.UTF_8),
                new PrintStream(errBytes, true, StandardCharsets.UTF_8));
        assertEquals(CompilerCli.EXIT_SUCCESS, exit, errBytes.toString(StandardCharsets.UTF_8));
        String stdout = outBytes.toString(StandardCharsets.UTF_8);
        assertTrue(stdout.contains("mantissa=24-bit"));
        assertTrue(stdout.contains("mantissa=53-bit"));
        assertTrue(stdout.contains("SSE2 + libc"));
    }

    @Test
    void keepsJsonAssemblyNullForSemanticOnlySuccessfulCompilation() {
        CompilationRequest request = new CompilationRequest(
                "semantic.json.java",
                "int value = 25;",
                false,
                rkcc.compiler.codegen.X86AssemblyGenerator.TARGET_NAME);

        CompilationResult result = pipeline.compile(request);
        String json = jsonExporter.toJson(result);

        assertTrue(result.success());
        assertTrue(json.contains("\"success\": true"));
        assertTrue(json.contains("\"failedStage\": null"));
        assertTrue(json.contains("\"semantic\": {"));
        assertTrue(json.contains("\"assembly\": null"));
    }
}
