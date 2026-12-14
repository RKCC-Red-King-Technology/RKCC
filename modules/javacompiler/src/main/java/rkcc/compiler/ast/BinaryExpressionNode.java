package rkcc.compiler.ast;

import java.util.Optional;
import rkcc.compiler.diagnostics.SourceLocation;
import rkcc.compiler.lexer.Token;
import rkcc.compiler.lexer.TokenType;

/**
 * A binary arithmetic, bitwise, shift, comparison, or logical expression.
 *
 * @param left left operand
 * @param operator source token for the operator
 * @param right right operand
 * @param sourceLocation location at the start of the expression
 */
public record BinaryExpressionNode(
        Expression left,
        Token operator,
        Expression right,
        SourceLocation sourceLocation) implements Expression {

    public BinaryExpressionNode {
        if (left == null) {
            throw new IllegalArgumentException("left must not be null");
        }
        if (operator == null || !isBinaryOperator(operator.type())) {
            throw new IllegalArgumentException(
                    "operator must be a binary arithmetic, bitwise, shift, comparison, or logical token");
        }
        if (right == null) {
            throw new IllegalArgumentException("right must not be null");
        }
        if (sourceLocation == null) {
            throw new IllegalArgumentException("sourceLocation must not be null");
        }
    }

    @Override
    public String nodeKind() {
        return "BinaryExpression";
    }

    @Override
    public Optional<SourceLocation> location() {
        return Optional.of(sourceLocation);
    }

    private static boolean isBinaryOperator(TokenType type) {
        return switch (type) {
            case PLUS, MINUS, STAR, SLASH, PERCENT,
                    BITWISE_AND, BITWISE_OR, BITWISE_XOR,
                    LEFT_SHIFT, RIGHT_SHIFT, UNSIGNED_RIGHT_SHIFT,
                    EQUAL_EQUAL, NOT_EQUAL, LESS_THAN, GREATER_THAN,
                    LESS_THAN_OR_EQUAL, GREATER_THAN_OR_EQUAL,
                    LOGICAL_AND, LOGICAL_OR -> true;
            default -> false;
        };
    }
}
