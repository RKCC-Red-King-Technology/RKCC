package rkcc.compiler.ast;

import java.util.Optional;
import rkcc.compiler.diagnostics.SourceLocation;

/** An {@code if} statement with an optional {@code else} branch. */
public record IfStatementNode(
        Expression condition,
        Statement thenBranch,
        Optional<Statement> elseBranch,
        SourceLocation sourceLocation) implements Statement {

    public IfStatementNode {
        if (condition == null) {
            throw new IllegalArgumentException("condition must not be null");
        }
        if (thenBranch == null) {
            throw new IllegalArgumentException("thenBranch must not be null");
        }
        if (elseBranch == null) {
            throw new IllegalArgumentException("elseBranch must not be null");
        }
        if (sourceLocation == null) {
            throw new IllegalArgumentException("sourceLocation must not be null");
        }
    }

    @Override
    public String nodeKind() {
        return "IfStatement";
    }

    @Override
    public Optional<SourceLocation> location() {
        return Optional.of(sourceLocation);
    }
}
