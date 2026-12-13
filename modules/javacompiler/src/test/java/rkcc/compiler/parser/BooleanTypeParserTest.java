package rkcc.compiler.parser;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import rkcc.compiler.core.TypeRegistry;
import rkcc.compiler.lexer.Lexer;
import rkcc.compiler.types.BooleanType;

class BooleanTypeParserTest {
    @Test
    void registersAndParsesBooleanKeyword() {
        BooleanTypeParser parser = new BooleanTypeParser();
        TypeRegistry registry = new TypeRegistry();
        registry.register(parser);

        var type = registry.resolve("boolean").orElseThrow().parse(
                new Lexer().tokenizeToStream("boolean"));
        assertEquals(BooleanType.BOOLEAN, type.typeDescriptor().orElseThrow());
        assertTrue(registry.resolve("int").isEmpty());
    }
}
