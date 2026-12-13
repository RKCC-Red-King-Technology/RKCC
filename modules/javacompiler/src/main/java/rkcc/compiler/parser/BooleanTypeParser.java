package rkcc.compiler.parser;

import java.util.Optional;
import java.util.Set;
import rkcc.compiler.ast.AstNode;
import rkcc.compiler.core.AbstractTypeParser;
import rkcc.compiler.core.AssemblyBackend;
import rkcc.compiler.diagnostics.SourceLocation;
import rkcc.compiler.lexer.Token;
import rkcc.compiler.lexer.TokenStream;
import rkcc.compiler.types.BooleanType;
import rkcc.compiler.types.TypeDescriptor;

/**
 * Parses the Java {@code boolean} type keyword through the shared type registry.
 */
public final class BooleanTypeParser extends AbstractTypeParser<AstNode> {
    public BooleanTypeParser() {
        super();
    }

    public BooleanTypeParser(AssemblyBackend assemblyBackend) {
        super(assemblyBackend);
    }

    @Override
    public TypeDescriptor getTypeDescriptor() {
        return BooleanType.BOOLEAN;
    }

    @Override
    public Set<String> getSupportedTypeNames() {
        return Set.of(BooleanType.BOOLEAN.typeName());
    }

    @Override
    protected boolean supportsCurrentTokens(TokenStream tokens) {
        return tokens.peek().is(rkcc.compiler.lexer.TokenType.BOOLEAN);
    }

    @Override
    protected AstNode parseTypeConstruct(TokenStream tokens) {
        Token typeToken = tokens.advance();
        return new ParsedBooleanTypeKeywordNode(BooleanType.BOOLEAN, typeToken.location());
    }

    public record ParsedBooleanTypeKeywordNode(
            BooleanType booleanType,
            SourceLocation sourceLocation) implements AstNode {
        @Override
        public String nodeKind() {
            return "TypeKeyword";
        }

        @Override
        public Optional<TypeDescriptor> typeDescriptor() {
            return Optional.of(booleanType);
        }

        @Override
        public Optional<SourceLocation> location() {
            return Optional.of(sourceLocation);
        }
    }
}
