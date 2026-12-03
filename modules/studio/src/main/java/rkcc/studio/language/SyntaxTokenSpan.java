package rkcc.studio.language;

/**
 * Immutable lexical token span over normalized LF text offsets.
 */
public record SyntaxTokenSpan(int start, int end, SyntaxStyleToken token) {

    public SyntaxTokenSpan {
        if (start < 0 || end < start) {
            throw new IllegalArgumentException("Invalid token range [" + start + ", " + end + ")");
        }
    }
}
