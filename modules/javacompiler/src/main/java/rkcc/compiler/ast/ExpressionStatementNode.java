package rkcc.compiler.ast;

import java.util.Optional;
import rkcc.compiler.diagnostics.SourceLocation;
import rkcc.compiler.types.TypeDescriptor;

public record ExpressionStatementNode(Expression expression, SourceLocation sourceLocation) implements Statement {
    public ExpressionStatementNode {
        if (expression == null) {
            throw new IllegalArgumentException("expression must not be null");
        }
        if (sourceLocation == null) {
            throw new IllegalArgumentException("sourceLocation must not be null");
        }
    }

    @Override
    public String nodeKind() {
        return "ExpressionStatement";
    }

    @Override
    public Optional<SourceLocation> location() {
        return Optional.of(sourceLocation);
    }

    @Override
    public Optional<TypeDescriptor> typeDescriptor() {
        return Optional.empty();
    }
}
