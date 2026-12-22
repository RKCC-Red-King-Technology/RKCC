package compiler.nativecode;

public class UnsupportedNativeFeatureException extends RuntimeException {
    private static final long serialVersionUID = 1L;
    private final int sourceLine;
    private final int sourceColumn;
    private final int sourceOffset;

    public UnsupportedNativeFeatureException(String construct, int sourceLine) {
        this(construct, sourceLine, 1, 0);
    }

    public UnsupportedNativeFeatureException(String construct, int sourceLine, int sourceColumn, int sourceOffset) {
        super("Unsupported native feature: " + construct + " at line " + sourceLine);
        this.sourceLine = sourceLine;
        this.sourceColumn = sourceColumn;
        this.sourceOffset = sourceOffset;
    }

    public int getSourceLine() {
        return sourceLine;
    }
    public int getSourceColumn() {
        return sourceColumn;
    }
    public int getSourceOffset() {
        return sourceOffset;
    }
}
