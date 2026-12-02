package rkcc.compiler.parser;

import java.util.Optional;
import java.util.Set;
import rkcc.compiler.ast.AstNode;
import rkcc.compiler.core.AbstractTypeParser;
import rkcc.compiler.core.AssemblyBackend;
import rkcc.compiler.diagnostics.SourceLocation;
import rkcc.compiler.lexer.Token;
import rkcc.compiler.lexer.TokenStream;
import rkcc.compiler.types.FloatingPointType;
import rkcc.compiler.types.TypeDescriptor;

/**
 * Concrete {@link AbstractTypeParser} implementation handling Java's floating-point
 * keywords ({@code float} and {@code double}) through the shared {@code TypeRegistry}
 * architecture.
 */
public final class FloatingPointTypeParser extends AbstractTypeParser<AstNode> {

    private static final Set<String> SUPPORTED_TYPES = Set.of("float", "double");

    public FloatingPointTypeParser() {
        super();
    }

    public FloatingPointTypeParser(AssemblyBackend assemblyBackend) {
        super(assemblyBackend);
    }

    @Override
    public TypeDescriptor getTypeDescriptor() {
        return FloatingPointType.DOUBLE;
    }

    @Override
    public Set<String> getSupportedTypeNames() {
        return SUPPORTED_TYPES;
    }

    @Override
    protected boolean supportsCurrentTokens(TokenStream tokens) {
        Token current = tokens.peek();
        return current.isPrimitiveTypeKeyword() && FloatingPointType.fromName(current.lexeme()).isPresent();
    }

    @Override
    protected AstNode parseTypeConstruct(TokenStream tokens) {
        Token typeToken = tokens.advance();
        FloatingPointType resolved = FloatingPointType.require(typeToken.lexeme());
        return new ParsedFloatingTypeKeywordNode(resolved, typeToken.location());
    }

    /**
     * Immutable AST node representing a parsed {@code float} or {@code double} keyword.
     */
    public record ParsedFloatingTypeKeywordNode(
            FloatingPointType floatingPointType,
            SourceLocation sourceLocation) implements AstNode {

        @Override
        public String nodeKind() {
            return "TypeKeyword";
        }

        @Override
        public Optional<TypeDescriptor> typeDescriptor() {
            return Optional.of(floatingPointType);
        }

        @Override
        public Optional<SourceLocation> location() {
            return Optional.of(sourceLocation);
        }
    }
}
