package rkcc.compiler.integration;

import java.util.List;
import java.util.Optional;
import rkcc.compiler.ast.CompilationUnit;
import rkcc.compiler.diagnostics.Diagnostic;
import rkcc.compiler.diagnostics.DiagnosticFormatter;
import rkcc.compiler.graph.CallGraph;
import rkcc.compiler.graph.ControlFlowGraph;
import rkcc.compiler.graph.DependencyGraph;
import rkcc.compiler.ir.TacProgram;
import rkcc.compiler.lexer.Token;
import rkcc.compiler.semantic.SemanticAnalysisResult;
import rkcc.compiler.semantic.SemanticNode;

/**
 * Immutable output produced by {@link CompilerPipeline}, exposing intermediate
 * stage artifacts, TAC, analysis graphs, and benchmarking metrics.
 */
public record CompilationResult(
        boolean success,
        String sourceName,
        String targetArchitecture,
        Optional<CompilationStage> failedStage,
        List<Token> tokens,
        Optional<CompilationUnit> ast,
        Optional<String> formattedAst,
        Optional<SemanticNode> semanticNode,
        Optional<SemanticAnalysisResult> semanticResult,
        Optional<TacProgram> tacProgram,
        Optional<TacProgram> optimizedTacProgram,
        Optional<DependencyGraph> dependencyGraph,
        Optional<ControlFlowGraph> controlFlowGraph,
        Optional<CallGraph> callGraph,
        Optional<CompilerMetrics> metrics,
        Optional<String> assembly,
        List<Diagnostic> diagnostics) {

    public CompilationResult {
        if (sourceName == null || sourceName.isBlank()) {
            throw new IllegalArgumentException("sourceName must not be null or blank");
        }
        if (targetArchitecture == null || targetArchitecture.isBlank()) {
            throw new IllegalArgumentException("targetArchitecture must not be null or blank");
        }
        tokens = List.copyOf(tokens);
        diagnostics = List.copyOf(diagnostics);
    }

    /**
     * Backward-compatible 11-argument constructor omitting TAC, graphs, and metrics.
     */
    public CompilationResult(
            boolean success,
            String sourceName,
            String targetArchitecture,
            Optional<CompilationStage> failedStage,
            List<Token> tokens,
            Optional<CompilationUnit> ast,
            Optional<String> formattedAst,
            Optional<SemanticNode> semanticNode,
            Optional<SemanticAnalysisResult> semanticResult,
            Optional<String> assembly,
            List<Diagnostic> diagnostics) {
        this(
                success,
                sourceName,
                targetArchitecture,
                failedStage,
                tokens,
                ast,
                formattedAst,
                semanticNode,
                semanticResult,
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                assembly,
                diagnostics);
    }

    public boolean hasErrors() {
        return diagnostics.stream().anyMatch(d -> d.severity().isError());
    }

    public boolean hasWarnings() {
        return diagnostics.stream().anyMatch(d -> d.severity().isWarning());
    }

    public String formatDiagnostics(String sourceCode) {
        return new DiagnosticFormatter().formatAll(diagnostics, sourceCode);
    }
}
