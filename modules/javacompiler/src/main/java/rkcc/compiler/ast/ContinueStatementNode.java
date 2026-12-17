package rkcc.compiler.ast;

import java.util.Optional;
import rkcc.compiler.types.TypeDescriptor;
import rkcc.compiler.diagnostics.SourceLocation;

public record ContinueStatementNode(SourceLocation sourceLocation) implements Statement {
    public ContinueStatementNode {
        if (sourceLocation == null) {
            throw new IllegalArgumentException("sourceLocation must not be null");
        }
    }

    @Override
    public String nodeKind() {
        return "ContinueStatement";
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
