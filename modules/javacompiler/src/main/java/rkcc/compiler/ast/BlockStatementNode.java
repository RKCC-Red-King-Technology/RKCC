package rkcc.compiler.ast;

import java.util.List;
import java.util.Optional;
import rkcc.compiler.diagnostics.SourceLocation;

/** A brace-delimited sequence of statements with its own local scope. */
public record BlockStatementNode(List<Statement> statements, SourceLocation sourceLocation)
        implements Statement {

    public BlockStatementNode {
        if (statements == null) {
            throw new IllegalArgumentException("statements must not be null");
        }
        statements = List.copyOf(statements);
        if (sourceLocation == null) {
            throw new IllegalArgumentException("sourceLocation must not be null");
        }
    }

    @Override
    public String nodeKind() {
        return "Block";
    }

    @Override
    public Optional<SourceLocation> location() {
        return Optional.of(sourceLocation);
    }
}
