package rkcc.compiler.ast;

import java.util.Optional;
import rkcc.compiler.types.TypeDescriptor;
import rkcc.compiler.diagnostics.SourceLocation;

public record BreakStatementNode(SourceLocation sourceLocation) implements Statement {
    public BreakStatementNode {
        if (sourceLocation == null) {
            throw new IllegalArgumentException("sourceLocation must not be null");
        }
    }

    @Override
    public String nodeKind() {
        return "BreakStatement";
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
