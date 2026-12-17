package rkcc.compiler.diagnostics;

/**
 * Inclusive-start, inclusive-end source range for an IDE diagnostic highlight.
 */
public record SourceSpan(SourceLocation start, SourceLocation end) {
    public SourceSpan {
        if (start == null) {
            throw new IllegalArgumentException("start must not be null");
        }
        if (end == null) {
            throw new IllegalArgumentException("end must not be null");
        }
        if (end.offset() < start.offset()) {
            throw new IllegalArgumentException("end offset must not precede start offset");
        }
    }

    public static SourceSpan point(SourceLocation location) {
        return new SourceSpan(location, location);
    }

    public static SourceSpan of(SourceLocation start, int characterLength) {
        if (characterLength < 1) {
            throw new IllegalArgumentException("characterLength must be >= 1");
        }
        SourceLocation end = new SourceLocation(
                start.line(),
                start.column() + characterLength - 1,
                start.offset() + characterLength - 1);
        return new SourceSpan(start, end);
    }
}
