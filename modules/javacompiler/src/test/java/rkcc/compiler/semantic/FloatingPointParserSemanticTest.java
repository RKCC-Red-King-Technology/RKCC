package rkcc.compiler.semantic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import rkcc.compiler.ast.AstFormatter;
import rkcc.compiler.ast.CompilationUnit;
import rkcc.compiler.ast.VariableDeclarationNode;
import rkcc.compiler.core.TypeRegistry;
import rkcc.compiler.diagnostics.DiagnosticCode;
import rkcc.compiler.diagnostics.DiagnosticCollector;
import rkcc.compiler.integration.AstSemanticAdapter;
import rkcc.compiler.lexer.Lexer;
import rkcc.compiler.parser.FloatingPointTypeParser;
import rkcc.compiler.parser.IntegralTypeParser;
import rkcc.compiler.parser.Parser;
import rkcc.compiler.types.FloatingPointType;
import rkcc.compiler.types.IntegerType;

/**
 * Verifies {@link FloatingPointTypeParser}, cast parsing, AST formatting,
 * semantic promotion, assignment rules, and rejection of bitwise/shift
 * operators on {@code float} and {@code double}.
 */
class FloatingPointParserSemanticTest {

    private final Lexer lexer = new Lexer();
    private final TypeRegistry registry = createRegistry();
    private final Parser parser = new Parser(registry);
    private final AstFormatter formatter = new AstFormatter();
    private final SemanticAnalyzer analyzer = new SemanticAnalyzer();
    private final AstSemanticAdapter adapter = new AstSemanticAdapter();

    private static TypeRegistry createRegistry() {
        TypeRegistry reg = new TypeRegistry();
        reg.register(new IntegralTypeParser());
        reg.register(new FloatingPointTypeParser());
        return reg;
    }

    @Test
    void parsesAndAnalyzesFloatDoubleDeclarationsCastsAndMixedPromotions() {
        String source = """
                float a = 10.5f;
                double b = 20.75;
                float emptyF;
                double fromInt = 10;
                double fromFloat = a;
                int n = 5;
                double integerDiv = n / 2;
                double floatDiv = n / 2.0;
                int truncated = (int) -20.9;
                byte narrowB = (byte) 130.5;
                char narrowC = (char) 65.9;
                """;
        DiagnosticCollector diagnostics = new DiagnosticCollector();
        CompilationUnit unit = parser.parse(lexer.tokenizeToStream(source, diagnostics), diagnostics);
        assertEquals(11, unit.statements().size());

        String formatted = formatter.format(unit);
        assertTrue(formatted.contains("FloatingPointLiteral: 10.5f"));
        assertTrue(formatted.contains("CastExpression: (byte)"));

        SemanticAnalysisResult result = analyzer.analyze(unit, adapter, diagnostics);
        assertTrue(result.success(), diagnostics.getDiagnostics().toString());
        assertEquals(FloatingPointType.FLOAT, result.visibleSymbols().get("a").type());
        assertEquals(FloatingPointType.DOUBLE, result.visibleSymbols().get("b").type());
        assertEquals(IntegerType.CHAR, result.visibleSymbols().get("narrowC").type());

        var typed = result.typedAst();
        var initIntDiv = ((VariableDeclarationNode) unit.statements().get(6)).initializer().orElseThrow();
        var initFloatDiv = ((VariableDeclarationNode) unit.statements().get(7)).initializer().orElseThrow();
        var initTrunc = ((VariableDeclarationNode) unit.statements().get(8)).initializer().orElseThrow();
        assertEquals(IntegerType.INT, typed.typeOf(initIntDiv).orElseThrow());
        assertEquals(FloatingPointType.DOUBLE, typed.typeOf(initFloatDiv).orElseThrow());
        assertEquals(-20, typed.constantOf(initTrunc).orElseThrow().intValue());
    }

    @Test
    void rejectsImplicitNarrowingBitwiseAndShiftOperatorsOnFloatingPoint() {
        String[] invalidPrograms = {
                "float a = 10.5;",
                "int b = 10.5f;",
                "long c = 20.5;",
                "float a = 5.0f & 2.0f;",
                "double b = 10.0 << 2;",
                "double b = 10.0 >> 1;",
                "double b = 10.0 >>> 1;",
                "float c = ~5.0f;",
                "int i = 2; double d = 1.0 | i;"
        };
        for (String src : invalidPrograms) {
            DiagnosticCollector diag = new DiagnosticCollector();
            CompilationUnit unit = parser.parse(lexer.tokenizeToStream(src, diag), diag);
            SemanticAnalysisResult res = analyzer.analyze(unit, adapter, diag);
            assertFalse(res.success(), () -> "Expected semantic failure for: " + src);
        }
    }

    @Test
    void floatingDivisionByZeroProducesInfiniteOrNanWithoutIntegerDivZeroWarning() {
        String source = """
                double a = 1.0 / 0.0;
                double b = -1.0 / 0.0;
                double c = 0.0 / 0.0;
                double d = -0.0;
                """;
        DiagnosticCollector diag = new DiagnosticCollector();
        CompilationUnit unit = parser.parse(lexer.tokenizeToStream(source, diag), diag);
        SemanticAnalysisResult res = analyzer.analyze(unit, adapter, diag);
        assertTrue(res.success(), diag.getDiagnostics().toString());
        assertFalse(diag.hasWarnings(), "Floating-point / 0.0 must not emit integer SEM009 warning");

        var typed = res.typedAst();
        double valA = typed.floatingConstantOf(((VariableDeclarationNode) unit.statements().get(0)).initializer().orElseThrow()).orElseThrow();
        double valB = typed.floatingConstantOf(((VariableDeclarationNode) unit.statements().get(1)).initializer().orElseThrow()).orElseThrow();
        double valC = typed.floatingConstantOf(((VariableDeclarationNode) unit.statements().get(2)).initializer().orElseThrow()).orElseThrow();
        double valD = typed.floatingConstantOf(((VariableDeclarationNode) unit.statements().get(3)).initializer().orElseThrow()).orElseThrow();
        assertTrue(Double.isInfinite(valA) && valA > 0);
        assertTrue(Double.isInfinite(valB) && valB < 0);
        assertTrue(Double.isNaN(valC));
        assertEquals(Double.doubleToRawLongBits(-0.0), Double.doubleToRawLongBits(valD));
        assertFalse(diag.getDiagnostics().stream().anyMatch(d -> d.code() == DiagnosticCode.SEM_CONSTANT_DIVISION_BY_ZERO));
    }
}
