package rkcc.compiler.integration;

import java.util.Objects;
import rkcc.compiler.diagnostics.CompilerException;
import rkcc.compiler.semantic.SemanticAnalysisResult;
import rkcc.compiler.semantic.SemanticAnalyzer;
import rkcc.compiler.semantic.SemanticAstAdapter;
import rkcc.compiler.semantic.SemanticNode;

/**
 * Compilation phase that validates the AST and creates a semantic result.
 */
public final class SemanticAnalysisPhase
        implements CompilationPhase<SyntaxPhaseOutput, SemanticPhaseOutput> {
    private final SemanticAstAdapter adapter;
    private final SemanticAnalyzer analyzer;

    public SemanticAnalysisPhase(SemanticAstAdapter adapter, SemanticAnalyzer analyzer) {
        this.adapter = Objects.requireNonNull(adapter, "adapter must not be null");
        this.analyzer = Objects.requireNonNull(analyzer, "analyzer must not be null");
    }

    @Override
    public CompilationStage stage() {
        return CompilationStage.SEMANTIC_ANALYSIS;
    }

    @Override
    public PhaseResult<SemanticPhaseOutput> execute(
            SyntaxPhaseOutput input,
            CompilationContext context) {
        if (input == null) {
            throw new IllegalArgumentException("input must not be null");
        }
        if (context == null) {
            throw new IllegalArgumentException("context must not be null");
        }
        try {
            SemanticNode semanticNode = adapter.adapt(input.ast());
            SemanticAnalysisResult semanticResult =
                    analyzer.analyze(semanticNode, context.diagnostics());
            if (!semanticResult.success() || context.diagnostics().hasErrors()) {
                return PhaseResult.failure(
                        new SemanticPhaseOutput(semanticNode, semanticResult));
            }
            return PhaseResult.success(new SemanticPhaseOutput(semanticNode, semanticResult));
        } catch (CompilerException ex) {
            context.record(ex.getDiagnostic());
            return PhaseResult.failure();
        }
    }
}
