package rkcc.compiler.integration;

import java.util.List;
import java.util.Optional;
import rkcc.compiler.ast.CompilationUnit;
import rkcc.compiler.diagnostics.Diagnostic;
import rkcc.compiler.diagnostics.DiagnosticCollector;
import rkcc.compiler.lexer.Token;
import rkcc.compiler.semantic.SemanticAnalysisResult;
import rkcc.compiler.semantic.SemanticNode;

/**
 * Creates consistent pipeline results for success and each failure stage.
 */
public final class CompilationResultFactory {
    private CompilationResultFactory() {
    }

    public static CompilationResult success(
            CompilationRequest request,
            List<Token> tokens,
            CompilationUnit ast,
            String formattedAst,
            SemanticNode semanticNode,
            SemanticAnalysisResult semanticResult,
            Optional<String> assembly,
            DiagnosticCollector diagnostics) {
        if (request == null || ast == null || formattedAst == null
                || semanticNode == null || semanticResult == null
                || assembly == null || diagnostics == null) {
            throw new IllegalArgumentException("Compilation success requires all stage outputs");
        }
        return new CompilationResult(
                true,
                request.sourceName(),
                request.targetArchitecture(),
                Optional.empty(),
                tokens,
                Optional.of(ast),
                Optional.of(formattedAst),
                Optional.of(semanticNode),
                Optional.of(semanticResult),
                assembly,
                diagnostics.getDiagnostics());
    }

    public static CompilationResult failure(
            CompilationRequest request,
            CompilationStage failedStage,
            List<Token> tokens,
            CompilationUnit ast,
            String formattedAst,
            SemanticNode semanticNode,
            SemanticAnalysisResult semanticResult,
            DiagnosticCollector diagnostics) {
        if (request == null || failedStage == null || tokens == null || diagnostics == null) {
            throw new IllegalArgumentException("Compilation failure requires a request, stage, tokens, and diagnostics");
        }
        return new CompilationResult(
                false,
                request.sourceName(),
                request.targetArchitecture(),
                Optional.of(failedStage),
                tokens,
                Optional.ofNullable(ast),
                Optional.ofNullable(formattedAst),
                Optional.ofNullable(semanticNode),
                Optional.ofNullable(semanticResult),
                Optional.empty(),
                diagnostics.getDiagnostics());
    }
}
