package rkcc.compiler.ast;

import java.util.Optional;
import rkcc.compiler.diagnostics.SourceLocation;

/** A {@code while} loop with a boolean condition. */
public record WhileStatementNode(
        Expression condition,
        Statement body,
        SourceLocation sourceLocation) implements Statement {

    public WhileStatementNode {
        if (condition == null) {
            throw new IllegalArgumentException("condition must not be null");
        }
        if (body == null) {
            throw new IllegalArgumentException("body must not be null");
        }
        if (sourceLocation == null) {
            throw new IllegalArgumentException("sourceLocation must not be null");
        }
    }

    @Override
    public String nodeKind() {
        return "WhileStatement";
    }

    @Override
    public Optional<SourceLocation> location() {
        return Optional.of(sourceLocation);
    }
}
