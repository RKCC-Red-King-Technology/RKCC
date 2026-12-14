package rkcc.compiler.ast;

import java.util.Optional;
import rkcc.compiler.diagnostics.SourceLocation;
import rkcc.compiler.types.BooleanType;
import rkcc.compiler.types.TypeDescriptor;

/**
 * Java boolean literal preserving its source spelling and location.
 */
public record BooleanLiteralNode(String lexeme, SourceLocation sourceLocation) implements Expression {
    public BooleanLiteralNode {
        if (!"true".equals(lexeme) && !"false".equals(lexeme)) {
            throw new IllegalArgumentException("lexeme must be 'true' or 'false'");
        }
        if (sourceLocation == null) {
            throw new IllegalArgumentException("sourceLocation must not be null");
        }
    }

    @Override
    public String nodeKind() {
        return "BooleanLiteral";
    }

    @Override
    public Optional<TypeDescriptor> typeDescriptor() {
        return Optional.of(BooleanType.BOOLEAN);
    }

    @Override
    public Optional<SourceLocation> location() {
        return Optional.of(sourceLocation);
    }
}
