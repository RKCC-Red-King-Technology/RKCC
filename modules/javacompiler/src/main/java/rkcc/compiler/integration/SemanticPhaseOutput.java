package rkcc.compiler.integration;

import rkcc.compiler.semantic.SemanticAnalysisResult;
import rkcc.compiler.semantic.SemanticNode;

/**
 * Immutable output of semantic analysis.
 */
public record SemanticPhaseOutput(
        SemanticNode semanticNode,
        SemanticAnalysisResult semanticResult) {
    public SemanticPhaseOutput {
        if (semanticNode == null) {
            throw new IllegalArgumentException("semanticNode must not be null");
        }
        if (semanticResult == null) {
            throw new IllegalArgumentException("semanticResult must not be null");
        }
    }
}
