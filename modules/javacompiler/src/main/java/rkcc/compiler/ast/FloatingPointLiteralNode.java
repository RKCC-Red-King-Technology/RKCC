package rkcc.compiler.ast;

import java.util.Objects;
import java.util.Optional;
import rkcc.compiler.diagnostics.SourceLocation;
import rkcc.compiler.types.TypeDescriptor;

/** AST expression node representing a Java decimal or hexadecimal floating-point literal. */
public record FloatingPointLiteralNode(
        String lexeme,
        SourceLocation sourceLocation) implements Expression {

    public FloatingPointLiteralNode {
        if (lexeme == null || lexeme.isBlank()) {
            throw new IllegalArgumentException("Floating-point lexeme must not be null or blank");
        }
        Objects.requireNonNull(sourceLocation, "sourceLocation must not be null");
    }

    @Override
    public String nodeKind() {
        return "FloatingPointLiteral";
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
