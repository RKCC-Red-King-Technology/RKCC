package rkcc.compiler.integration;

import java.util.List;
import java.util.Objects;
import rkcc.compiler.ast.AstFormatter;
import rkcc.compiler.ast.CompilationUnit;
import rkcc.compiler.diagnostics.CompilerException;
import rkcc.compiler.lexer.ListTokenStream;
import rkcc.compiler.lexer.Token;
import rkcc.compiler.parser.Parser;

/**
 * Compilation phase that parses tokens into an AST.
 */
public final class SyntaxAnalysisPhase implements CompilationPhase<List<Token>, SyntaxPhaseOutput> {
    private final Parser parser;
    private final AstFormatter formatter;

    public SyntaxAnalysisPhase(Parser parser) {
        this(parser, new AstFormatter());
    }

    public SyntaxAnalysisPhase(Parser parser, AstFormatter formatter) {
        this.parser = Objects.requireNonNull(parser, "parser must not be null");
        this.formatter = Objects.requireNonNull(formatter, "formatter must not be null");
    }

    @Override
    public CompilationStage stage() {
        return CompilationStage.SYNTAX_ANALYSIS;
    }

    @Override
    public PhaseResult<SyntaxPhaseOutput> execute(List<Token> tokens, CompilationContext context) {
        if (tokens == null) {
            throw new IllegalArgumentException("tokens must not be null");
        }
        if (context == null) {
            throw new IllegalArgumentException("context must not be null");
        }
        try {
            CompilationUnit ast = parser.parse(
                    new ListTokenStream(tokens),
                    context.diagnostics());
            return PhaseResult.success(new SyntaxPhaseOutput(ast, formatter.format(ast)));
        } catch (CompilerException ex) {
            context.record(ex.getDiagnostic());
            return PhaseResult.failure();
        }
    }
}
