package rkcc.studio.language;

/**
 * Comment syntax markers for a language definition.
 */
public record CommentConfiguration(
    String lineCommentPrefix,
    String blockCommentStart,
    String blockCommentEnd
) {

    public static final CommentConfiguration NONE = new CommentConfiguration(null, null, null);
    public static final CommentConfiguration C_STYLE = new CommentConfiguration("//", "/*", "*/");
    public static final CommentConfiguration HASH = new CommentConfiguration("#", null, null);
    public static final CommentConfiguration MARKUP = new CommentConfiguration(null, "<!--", "-->");
    public static final CommentConfiguration SQL = new CommentConfiguration("--", "/*", "*/");
    public static final CommentConfiguration CSS = new CommentConfiguration(null, "/*", "*/");

    public boolean supportsLineComment() {
        return lineCommentPrefix != null && !lineCommentPrefix.isBlank();
    }

    public boolean supportsBlockComment() {
        return blockCommentStart != null && !blockCommentStart.isBlank()
            && blockCommentEnd != null && !blockCommentEnd.isBlank();
    }
}
