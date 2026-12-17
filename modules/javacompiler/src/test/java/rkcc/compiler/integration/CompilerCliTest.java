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
import rkcc.compiler.diagnostics.Diagnostic;
import rkcc.compiler.diagnostics.DiagnosticCode;
import rkcc.compiler.diagnostics.SourceLocation;

/**
 * Automated tests for {@link CompilerCli} verifying stage flags, output file
 * creation, diagnostics formatting, and process exit codes.
 */
class CompilerCliTest {

    private final CompilerCli cli = new CompilerCli();

    @Test
    void formatsDiagnosticsInIdeStyleLineFormat() {
        Diagnostic diagnostic = Diagnostic.error(
                DiagnosticCode.SEM_UNDEFINED_VARIABLE,
                "Variable 'missing' is not declared",
                new SourceLocation(4, 13, 42));
        assertEquals(
                "Broken.java:4:13: error [SEM001] Variable 'missing' is not declared",
                CompilerCli.formatDiagnosticLine("Broken.java", diagnostic));
    }

    @Test
    void compilesValidFileWritesAssemblyAndDisplaysRequestedStages(@TempDir Path tempDir) throws Exception {
        Path sourceFile = tempDir.resolve("ValidProgram.java");
        Path asmFile = tempDir.resolve("out/ValidProgram.asm");
        Files.writeString(sourceFile, "int a = 10;\nint b = a * 2;\n");

        ByteArrayOutputStream outBytes = new ByteArrayOutputStream();
        ByteArrayOutputStream errBytes = new ByteArrayOutputStream();

        int exit = cli.run(
                new String[] {
                        "--input", sourceFile.toString(),
                        "--output", asmFile.toString(),
                        "--tokens",
                        "--ast",
                        "--semantic",
                        "--verbose"
                },
                new PrintStream(outBytes, true, StandardCharsets.UTF_8),
                new PrintStream(errBytes, true, StandardCharsets.UTF_8));

        assertEquals(CompilerCli.EXIT_SUCCESS, exit);
        assertEquals("", errBytes.toString(StandardCharsets.UTF_8));
        assertTrue(Files.exists(asmFile));

        String stdout = outBytes.toString(StandardCharsets.UTF_8);
        assertTrue(stdout.contains("=== TOKENS"));
        assertTrue(stdout.contains("=== AST ==="));
        assertTrue(stdout.contains("=== SEMANTIC SYMBOL TABLE ==="));
        assertTrue(stdout.contains("=== GENERATED ASSEMBLY"));
        assertTrue(stdout.contains("Compilation succeeded"));

        String writtenAsm = Files.readString(asmFile);
        assertTrue(writtenAsm.contains("v_a: resd 1"));
        assertTrue(writtenAsm.contains("v_b: resd 1"));
    }

    @Test
    void supportsHelpTargetAndJsonInspectionFlags(@TempDir Path tempDir) throws Exception {
        ByteArrayOutputStream outBytes = new ByteArrayOutputStream();
        ByteArrayOutputStream errBytes = new ByteArrayOutputStream();

        assertEquals(CompilerCli.EXIT_SUCCESS, cli.run(
                new String[] { "--help" },
                new PrintStream(outBytes, true, StandardCharsets.UTF_8),
                new PrintStream(errBytes, true, StandardCharsets.UTF_8)));
        assertTrue(outBytes.toString(StandardCharsets.UTF_8).contains("Usage: rkcc-javac"));

        outBytes.reset();
        assertEquals(CompilerCli.EXIT_SUCCESS, cli.run(
                new String[] { "--target" },
                new PrintStream(outBytes, true, StandardCharsets.UTF_8),
                new PrintStream(errBytes, true, StandardCharsets.UTF_8)));
        assertTrue(outBytes.toString(StandardCharsets.UTF_8).contains("x86_64-nasm-proposed"));

        Path sourceFile = tempDir.resolve("JsonSample.java");
        Files.writeString(sourceFile, "byte x = 42;");
        outBytes.reset();
        assertEquals(CompilerCli.EXIT_SUCCESS, cli.run(
                new String[] { "--input", sourceFile.toString(), "--json" },
                new PrintStream(outBytes, true, StandardCharsets.UTF_8),
                new PrintStream(errBytes, true, StandardCharsets.UTF_8)));
        String json = outBytes.toString(StandardCharsets.UTF_8);
        assertTrue(json.contains("\"success\": true"));
        assertTrue(json.contains("\"type\": \"byte\""));
    }

    @Test
    void returnsMeaningfulErrorExitCodesForInvalidArgsMissingFilesAndCompilationErrors(@TempDir Path tempDir)
            throws Exception {
        ByteArrayOutputStream outBytes = new ByteArrayOutputStream();
        ByteArrayOutputStream errBytes = new ByteArrayOutputStream();
        PrintStream out = new PrintStream(outBytes, true, StandardCharsets.UTF_8);
        PrintStream err = new PrintStream(errBytes, true, StandardCharsets.UTF_8);

        assertEquals(CompilerCli.EXIT_INVALID_ARGS, cli.run(new String[] { "--unknown" }, out, err));
        assertEquals(CompilerCli.EXIT_INVALID_ARGS, cli.run(new String[] { "--input" }, out, err));
        assertEquals(CompilerCli.EXIT_INVALID_ARGS, cli.run(new String[0], out, err));

        Path missing = tempDir.resolve("DoesNotExist.java");
        assertEquals(CompilerCli.EXIT_IO_ERROR, cli.run(
                new String[] { "--input", missing.toString() }, out, err));

        Path invalidSource = tempDir.resolve("Broken.java");
        Path shouldNotExistAsm = tempDir.resolve("Broken.asm");
        Files.writeString(invalidSource, "int a = missingVar + 1;");
        errBytes.reset();
        int compileErrExit = cli.run(
                new String[] { "--input", invalidSource.toString(), "--output", shouldNotExistAsm.toString() },
                out,
                err);

        assertEquals(CompilerCli.EXIT_COMPILATION_ERROR, compileErrExit);
        assertFalse(Files.exists(shouldNotExistAsm));
        String stderr = errBytes.toString(StandardCharsets.UTF_8);
        assertTrue(stderr.contains("SEM001"));
        assertTrue(stderr.contains("Compilation failed at stage: Semantic Analysis"));
    }
}
