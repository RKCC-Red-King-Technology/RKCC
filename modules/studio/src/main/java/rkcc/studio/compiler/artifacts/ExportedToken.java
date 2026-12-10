package rkcc.studio.compiler.artifacts;

/**
 * Compiler-exported lexical token rendered read-only in Token Viewer.
 */
public record ExportedToken(
    int index,
    String type,
    String lexeme,
    int line,
    int column,
    int offset
) {

    public ExportedToken {
        type = type == null ? "UNKNOWN" : type;
        lexeme = lexeme == null ? "" : lexeme;
    }
}
