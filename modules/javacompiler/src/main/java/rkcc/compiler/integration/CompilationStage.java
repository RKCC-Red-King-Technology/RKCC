package rkcc.compiler.integration;

/**
 * Sequential stages executed by {@link CompilerPipeline}.
 */
public enum CompilationStage {
    LEXICAL_ANALYSIS("Lexical Analysis"),
    SYNTAX_ANALYSIS("Syntax Analysis"),
    SEMANTIC_ANALYSIS("Semantic Analysis"),
    IR_GENERATION("IR Generation"),
    GRAPH_GENERATION("Graph Generation"),
    CODE_GENERATION("Code Generation");

    private final String displayName;

    CompilationStage(String displayName) {
        this.displayName = displayName;
    }

    /**
     * Returns a human-readable stage title for diagnostics and CLI reporting.
     */
    public String displayName() {
        return displayName;
    }
}
