package rkcc.compiler.semantic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigInteger;
import java.util.List;
import org.junit.jupiter.api.Test;
import rkcc.compiler.ast.CompilationUnit;
import rkcc.compiler.diagnostics.DiagnosticCollector;
import rkcc.compiler.integration.AstSemanticAdapter;
import rkcc.compiler.lexer.Lexer;
import rkcc.compiler.parser.Parser;
import rkcc.compiler.types.IntegerType;

class SemanticAstOptimizerTest {
    private static final Lexer LEXER = new Lexer();
    private static final Parser PARSER = new Parser();
    private static final AstSemanticAdapter ADAPTER = new AstSemanticAdapter();
    private static final SemanticAnalyzer ANALYZER = new SemanticAnalyzer();
    private static final SemanticAstOptimizer OPTIMIZER = new SemanticAstOptimizer();

    private static SemanticAstOptimizer.OptimizedProgram optimize(String source) {
        DiagnosticCollector diagnostics = new DiagnosticCollector();
        CompilationUnit unit = PARSER.parse(LEXER.tokenizeToStream(source, diagnostics), diagnostics);
        SemanticNode semNode = ADAPTER.adapt(unit);
        SemanticAnalysisResult res = ANALYZER.analyze(semNode, diagnostics);
        assertTrue(res.success(), () -> "Expected semantic success for:\n" + source);
        return OPTIMIZER.optimize(semNode, res.typedAst());
    }

    @Test
    void foldsAndPropagatesNonFinalVariablesAcrossStatements() {
        String source = """
                int a = 10;
                int b = a + 20;
                int c = b * 2 - 5;
                """;
        var opt = optimize(source);
        List<SemanticNode> stmts = opt.program().children();
        assertEquals(3, stmts.size());

        SemanticNode cInit = stmts.get(2).child(0);
        assertEquals(SemanticNode.Kind.INTEGER_LITERAL, cInit.kind());
        assertEquals(BigInteger.valueOf(55), opt.typedAst().constantOf(cInit.sourceNode()).orElseThrow());
    }

    @Test
    void invalidatesConstantPropagationWhenReassignedNonConstant() {
        // Using manual SemanticNode with unknown outer input via block / cast / non-const
        SemanticNode xDecl = SemanticNode.declaration(null, "x", "int", false,
                SemanticNode.integerLiteral(null, "5"));
        // Use a variable whose value is initialized from another non-constant? Wait:
        // In straight-line code without input, division by zero is non-constant!
        SemanticNode yDecl = SemanticNode.declaration(null, "y", "int", false,
                SemanticNode.binary(null, "/", SemanticNode.integerLiteral(null, "10"),
                        SemanticNode.integerLiteral(null, "0")));
        SemanticNode zDecl = SemanticNode.declaration(null, "z", "int", false,
                SemanticNode.binary(null, "+", SemanticNode.identifier(null, "y"),
                        SemanticNode.integerLiteral(null, "0")));
        SemanticNode program = SemanticNode.node(null, SemanticNode.Kind.PROGRAM, xDecl, yDecl, zDecl);

        SemanticAstOptimizer.OptimizedProgram opt = OPTIMIZER.optimize(program);
        // z = y + 0 must simplify to identifier y (or cast to int around y), NOT fold to a literal
        SemanticNode zInit = opt.program().children().get(2).child(0);
        assertEquals(SemanticNode.Kind.IDENTIFIER, zInit.kind());
        assertEquals("y", zInit.name());
    }

    @Test
    void appliesAlgebraicIdentitiesAndStrengthReduction() {
        SemanticNode a = SemanticNode.declaration(null, "a", "int", false,
                SemanticNode.binary(null, "/", SemanticNode.integerLiteral(null, "1"),
                        SemanticNode.integerLiteral(null, "0")));
        // b = a * 8 -> a << 3
        SemanticNode b = SemanticNode.declaration(null, "b", "int", false,
                SemanticNode.binary(null, "*", SemanticNode.identifier(null, "a"),
                        SemanticNode.integerLiteral(null, "8")));
        // c = b - b -> 0
        SemanticNode c = SemanticNode.declaration(null, "c", "int", false,
                SemanticNode.binary(null, "-", SemanticNode.identifier(null, "b"),
                        SemanticNode.identifier(null, "b")));
        // d = -(-a) -> a
        SemanticNode d = SemanticNode.declaration(null, "d", "int", false,
                SemanticNode.unary(null, "-", SemanticNode.unary(null, "-", SemanticNode.identifier(null, "a"))));
        // e = (a & -1) ^ 0 -> a
        SemanticNode e = SemanticNode.declaration(null, "e", "int", false,
                SemanticNode.binary(null, "^",
                        SemanticNode.binary(null, "&", SemanticNode.identifier(null, "a"),
                                SemanticNode.unary(null, "-", SemanticNode.integerLiteral(null, "1"))),
                        SemanticNode.integerLiteral(null, "0")));

        SemanticNode program = SemanticNode.node(null, SemanticNode.Kind.PROGRAM, a, b, c, d, e);
        var opt = OPTIMIZER.optimize(program);
        List<SemanticNode> stmts = opt.program().children();

        SemanticNode bInit = stmts.get(1).child(0);
        assertEquals(SemanticNode.Kind.BINARY_EXPRESSION, bInit.kind());
        assertEquals("<<", bInit.operator());
        assertEquals(BigInteger.valueOf(3),
                opt.typedAst().constantOf(bInit.child(1).sourceNode()).orElseThrow());

        SemanticNode cInit = stmts.get(2).child(0);
        assertEquals(SemanticNode.Kind.INTEGER_LITERAL, cInit.kind());
        assertEquals(BigInteger.ZERO, opt.typedAst().constantOf(cInit.sourceNode()).orElseThrow());

        SemanticNode dInit = stmts.get(3).child(0);
        assertEquals(SemanticNode.Kind.IDENTIFIER, dInit.kind());
        assertEquals("a", dInit.name());

        SemanticNode eInit = stmts.get(4).child(0);
        assertEquals(SemanticNode.Kind.IDENTIFIER, eInit.kind());
        assertEquals("a", eInit.name());
    }

    @Test
    void preservesIeee754EdgeCasesAndDivisionByZeroTraps() {
        String source = """
                double negZero = -0.0;
                double plusZero = negZero + 0.0;
                double nanVal = 0.0 / 0.0;
                double timesZero = nanVal * 0.0;
                int trap = 10 / 0;
                """;
        var opt = optimize(source);
        List<SemanticNode> stmts = opt.program().children();

        double plusZeroBits = opt.typedAst()
                .floatingConstantOf(stmts.get(1).child(0).sourceNode())
                .orElseThrow();
        assertEquals(Double.doubleToRawLongBits(0.0d), Double.doubleToRawLongBits(plusZeroBits));

        double timesZeroVal = opt.typedAst()
                .floatingConstantOf(stmts.get(3).child(0).sourceNode())
                .orElseThrow();
        assertTrue(Double.isNaN(timesZeroVal));

        // 10 / 0 must remain a binary expression so runtime __div_zero executes
        SemanticNode trapInit = stmts.get(4).child(0);
        assertEquals(SemanticNode.Kind.BINARY_EXPRESSION, trapInit.kind());
        assertEquals("/", trapInit.operator());
    }

    @Test
    void eliminatesDeadBlockLocalsAndOverwrittenRootStoresWhilePreservingRootDecls() {
        SemanticNode deadExpr = SemanticNode.node(null, SemanticNode.Kind.EXPRESSION_STATEMENT,
                SemanticNode.binary(null, "+", SemanticNode.integerLiteral(null, "1"),
                        SemanticNode.integerLiteral(null, "2")));
        SemanticNode rootA = SemanticNode.declaration(null, "a", "int", false,
                SemanticNode.integerLiteral(null, "1"));
        SemanticNode deadBlock = SemanticNode.node(null, SemanticNode.Kind.BLOCK,
                SemanticNode.declaration(null, "tmp", "int", false,
                        SemanticNode.binary(null, "+", SemanticNode.identifier(null, "a"),
                                SemanticNode.integerLiteral(null, "10"))));
        SemanticNode overwriteA = SemanticNode.assignment(null, "a",
                SemanticNode.integerLiteral(null, "99"));

        SemanticNode program = SemanticNode.node(null, SemanticNode.Kind.PROGRAM,
                deadExpr, rootA, deadBlock, overwriteA);
        var opt = OPTIMIZER.optimize(program);
        List<SemanticNode> stmts = opt.program().children();

        // deadExpr and deadBlock are eliminated; rootA has dead initializer stripped; overwriteA kept
        assertEquals(2, stmts.size());
        assertEquals(SemanticNode.Kind.VARIABLE_DECLARATION, stmts.get(0).kind());
        assertEquals("a", stmts.get(0).name());
        assertTrue(stmts.get(0).children().isEmpty());
        assertEquals(SemanticNode.Kind.ASSIGNMENT, stmts.get(1).kind());
        assertEquals("a", stmts.get(1).name());
        assertFalse(opt.typedAst().typeOf(stmts.get(1).child(0).sourceNode())
                .map(t -> t != IntegerType.INT).orElse(false));
    }
}
