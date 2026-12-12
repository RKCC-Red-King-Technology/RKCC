package rkcc.compiler.integration;

import rkcc.compiler.ast.CompilationUnit;

/**
 * Immutable output of syntax analysis.
 */
public record SyntaxPhaseOutput(CompilationUnit ast, String formattedAst) {
    public SyntaxPhaseOutput {
        if (ast == null) {
            throw new IllegalArgumentException("ast must not be null");
        }
        if (formattedAst == null) {
            throw new IllegalArgumentException("formattedAst must not be null");
        }
    }
}
