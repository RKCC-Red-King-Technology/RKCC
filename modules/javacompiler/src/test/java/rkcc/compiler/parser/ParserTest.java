package rkcc.compiler.parser;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;
import rkcc.compiler.ast.AssignmentNode;
import rkcc.compiler.ast.BinaryExpressionNode;
import rkcc.compiler.ast.CompilationUnit;
import rkcc.compiler.ast.IntegerLiteralNode;
import rkcc.compiler.ast.UnaryExpressionNode;
import rkcc.compiler.ast.VariableDeclarationNode;
import rkcc.compiler.ast.VariableReferenceNode;
import rkcc.compiler.diagnostics.CompilerException;
import rkcc.compiler.diagnostics.DiagnosticCode;
import rkcc.compiler.diagnostics.DiagnosticCollector;
import rkcc.compiler.diagnostics.SourceLocation;
import rkcc.compiler.lexer.Lexer;
import rkcc.compiler.lexer.TokenType;

class ParserTest {

    private final Lexer lexer = new Lexer();
    private final Parser parser = new Parser();

    @Test
    void parsesInitializedAndUninitializedIntDeclarations() {
        CompilationUnit unit = parse("int a = 10; int b;");

        assertEquals(2, unit.statements().size());
        VariableDeclarationNode initialized = assertInstanceOf(
                VariableDeclarationNode.class, unit.statements().get(0));
        assertEquals("int", initialized.typeName());
        assertEquals("a", initialized.name());
        assertEquals("10", assertInstanceOf(IntegerLiteralNode.class,
                initialized.initializer().orElseThrow()).lexeme());

        VariableDeclarationNode uninitialized = assertInstanceOf(
                VariableDeclarationNode.class, unit.statements().get(1));
        assertTrue(uninitialized.initializer().isEmpty());
    }

    @Test
    void parsesArithmeticPrecedenceAndLeftAssociativity() {
        CompilationUnit unit = parse("int a = 10 + 20 * 3;");
        BinaryExpressionNode addition = assertInstanceOf(
                BinaryExpressionNode.class,
                ((VariableDeclarationNode) unit.statements().get(0)).initializer().orElseThrow());

        assertEquals(TokenType.PLUS, addition.operator().type());
        assertEquals(TokenType.STAR,
                assertInstanceOf(BinaryExpressionNode.class, addition.right()).operator().type());

        CompilationUnit leftAssociative = parse("int a = 10 - 5 - 2;");
        BinaryExpressionNode outer = assertInstanceOf(
                BinaryExpressionNode.class,
                ((VariableDeclarationNode) leftAssociative.statements().get(0)).initializer().orElseThrow());
        assertEquals(TokenType.MINUS, outer.operator().type());
        assertInstanceOf(BinaryExpressionNode.class, outer.left());
        assertInstanceOf(IntegerLiteralNode.class, outer.right());

        BinaryExpressionNode remainder = assertInstanceOf(
                BinaryExpressionNode.class,
                ((VariableDeclarationNode) parse("int a = 24 / 3 % 2;").statements().get(0))
                        .initializer().orElseThrow());
        assertEquals(TokenType.PERCENT, remainder.operator().type());
        assertEquals(TokenType.SLASH,
                assertInstanceOf(BinaryExpressionNode.class, remainder.left()).operator().type());
    }

    @Test
    void parsesParenthesesAndUnaryOperators() {
        CompilationUnit parenthesized = parse("int a = (10 + 20) * 3;");
        BinaryExpressionNode multiplication = assertInstanceOf(
                BinaryExpressionNode.class,
                ((VariableDeclarationNode) parenthesized.statements().get(0)).initializer().orElseThrow());
        assertEquals(TokenType.STAR, multiplication.operator().type());
        assertEquals(TokenType.PLUS,
                assertInstanceOf(BinaryExpressionNode.class, multiplication.left()).operator().type());

        CompilationUnit unary = parse("int a = ~-+10;");
        UnaryExpressionNode complement = assertInstanceOf(
                UnaryExpressionNode.class,
                ((VariableDeclarationNode) unary.statements().get(0)).initializer().orElseThrow());
        assertEquals(TokenType.BITWISE_COMPLEMENT, complement.operator().type());
        UnaryExpressionNode minus = assertInstanceOf(UnaryExpressionNode.class, complement.operand());
        assertEquals(TokenType.MINUS, minus.operator().type());
        assertEquals(TokenType.PLUS,
                assertInstanceOf(UnaryExpressionNode.class, minus.operand()).operator().type());
    }

    @Test
    void parsesBitwiseShiftPrecedenceAndAssociativity() {
        CompilationUnit unit = parse("int a = 10 | 3 ^ 1 & 2 << 1 + 1;");
        BinaryExpressionNode or = assertInstanceOf(
                BinaryExpressionNode.class,
                ((VariableDeclarationNode) unit.statements().get(0)).initializer().orElseThrow());
        assertEquals(TokenType.BITWISE_OR, or.operator().type());

        BinaryExpressionNode xor = assertInstanceOf(BinaryExpressionNode.class, or.right());
        assertEquals(TokenType.BITWISE_XOR, xor.operator().type());
        BinaryExpressionNode and = assertInstanceOf(BinaryExpressionNode.class, xor.right());
        assertEquals(TokenType.BITWISE_AND, and.operator().type());
        BinaryExpressionNode shift = assertInstanceOf(BinaryExpressionNode.class, and.right());
        assertEquals(TokenType.LEFT_SHIFT, shift.operator().type());
        assertInstanceOf(BinaryExpressionNode.class, shift.right());

        BinaryExpressionNode chainedShift = assertInstanceOf(
                BinaryExpressionNode.class,
                ((VariableDeclarationNode) parse("int a = 1 << 2 >> 3;").statements().get(0))
                        .initializer().orElseThrow());
        assertEquals(TokenType.RIGHT_SHIFT, chainedShift.operator().type());
        assertInstanceOf(BinaryExpressionNode.class, chainedShift.left());

        BinaryExpressionNode unsignedShift = assertInstanceOf(
                BinaryExpressionNode.class,
                ((VariableDeclarationNode) parse("int a = 8 >>> 1;").statements().get(0))
                        .initializer().orElseThrow());
        assertEquals(TokenType.UNSIGNED_RIGHT_SHIFT, unsignedShift.operator().type());
    }

    @Test
    void parsesAssignmentsVariableReferencesAndFullExamples() {
        CompilationUnit unit = parse(
                "int a = 10; int b = 10 + 20 * 3; int c = (10 + 20) * 3;"
                        + "a = a + 5; a = -10; a = 10 & 3; a = 10 | 3; a = 10 ^ 3;"
                        + "a = 10 << 2; a = 10 >> 2;");

        assertEquals(10, unit.statements().size());
        AssignmentNode assignment = assertInstanceOf(AssignmentNode.class, unit.statements().get(3));
        assertEquals("a", assignment.variableName());
        BinaryExpressionNode addition = assertInstanceOf(BinaryExpressionNode.class, assignment.value());
        assertInstanceOf(VariableReferenceNode.class, addition.left());
        assertEquals("5", assertInstanceOf(IntegerLiteralNode.class, addition.right()).lexeme());
    }

    @Test
    void preservesSourceLocationsAndLeavesTypesForSemanticAnalysis() {
        CompilationUnit unit = parse("int a = 10;");
        VariableDeclarationNode declaration = (VariableDeclarationNode) unit.statements().get(0);

        assertEquals(SourceLocation.START, unit.location().orElseThrow());
        assertEquals(SourceLocation.START, declaration.location().orElseThrow());
        assertTrue(declaration.typeDescriptor().isEmpty());
        assertEquals(new SourceLocation(1, 9, 8),
                declaration.initializer().orElseThrow().location().orElseThrow());
    }

    @Test
    void parsesEmptyInputAsAnEmptyCompilationUnit() {
        CompilationUnit unit = parse("");

        assertTrue(unit.statements().isEmpty());
        assertEquals(SourceLocation.START, unit.location().orElseThrow());
    }

    @Test
    void reportsMissingSemicolonWithLocation() {
        DiagnosticCollector diagnostics = new DiagnosticCollector();
        CompilerException error = assertThrows(
                CompilerException.class,
                () -> parser.parse(lexer.tokenizeToStream("int a = 10"), diagnostics));

        assertEquals(DiagnosticCode.SYN_EXPECTED_TOKEN_MISSING, error.getCode());
        assertEquals(new SourceLocation(1, 11, 10), error.getSourceLocation().orElseThrow());
        assertEquals(List.of(error.getDiagnostic()), diagnostics.getDiagnostics());
        assertTrue(error.getMessage().contains("Expected ';' after variable declaration"));
    }

    @Test
    void reportsInvalidExpressionsAndMissingClosingParenthesis() {
        DiagnosticCollector expressionDiagnostics = new DiagnosticCollector();
        CompilerException expressionError = assertThrows(
                CompilerException.class,
                () -> parser.parse(lexer.tokenizeToStream("int a = 10 +;"), expressionDiagnostics));
        assertEquals(DiagnosticCode.SYN_INVALID_EXPRESSION, expressionError.getCode());
        assertEquals(1, expressionDiagnostics.size());
        assertTrue(expressionError.getMessage().contains("Expected an integer literal"));

        DiagnosticCollector parenthesisDiagnostics = new DiagnosticCollector();
        CompilerException parenthesisError = assertThrows(
                CompilerException.class,
                () -> parser.parse(lexer.tokenizeToStream("int a = (10 + 2;"), parenthesisDiagnostics));
        assertEquals(DiagnosticCode.SYN_EXPECTED_TOKEN_MISSING, parenthesisError.getCode());
        assertTrue(parenthesisError.getMessage().contains("Expected ')'"));
        assertEquals(1, parenthesisDiagnostics.size());

        DiagnosticCollector eofDiagnostics = new DiagnosticCollector();
        CompilerException eofError = assertThrows(
                CompilerException.class,
                () -> parser.parse(lexer.tokenizeToStream("int a = 10 +"), eofDiagnostics));
        assertEquals(DiagnosticCode.SYN_UNEXPECTED_END_OF_INPUT, eofError.getCode());
        assertEquals(1, eofDiagnostics.size());
    }

    @Test
    void rejectsUnsupportedStatementsAndNonIntegerLiterals() {
        DiagnosticCollector statementDiagnostics = new DiagnosticCollector();
        CompilerException statementError = assertThrows(
                CompilerException.class,
                () -> parser.parse(lexer.tokenizeToStream("a + 1;"), statementDiagnostics));
        assertEquals(DiagnosticCode.SYN_UNEXPECTED_TOKEN, statementError.getCode());

        DiagnosticCollector literalDiagnostics = new DiagnosticCollector();
        CompilerException literalError = assertThrows(
                CompilerException.class,
                () -> parser.parse(lexer.tokenizeToStream("int a = \"text\";"), literalDiagnostics));
        assertEquals(DiagnosticCode.SYN_INVALID_EXPRESSION, literalError.getCode());
    }

    private CompilationUnit parse(String source) {
        return parser.parse(lexer.tokenizeToStream(source), new DiagnosticCollector());
    }
}
