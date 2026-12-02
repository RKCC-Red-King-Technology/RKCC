package rkcc.compiler.codegen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;
import org.junit.jupiter.api.Test;
import rkcc.compiler.ast.AstNode;
import rkcc.compiler.core.AssemblyGenerationContext;
import rkcc.compiler.diagnostics.DiagnosticCollector;
import rkcc.compiler.lexer.Lexer;
import rkcc.compiler.parser.Parser;
import rkcc.compiler.semantic.SemanticAnalysisResult;
import rkcc.compiler.semantic.SemanticAnalyzer;
import rkcc.compiler.semantic.SemanticNode;
import rkcc.compiler.types.FloatingPointType;

/** Verifies SSE/SSE2 x86-64 NASM code generation, XMM allocator, and .rodata IEEE 754 constants. */
class FloatingPointCodegenTest {
    private static final Lexer LEXER = new Lexer();
    private static final Parser PARSER = new Parser();
    private static final SemanticAnalyzer ANALYZER = new SemanticAnalyzer();
    private static final X86AssemblyGenerator GENERATOR = new X86AssemblyGenerator();

    @Test
    void emitsSse2InstructionsRodataConstantsAndLibcMainForFloatAndDouble() {
        String source = """
                float f = 1.5f;
                double d = 2.25;
                float sumF = f + 3.0f;
                double sumD = d + f;
                float negF = -0.0f;
                double remD = d % 1.0;
                """;
        String asm = compile(source, X86AssemblyGenerator.OutputMode.DEFAULT);

        assertTrue(asm.contains("global main"));
        assertTrue(asm.contains("extern printf"));
        assertTrue(asm.contains("extern fflush"));
        assertTrue(asm.contains("extern fmod"));
        assertTrue(asm.contains("extern fmodf"));
        assertTrue(asm.contains("section .rodata"));
        assertTrue(asm.contains("__f32_0: dd 0x3fc00000"));
        assertTrue(asm.contains("__f64_0: dq 0x4002000000000000"));
        assertTrue(asm.contains("v_f: resd 1"));
        assertTrue(asm.contains("v_d: resq 1"));
        assertTrue(asm.contains("movss "));
        assertTrue(asm.contains("addss "));
        assertTrue(asm.contains("movsd "));
        assertTrue(asm.contains("addsd "));
        assertTrue(asm.contains("cvtss2sd "));
        assertTrue(asm.contains("xorps "));
        assertTrue(asm.contains("call fmod"));
        assertTrue(asm.contains("__print_f32:"));
        assertTrue(asm.contains("__print_f64:"));
        assertTrue(asm.contains("call fflush"));
        assertFalse(asm.contains("global _start"));
    }

    @Test
    void emitsJlsNarrowingGuardsAndRawBitsOutputMode() {
        String source = """
                double big = 1.0e20;
                float f = (float) big;
                int clampedInt = (int) big;
                long clampedLong = (long) (0.0 / 0.0);
                byte b = (byte) 300.9;
                char c = (char) -1.5;
                """;
        String asm = compile(source, X86AssemblyGenerator.OutputMode.RAW_BITS);

        assertTrue(asm.contains("cvtsd2ss "));
        assertTrue(asm.contains("cvttsd2si "));
        assertTrue(asm.contains("ucomisd "));
        assertTrue(asm.contains("jp .L_fp_to_int_nan_"));
        assertTrue(asm.contains("__fmt_str_f32_bits: db \"%s=0x%08x\", 10, 0"));
        assertTrue(asm.contains("__fmt_str_f64_bits: db \"%s=0x%016llx\", 10, 0"));
        assertFalse(asm.contains("__print_f32:"));
        assertFalse(asm.contains("__print_f64:"));
    }

    @Test
    void supportsDeepFloatingExpressionSpillingAndRemainderPreservation() {
        // Depth 16 forces XMM scratch register spilling while evaluating nested remainder calls.
        String expr = "a";
        for (int i = 1; i <= 15; i++) {
            expr = "a + (" + expr + " % 2.0)";
        }
        String source = "double a = 7.5;\ndouble r = " + expr + ";";
        String asm = compile(source, X86AssemblyGenerator.OutputMode.DEFAULT);

        assertTrue(asm.contains("sub rsp, 8"));
        assertTrue(asm.contains("and rsp, -16"));
        assertTrue(asm.contains("call fmod"));
    }

    @Test
    void validatesXmmAllocatorAndSpiSupportForFloatingTypes() {
        XmmRegisterAllocator xmms = new XmmRegisterAllocator();
        int total = xmms.availableCount();
        assertEquals(12, total);
        while (xmms.availableCount() > 0) {
            xmms.allocate();
        }
        assertThrows(AssemblyException.class, xmms::allocate);

        String spiOut = GENERATOR.emitAssembly(
                new rkcc.compiler.ast.FloatingPointLiteralNode(
                        "1.5",
                        new rkcc.compiler.diagnostics.SourceLocation(1, 1, 0)),
                FloatingPointType.DOUBLE,
                new AssemblyGenerationContext(X86AssemblyGenerator.TARGET_NAME, ".text", Map.of()));
        assertTrue(spiOut.contains("double"));
    }

    private static String compile(String source, X86AssemblyGenerator.OutputMode mode) {
        DiagnosticCollector diagnostics = new DiagnosticCollector();
        AstNode ast = PARSER.parse(LEXER.tokenizeToStream(source, diagnostics), diagnostics);
        SemanticNode semanticRoot = new rkcc.compiler.integration.AstSemanticAdapter().adapt(ast);
        SemanticAnalysisResult analysis = ANALYZER.analyze(semanticRoot, diagnostics);
        assertTrue(analysis.success(), () -> "Expected valid analysis, got: " + diagnostics.getDiagnostics());
        return GENERATOR.generate(semanticRoot, analysis, mode);
    }
}
