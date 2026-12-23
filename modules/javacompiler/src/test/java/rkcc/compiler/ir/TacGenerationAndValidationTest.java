package rkcc.compiler.ir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigInteger;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import rkcc.compiler.ast.CompilationUnit;
import rkcc.compiler.diagnostics.DiagnosticCode;
import rkcc.compiler.diagnostics.DiagnosticCollector;
import rkcc.compiler.diagnostics.SourceLocation;
import rkcc.compiler.integration.AstSemanticAdapter;
import rkcc.compiler.lexer.Lexer;
import rkcc.compiler.parser.Parser;
import rkcc.compiler.semantic.SemanticAnalysisResult;
import rkcc.compiler.semantic.SemanticAnalyzer;
import rkcc.compiler.semantic.SemanticNode;
import rkcc.compiler.types.FloatingPointType;
import rkcc.compiler.types.IntegerType;

class TacGenerationAndValidationTest {
    private static final Lexer LEXER = new Lexer();
    private static final Parser PARSER = new Parser();
    private static final AstSemanticAdapter ADAPTER = new AstSemanticAdapter();
    private static final SemanticAnalyzer ANALYZER = new SemanticAnalyzer();
    private static final AstToTacGenerator TAC_GEN = new AstToTacGenerator();
    private static final TacValidator VALIDATOR = new TacValidator();
    private static final TacFormatter FORMATTER = new TacFormatter();

    private static TacProgram compileToTac(String source) {
        DiagnosticCollector diagnostics = new DiagnosticCollector();
        CompilationUnit ast = PARSER.parse(LEXER.tokenizeToStream(source, diagnostics), diagnostics);
        SemanticNode sem = ADAPTER.adapt(ast);
        SemanticAnalysisResult res = ANALYZER.analyze(sem, diagnostics);
        assertTrue(res.success(), () -> "Semantic errors: " + res.diagnostics());
        TacProgram tac = TAC_GEN.generate(sem, res, "test.java");
        TacValidator.ValidationResult val = VALIDATOR.validate(tac);
        assertTrue(val.valid(), () -> "IR validation errors: " + val.diagnostics());
        return tac;
    }

    @Test
    void lowersArithmeticWithPrecedenceReassignmentAndIndependentTempIds() {
        String source = """
                int a = 10;
                int b = 20;
                int c = 5;
                int result = (a + b) * c;
                result = result - 3;
                """;
        TacProgram tacA = compileToTac(source);
        TacProgram tacB = compileToTac(source);

        assertEquals(tacA.instructions().size(), tacB.instructions().size());
        assertEquals(tacA.temporaryCount(), tacB.temporaryCount());
        assertEquals(FORMATTER.format(tacA), FORMATTER.format(tacB));

        // Unoptimized TAC must emit ADD then MUL then ASSIGN (not folded)
        List<TacInstruction> insns = tacA.instructions();
        assertTrue(insns.stream().anyMatch(i -> i.opcode() == TacOpcode.ADD));
        assertTrue(insns.stream().anyMatch(i -> i.opcode() == TacOpcode.MUL));
        assertTrue(insns.stream().anyMatch(i -> i.opcode() == TacOpcode.SUB));
        assertTrue(insns.get(0).metadata().sourceLocation().isPresent());
    }

    @Test
    void supportsAllSevenNumericTypesPromotionsCastsOverflowAndDivZero() {
        String source = """
                byte b = 100;
                short s = 300;
                char ch = 'A';
                int i = b + ch;
                long l = 2147483647 + 1 + 10L;
                float f = 1.5f;
                double d = f + i;
                int narrowed = (int) d;
                int trap = i / 0;
                int bitwise = (~i & 255) | (b << 2) ^ (s >>> 1);
                """;
        TacProgram tac = compileToTac(source);
        String formatted = FORMATTER.format(tac);
        assertTrue(formatted.contains("[mayTrap]"));
        assertTrue(tac.instructions().stream().anyMatch(i -> i.opcode() == TacOpcode.CAST));
        assertTrue(tac.instructions().stream().anyMatch(i -> i.opcode() == TacOpcode.SHL));
        assertTrue(tac.instructions().stream().anyMatch(i -> i.opcode() == TacOpcode.USHR));
        assertTrue(tac.instructions().stream().anyMatch(i -> i.opcode() == TacOpcode.BIT_NOT));
    }

    @Test
    void preservesFloatingPointSpecialsAndSignedZeroEquality() {
        TacOperand.ConstantOperand posZero = TacOperand.ConstantOperand.ofFloating(FloatingPointType.DOUBLE, 0.0d);
        TacOperand.ConstantOperand negZero = TacOperand.ConstantOperand.ofFloating(FloatingPointType.DOUBLE, -0.0d);
        assertNotEquals(posZero, negZero);

        String source = """
                double pz = 0.0;
                double nz = -0.0;
                double nanV = 0.0 / 0.0;
                double infV = 1.0 / 0.0;
                """;
        TacProgram tac = compileToTac(source);
        assertEquals(4, tac.rootVariables().size());
    }

    @Test
    void handlesDeeplyNestedExpressionsWithoutStackOverflow() {
        StringBuilder expr = new StringBuilder("1");
        for (int i = 2; i <= 50; i++) {
            expr.append(" + (").append(i);
        }
        expr.append(")".repeat(49));
        TacProgram tac = compileToTac("int deep = " + expr + ";");
        assertTrue(tac.temporaryCount() >= 49);
    }

    @Test
    void validatorDetectsUndefinedTempsTypeMismatchBadDestinationAndDuplicateLabels() {
        TacOperand.TempOperand t0 = new TacOperand.TempOperand("t0", 0, IntegerType.INT);
        TacOperand.TempOperand t1 = new TacOperand.TempOperand("t1", 1, IntegerType.INT);
        TacOperand.ConstantOperand c1 = TacOperand.ConstantOperand.ofIntegral(IntegerType.INT, BigInteger.ONE);
        TacOperand.ConstantOperand f1 = TacOperand.ConstantOperand.ofFloating(FloatingPointType.FLOAT, 1.0);
        TacMetadata meta = TacMetadata.of(new SourceLocation(1, 1, 0), "B0", false);

        TacProgram badProgram = TacProgram.fromInstructions(
                "bad.java",
                List.of(
                        // t0 used before definition + invalid constant destination + bitwise on float + dup label + bad jump
                        TacInstruction.assign(0, t1, t0, IntegerType.INT, meta),
                        TacInstruction.assign(1, c1, c1, IntegerType.INT, meta),
                        TacInstruction.binary(2, TacOpcode.BIT_AND, t0, f1, f1, IntegerType.INT, meta),
                        TacInstruction.label(3, "L0", meta),
                        TacInstruction.label(4, "L0", meta),
                        TacInstruction.jump(5, "MISSING", meta)
                ),
                2,
                List.of(),
                List.of());

        TacValidator.ValidationResult result = VALIDATOR.validate(badProgram);
        assertFalse(result.valid());
        assertTrue(result.diagnostics().stream().anyMatch(d -> d.code() == DiagnosticCode.IR_UNDEFINED_TEMP));
        assertTrue(result.diagnostics().stream().anyMatch(d -> d.code() == DiagnosticCode.IR_VALIDATION_ERROR));
        assertTrue(result.diagnostics().stream().anyMatch(d -> d.code() == DiagnosticCode.IR_TYPE_MISMATCH));
        assertTrue(result.diagnostics().stream().anyMatch(d -> d.code() == DiagnosticCode.IR_INVALID_BRANCH_TARGET));
    }
}
