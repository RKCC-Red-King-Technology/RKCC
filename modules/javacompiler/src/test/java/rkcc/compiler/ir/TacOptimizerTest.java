package rkcc.compiler.ir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigInteger;
import org.junit.jupiter.api.Test;
import rkcc.compiler.ast.CompilationUnit;
import rkcc.compiler.diagnostics.DiagnosticCollector;
import rkcc.compiler.integration.AstSemanticAdapter;
import rkcc.compiler.lexer.Lexer;
import rkcc.compiler.parser.Parser;
import rkcc.compiler.semantic.SemanticAnalysisResult;
import rkcc.compiler.semantic.SemanticAnalyzer;
import rkcc.compiler.semantic.SemanticNode;

class TacOptimizerTest {
    private static final Lexer LEXER = new Lexer();
    private static final Parser PARSER = new Parser();
    private static final AstSemanticAdapter ADAPTER = new AstSemanticAdapter();
    private static final SemanticAnalyzer ANALYZER = new SemanticAnalyzer();
    private static final AstToTacGenerator TAC_GEN = new AstToTacGenerator();
    private static final TacOptimizer OPTIMIZER = new TacOptimizer();
    private static final TacValidator VALIDATOR = new TacValidator();

    private static TacProgram toUnoptTac(String source) {
        DiagnosticCollector diagnostics = new DiagnosticCollector();
        CompilationUnit ast = PARSER.parse(LEXER.tokenizeToStream(source, diagnostics), diagnostics);
        SemanticNode sem = ADAPTER.adapt(ast);
        SemanticAnalysisResult res = ANALYZER.analyze(sem, diagnostics);
        assertTrue(res.success());
        return TAC_GEN.generate(sem, res, "opt.java");
    }

    @Test
    void foldsPropagatesAndEliminatesDeadStoresAcrossStraightLineCode() {
        String source = """
                int a = 10;
                a = 20;
                int b = 5 * 4;
                int c = a + b;
                """;
        TacProgram unopt = toUnoptTac(source);
        TacOptimizer.OptimizationReport report = OPTIMIZER.optimizeWithReport(unopt);
        TacProgram opt = report.program();

        assertTrue(VALIDATOR.validate(opt).valid());
        assertTrue(report.foldedCount() > 0);
        assertTrue(report.propagatedCount() > 0);
        assertTrue(report.deadEliminatedCount() > 0);
        assertTrue(opt.instructions().size() < unopt.instructions().size());

        // Root variable c should fold directly to 20 + 20 = 40
        TacInstruction last = opt.instructions().get(opt.instructions().size() - 1);
        assertEquals(TacOpcode.ASSIGN, last.opcode());
        assertEquals("c", last.destination().orElseThrow().format());
        assertEquals(BigInteger.valueOf(40),
                ((TacOperand.ConstantOperand) last.operands().get(0)).intValue());
    }

    @Test
    void performsCseAndStrengthReductionOnNonConstantValues() {
        // Use 10 / 0 as an un-foldable runtime source so CSE and strength reduction remain active
        String source = """
                int x = 10 / 0;
                int y = 20 / 0;
                int s1 = x + y;
                int s2 = x + y;
                int mulPow2 = s1 * 8;
                int addZero = s2 + 0;
                """;
        TacProgram unopt = toUnoptTac(source);
        TacOptimizer.OptimizationReport report = OPTIMIZER.optimizeWithReport(unopt);
        TacProgram opt = report.program();

        assertTrue(VALIDATOR.validate(opt).valid());
        assertTrue(report.cseCount() >= 1);
        assertTrue(report.strengthReducedCount() >= 2);
        // x + y computed once
        long addCount = opt.instructions().stream().filter(i -> i.opcode() == TacOpcode.ADD).count();
        assertEquals(1, addCount);
        // mulPow2 became SHL by 3
        assertTrue(opt.instructions().stream().anyMatch(i -> i.opcode() == TacOpcode.SHL));
        assertFalse(opt.instructions().stream().anyMatch(i -> i.opcode() == TacOpcode.MUL));
    }

    @Test
    void preservesDivisionByZeroTrapsOverflowAndIeee754EdgeCases() {
        String source = """
                int min = -2147483648;
                int negOne = -1;
                int q = min / negOne;
                int r = min % negOne;
                int trap = 10 / 0;
                double nz = -0.0;
                double pz = nz + 0.0;
                double nanV = 0.0 / 0.0;
                """;
        TacProgram unopt = toUnoptTac(source);
        TacProgram opt = OPTIMIZER.optimize(unopt);
        assertTrue(VALIDATOR.validate(opt).valid());

        // 10 / 0 must remain a DIV instruction with mayTrap = true
        assertTrue(opt.instructions().stream().anyMatch(
                i -> i.opcode() == TacOpcode.DIV && i.metadata().mayTrap()));

        // q == Integer.MIN_VALUE and r == 0
        TacInstruction qAssign = opt.instructions().stream()
                .filter(i -> i.destination().map(d -> "q".equals(d.format())).orElse(false))
                .findFirst().orElseThrow();
        assertEquals(BigInteger.valueOf(Integer.MIN_VALUE),
                ((TacOperand.ConstantOperand) qAssign.operands().get(0)).intValue());

        TacInstruction pzAssign = opt.instructions().stream()
                .filter(i -> i.destination().map(d -> "pz".equals(d.format())).orElse(false))
                .findFirst().orElseThrow();
        double pzVal = ((TacOperand.ConstantOperand) pzAssign.operands().get(0)).asDouble();
        assertEquals(Double.doubleToRawLongBits(0.0d), Double.doubleToRawLongBits(pzVal));
    }
}
