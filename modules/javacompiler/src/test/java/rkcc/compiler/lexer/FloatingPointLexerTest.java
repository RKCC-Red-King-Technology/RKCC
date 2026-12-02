package rkcc.compiler.lexer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Tests valid and malformed decimal and hexadecimal floating-point literal tokenization.
 */
class FloatingPointLexerTest {

    private final Lexer lexer = new Lexer();

    @Test
    void tokenizesAllValidJavaDecimalAndHexFloatingPointLiterals() {
        String[] validLiterals = {
                "10.5f", "10.5F", "10.5", "10.5d", "10.5D",
                "0.0", "0.0f", ".5", "5.", "1e3", "1E3",
                "1.25e-4", "2.5E+6", "1_000.25", "1.25e3f",
                "0x1.0p3", "0x1.8p2f", "0x.8p0", "0x1.p-1", "0x1p0", "0xA_B.C_Dp+2D"
        };

        for (String literal : validLiterals) {
            List<Token> tokens = lexer.tokenize(literal);
            assertEquals(2, tokens.size(), () -> "Expected literal + EOF for " + literal);
            assertEquals(TokenType.FLOATING_POINT_LITERAL, tokens.get(0).type(), literal);
            assertEquals(literal, tokens.get(0).lexeme());
        }
    }

    @Test
    void rejectsMalformedDecimalAndHexFloatingPointLiterals() {
        String[] invalidLiterals = {
                "1.2.3",
                "1e",
                "1e+",
                "1._5",
                "1e_3",
                "1.0_f",
                "0x1.0",
                "0x1p",
                "0x1p+",
                "0x.p2",
                "0x1._0p2",
                "0x1.0_p2",
                "0x1p_2",
                "0x1.0p2_f",
                "1.0.2",
                "1.5fd"
        };

        for (String bad : invalidLiterals) {
            assertThrows(LexicalException.class, () -> lexer.tokenize(bad),
                    () -> "Expected lexical failure for " + bad);
        }
    }

    @Test
    void preservesUnaryOperatorsAndFloatDoubleKeywords() {
        List<Token> tokens = lexer.tokenize("float x = -1.5f; double y = +0x1.0p3;");
        assertEquals(TokenType.FLOAT, tokens.get(0).type());
        assertEquals(TokenType.MINUS, tokens.get(3).type());
        assertEquals(TokenType.FLOATING_POINT_LITERAL, tokens.get(4).type());
        assertEquals(TokenType.DOUBLE, tokens.get(6).type());
        assertEquals(TokenType.PLUS, tokens.get(9).type());
        assertEquals(TokenType.FLOATING_POINT_LITERAL, tokens.get(10).type());
    }
}
