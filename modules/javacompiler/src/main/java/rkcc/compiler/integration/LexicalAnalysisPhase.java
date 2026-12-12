package rkcc.compiler.integration;

import java.util.List;
import java.util.Objects;
import rkcc.compiler.diagnostics.CompilerException;
import rkcc.compiler.lexer.Lexer;
import rkcc.compiler.lexer.Token;

/**
 * Compilation phase that converts source text into tokens.
 */
public final class LexicalAnalysisPhase implements CompilationPhase<Void, List<Token>> {
    private final Lexer lexer;

    public LexicalAnalysisPhase(Lexer lexer) {
        this.lexer = Objects.requireNonNull(lexer, "lexer must not be null");
    }

    @Override
    public CompilationStage stage() {
        return CompilationStage.LEXICAL_ANALYSIS;
    }

    @Override
    public PhaseResult<List<Token>> execute(Void input, CompilationContext context) {
        if (context == null) {
            throw new IllegalArgumentException("context must not be null");
        }
        try {
            List<Token> tokens = lexer.tokenize(
                    context.request().sourceCode(),
                    context.diagnostics());
            return PhaseResult.success(tokens);
        } catch (CompilerException ex) {
            context.record(ex.getDiagnostic());
            return PhaseResult.failure();
        }
    }
}
