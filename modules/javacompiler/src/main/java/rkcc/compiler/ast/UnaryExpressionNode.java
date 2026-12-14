package rkcc.compiler.ast;

import java.util.Optional;
import rkcc.compiler.diagnostics.SourceLocation;
import rkcc.compiler.lexer.Token;
import rkcc.compiler.lexer.TokenType;

/**
 * A prefix unary arithmetic, bitwise, or logical expression.
 *
 * @param operator source token for the unary operator
 * @param operand operand expression
 * @param sourceLocation location of the unary operator
 */
public record UnaryExpressionNode(
        Token operator,
        Expression operand,
        SourceLocation sourceLocation) implements Expression {

    public UnaryExpressionNode {
        if (operator == null || !isUnaryOperator(operator.type())) {
            throw new IllegalArgumentException(
                    "operator must be unary plus, minus, bitwise complement, or logical not");
        }
        if (operand == null) {
            throw new IllegalArgumentException("operand must not be null");
        }
        if (sourceLocation == null) {
            throw new IllegalArgumentException("sourceLocation must not be null");
        }
    }

    @Override
    public String nodeKind() {
        return "UnaryExpression";
    }

    @Override
    public Optional<SourceLocation> location() {
        return Optional.of(sourceLocation);
    }

    private static boolean isUnaryOperator(TokenType type) {
        return type == TokenType.PLUS
                || type == TokenType.MINUS
                || type == TokenType.BITWISE_COMPLEMENT
                || type == TokenType.LOGICAL_NOT;
    }
}
