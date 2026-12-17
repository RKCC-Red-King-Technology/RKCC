package rkcc.compiler.parser;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import org.junit.jupiter.api.Test;
import rkcc.compiler.ast.AstFormatter;
import rkcc.compiler.ast.CompilationUnit;
import rkcc.compiler.diagnostics.CompilerException;
import rkcc.compiler.diagnostics.DiagnosticCollector;
import rkcc.compiler.diagnostics.DiagnosticFormatter;
import rkcc.compiler.lexer.Lexer;

class ParserOutputTest {

    private final Lexer lexer = new Lexer();
    private final Parser parser = new Parser();
    private final AstFormatter astFormatter = new AstFormatter();

    @Test
    void formatsArithmeticTreesWithTheParsedPrecedence() {
        assertEquals(
                String.join("\n",
                        "CompilationUnit",
                        "  VariableDeclaration",
                        "    Type: int",
                        "    Name: a",
                        "    Initializer:",
                        "      BinaryExpression: +",
                        "        IntegerLiteral: 10",
                        "        BinaryExpression: *",
                        "          IntegerLiteral: 20",
                        "          IntegerLiteral: 3"),
                format("int a = 10 + 20 * 3;"));

        assertEquals(
                String.join("\n",
                        "CompilationUnit",
                        "  VariableDeclaration",
                        "    Type: int",
                        "    Name: a",
                        "    Initializer:",
                        "      BinaryExpression: *",
                        "        BinaryExpression: +",
                        "          IntegerLiteral: 10",
                        "          IntegerLiteral: 20",
                        "        IntegerLiteral: 3"),
                format("int a = (10 + 20) * 3;"));
    }

    @Test
    void syntaxErrorsKeepTheExistingFormattedDiagnostic() {
        String source = "int a = 10 +;";
        DiagnosticCollector diagnostics = new DiagnosticCollector();
        CompilerException error = assertThrows(
                CompilerException.class,
                () -> parser.parse(lexer.tokenizeToStream(source, diagnostics), diagnostics));

        assertEquals(List.of(error.getDiagnostic()), diagnostics.getDiagnostics());
        assertEquals(
                "ERROR [SYN004] (Syntax Analysis) at line 1, column 13\n"
                        + "Expected an integer literal, variable name, unary operator, or '('; "
                        + "found SEMICOLON ';' at 1:13\n"
                        + "Detail: Replace the unexpected token with a valid expression, or remove it if it is extra.\n\n"
                        + "int a = 10 +;\n"
                        + "            ^",
                new DiagnosticFormatter().format(diagnostics.getDiagnostics().get(0), source));
    }

    private String format(String source) {
        DiagnosticCollector diagnostics = new DiagnosticCollector();
        CompilationUnit compilationUnit = parser.parse(
                lexer.tokenizeToStream(source, diagnostics), diagnostics);
        return astFormatter.format(compilationUnit);
    }
}
