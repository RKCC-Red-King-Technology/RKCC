package rkcc.compiler.ast;

import java.util.Optional;
import rkcc.compiler.diagnostics.SourceLocation;
import rkcc.compiler.lexer.Token;
import rkcc.compiler.lexer.TokenType;
import rkcc.compiler.types.TypeDescriptor;

public record UpdateExpressionNode(
        Token operator,
        String variableName,
        boolean prefix,
        SourceLocation sourceLocation) implements Expression {
    public UpdateExpressionNode {
        if (operator == null
                || (operator.type() != TokenType.INCREMENT && operator.type() != TokenType.DECREMENT)) {
            throw new IllegalArgumentException("operator must be ++ or --");
        }
        if (variableName == null || variableName.isBlank()) {
            throw new IllegalArgumentException("variableName must not be blank");
        }
        if (sourceLocation == null) {
            throw new IllegalArgumentException("sourceLocation must not be null");
        }
    }

    @Override
    public String nodeKind() {
        return "UpdateExpression";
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
