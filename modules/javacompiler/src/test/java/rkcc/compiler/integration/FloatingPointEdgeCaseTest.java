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
import rkcc.compiler.diagnostics.DiagnosticCode;

/**
 * End-to-end floating-point integration, example verification, and native IEEE 754 formatting tests.
 */
class FloatingPointEdgeCaseTest {
    private static final CompilerPipeline PIPELINE = new CompilerPipeline();
    private static final ToolchainAvailability TOOLCHAIN = new NativeToolchainDetector().detect();

    @Test
    void compilesAndValidatesFloatingPointExamplePrograms() throws Exception {
        String[] validExamples = {
                "examples/07_basic_float_double.java",
                "examples/08_float_double_promotion.java",
                "examples/09_explicit_numeric_casts.java",
                "examples/10_ieee754_special_values.java",
                "examples/11_floating_remainder_and_expressions.java",
                "examples/12_scientific_and_hex_floats.java",
                "examples/16_nested_mixed_casts.java"
        };
        for (String relPath : validExamples) {
            String src = Files.readString(Path.of(relPath), StandardCharsets.UTF_8);
            CompilationResult res = PIPELINE.compile(relPath, src);
            assertTrue(res.success(), () -> relPath + " failed:\n" + res.formatDiagnostics(src));
            assertTrue(res.assembly().orElseThrow().contains("global main"));
        }

        assertInvalidExample("examples/13_invalid_float_narrowing.java", DiagnosticCode.TYP_INVALID_CONVERSION);
        assertInvalidExample("examples/14_invalid_float_bitwise.java", DiagnosticCode.TYP_TYPE_MISMATCH);
        assertInvalidExample("examples/15_invalid_float_literal_overflow.java", DiagnosticCode.TYP_INTEGER_OUT_OF_RANGE);
    }

    @Test
    void rejectsMalformedHexFloatsUnderflowOverflowAndMixedIntegerDivZero() {
        CompilationResult badHex = PIPELINE.compile("bad_hex.java", "double d = 0x1.5;");
        assertFalse(badHex.success());

        CompilationResult underflowFloat = PIPELINE.compile("underflow.java", "float f = 1.0e-50f;");
        assertFalse(underflowFloat.success());
        assertEquals(DiagnosticCode.TYP_INTEGER_OUT_OF_RANGE, underflowFloat.diagnostics().get(0).code());

        CompilationResult badCastTarget = PIPELINE.compile("bad_cast.java", "int a = (String) 1.5;");
        assertFalse(badCastTarget.success());

        // Floating division by 0.0 must NOT trigger the integer SEM009 divide-by-zero warning.
        CompilationResult floatDivZero = PIPELINE.compile("fdivz.java", "double z = 1.0 / 0.0; float r = 5.0f % 0.0f;");
        assertTrue(floatDivZero.success());
        assertTrue(floatDivZero.diagnostics().isEmpty(), () -> "Unexpected diagnostics: " + floatDivZero.diagnostics());
    }

    @Test
    void executesFormattedSpecialValuesAndCliRunWhenLibcMathAvailable(@TempDir Path tempDir) throws Exception {
        NativeTestPreconditions.requireLibcMathOrAssume(TOOLCHAIN);

        String source = """
                float fInf = 1.0f / 0.0f;
                float fNegInf = -1.0f / 0.0f;
                float fNan = 0.0f / 0.0f;
                float fNegZero = -0.0f;
                double dInf = 1.0 / 0.0;
                double dNegInf = -1.0 / 0.0;
                double dNan = 0.0 / 0.0;
                double dNegZero = -0.0;
                double dPosZero = 0.0;
                double finite = 3.5;
                """;
        CompilationResult compiled = PIPELINE.compile("specials.java", source);
        assertTrue(compiled.success(), () -> compiled.formatDiagnostics(source));

        AssemblyExecutionResult res = new NativeExecutionService().execute(
                new AssemblyExecutionRequest("specials", compiled.assembly().orElseThrow()));
        assertEquals(0, res.exitCode(), res.stderr());
        String out = res.stdout();
        assertTrue(out.contains("fInf=Infinity\n"));
        assertTrue(out.contains("fNegInf=-Infinity\n"));
        assertTrue(out.contains("fNan=NaN\n"));
        assertTrue(out.contains("fNegZero=-0.0\n"));
        assertTrue(out.contains("dInf=Infinity\n"));
        assertTrue(out.contains("dNegInf=-Infinity\n"));
        assertTrue(out.contains("dNan=NaN\n"));
        assertTrue(out.contains("dNegZero=-0.0\n"));
        assertTrue(out.contains("dPosZero=0.0\n"));
        assertTrue(out.contains("finite=3.5\n"));

        // Also test --run via CLI end-to-end on a floating-point program
        Path srcFile = tempDir.resolve("CliFloatRun.java");
        Files.writeString(srcFile, "float a = 1.5f; double b = a + 2.25; int c = (int) b;\n", StandardCharsets.UTF_8);
        ByteArrayOutputStream cliOut = new ByteArrayOutputStream();
        ByteArrayOutputStream cliErr = new ByteArrayOutputStream();
        int exit = new CompilerCli().run(
                new String[] {"--input", srcFile.toString(), "--run"},
                new PrintStream(cliOut, true, StandardCharsets.UTF_8),
                new PrintStream(cliErr, true, StandardCharsets.UTF_8));
        assertEquals(CompilerCli.EXIT_SUCCESS, exit, cliErr.toString(StandardCharsets.UTF_8));
        String cliStdout = cliOut.toString(StandardCharsets.UTF_8);
        assertTrue(cliStdout.contains("b=3.75"));
        assertTrue(cliStdout.contains("c=3"));
    }

    private static void assertInvalidExample(String relPath, DiagnosticCode expectedCode) throws Exception {
        String src = Files.readString(Path.of(relPath), StandardCharsets.UTF_8);
        CompilationResult res = PIPELINE.compile(relPath, src);
        assertFalse(res.success(), () -> "Expected failure for " + relPath);
        assertTrue(res.diagnostics().stream().anyMatch(d -> d.code() == expectedCode),
                () -> "Expected " + expectedCode + " in " + res.diagnostics());
    }
}
