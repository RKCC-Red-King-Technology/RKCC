package rkcc.compiler.ast;

import java.util.Optional;
import rkcc.compiler.diagnostics.SourceLocation;

/** A three-clause {@code for} loop; any header clause may be omitted. */
public record ForStatementNode(
        Optional<Statement> initializer,
        Optional<Expression> condition,
        Optional<AssignmentNode> update,
        Statement body,
        SourceLocation sourceLocation) implements Statement {

    public ForStatementNode {
        if (initializer == null) {
            throw new IllegalArgumentException("initializer must not be null");
        }
        if (condition == null) {
            throw new IllegalArgumentException("condition must not be null");
        }
        if (update == null) {
            throw new IllegalArgumentException("update must not be null");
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
        return "ForStatement";
    }

    @Override
    public Optional<SourceLocation> location() {
        return Optional.of(sourceLocation);
    }
}
