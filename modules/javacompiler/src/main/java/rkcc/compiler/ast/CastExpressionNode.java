package rkcc.compiler.ast;

import java.util.Objects;
import java.util.Optional;
import rkcc.compiler.diagnostics.SourceLocation;
import rkcc.compiler.types.TypeDescriptor;

/** AST expression node representing an explicit primitive numeric cast such as {@code (float) x}. */
public record CastExpressionNode(
        String targetType,
        Expression operand,
        SourceLocation sourceLocation) implements Expression {

    public CastExpressionNode {
        if (targetType == null || targetType.isBlank()) {
            throw new IllegalArgumentException("targetType must not be null or blank");
        }
        Objects.requireNonNull(operand, "operand must not be null");
        Objects.requireNonNull(sourceLocation, "sourceLocation must not be null");
    }

    @Override
    public String nodeKind() {
        return "CastExpression";
    }

    @Override
    public Optional<TypeDescriptor> typeDescriptor() {
        return Optional.empty();
    }

    @Override
    public Optional<SourceLocation> location() {
        return Optional.of(sourceLocation);
    }
}
