package rkcc.compiler.parser;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import rkcc.compiler.ast.AstFormatter;
import rkcc.compiler.ast.BooleanLiteralNode;
import rkcc.compiler.ast.CompilationUnit;
import rkcc.compiler.ast.VariableDeclarationNode;
import rkcc.compiler.core.TypeRegistry;
import rkcc.compiler.diagnostics.DiagnosticCollector;
import rkcc.compiler.lexer.Lexer;
import rkcc.compiler.lexer.ListTokenStream;
import rkcc.compiler.parser.Parser;
import rkcc.compiler.types.BooleanType;

class BooleanParserTest {
    @Test
    void parsesBooleanDeclarationsAndLiteralsWithLocations() {
        Lexer lexer = new Lexer();
        TypeRegistry registry = new TypeRegistry();
        registry.register(new BooleanTypeParser());
        Parser parser = new Parser(registry);

        CompilationUnit unit = parser.parse(
                new ListTokenStream(lexer.tokenize("boolean ready = true; boolean done = false;")),
                new DiagnosticCollector());

        assertEquals(2, unit.statements().size());
        VariableDeclarationNode ready =
                assertInstanceOf(VariableDeclarationNode.class, unit.statements().get(0));
        assertEquals("boolean", ready.typeName());
        BooleanLiteralNode readyValue =
                assertInstanceOf(BooleanLiteralNode.class, ready.initializer().orElseThrow());
        assertEquals("true", readyValue.lexeme());
        assertEquals(BooleanType.BOOLEAN, readyValue.typeDescriptor().orElseThrow());
        assertTrue(readyValue.location().isPresent());
        assertTrue(new AstFormatter().format(unit).contains("BooleanLiteral: true"));

        VariableDeclarationNode done =
                assertInstanceOf(VariableDeclarationNode.class, unit.statements().get(1));
        assertEquals("false",
                assertInstanceOf(BooleanLiteralNode.class, done.initializer().orElseThrow()).lexeme());
    }
}
