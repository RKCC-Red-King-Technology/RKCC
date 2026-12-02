package rkcc.compiler.types;

import java.util.Map;
import java.util.Optional;

/**
 * Java's two IEEE 754 primitive floating-point types: {@code float} (binary32)
 * and {@code double} (binary64).
 */
public enum FloatingPointType implements NumericType {
    FLOAT("float", 4, 24),
    DOUBLE("double", 8, 53);

    private static final Map<String, FloatingPointType> BY_NAME =
            Map.of("float", FLOAT, "double", DOUBLE);

    private final String typeName;
    private final int byteSize;
    private final int significandPrecisionBits;

    FloatingPointType(String typeName, int byteSize, int significandPrecisionBits) {
        this.typeName = typeName;
        this.byteSize = byteSize;
        this.significandPrecisionBits = significandPrecisionBits;
    }

    @Override
    public String typeName() {
        return typeName;
    }

    @Override
    public TypeCategory category() {
        return TypeCategory.FLOATING_POINT;
    }

    @Override
    public int byteSize() {
        return byteSize;
    }

    @Override
    public int bitWidth() {
        return byteSize * Byte.SIZE;
    }

    /**
     * IEEE 754 significand precision in bits (24 for {@code float}, 53 for {@code double}).
     */
    public int significandPrecisionBits() {
        return significandPrecisionBits;
    }

    @Override
    public boolean isSigned() {
        return true;
    }

    @Override
    public boolean isPrimitive() {
        return true;
    }

    @Override
    public boolean isAssignableTo(TypeDescriptor target) {
        if (!(target instanceof FloatingPointType dest)) {
            return false;
        }
        return this == dest || (this == FLOAT && dest == DOUBLE);
    }

    public static Optional<FloatingPointType> fromName(String name) {
        return Optional.ofNullable(name == null ? null : BY_NAME.get(name));
    }

    public static FloatingPointType require(String name) {
        return fromName(name).orElseThrow(() ->
                new IllegalArgumentException("Unsupported floating-point type: " + name));
    }

    @Override
    public String toString() {
        return typeName;
    }
}
