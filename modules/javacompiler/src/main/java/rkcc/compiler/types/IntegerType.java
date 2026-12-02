package rkcc.compiler.types;

import java.math.BigInteger;
import java.util.Map;
import java.util.Optional;

/**
 * Java's five integral primitive types. Values are represented using
 * BigInteger during semantic analysis so range checks never overflow.
 */
public enum IntegerType implements NumericType {
    BYTE("byte", 1, true, BigInteger.valueOf(Byte.MIN_VALUE), BigInteger.valueOf(Byte.MAX_VALUE), TypeCategory.INTEGRAL),
    SHORT("short", 2, true, BigInteger.valueOf(Short.MIN_VALUE), BigInteger.valueOf(Short.MAX_VALUE), TypeCategory.INTEGRAL),
    CHAR("char", 2, false, BigInteger.ZERO, BigInteger.valueOf(Character.MAX_VALUE), TypeCategory.CHAR),
    INT("int", 4, true, BigInteger.valueOf(Integer.MIN_VALUE), BigInteger.valueOf(Integer.MAX_VALUE), TypeCategory.INTEGRAL),
    LONG("long", 8, true, BigInteger.valueOf(Long.MIN_VALUE), BigInteger.valueOf(Long.MAX_VALUE), TypeCategory.INTEGRAL);

    private static final Map<String, IntegerType> BY_NAME =
            Map.of("byte", BYTE, "short", SHORT, "char", CHAR, "int", INT, "long", LONG);

    private final String typeName;
    private final int byteSize;
    private final boolean signed;
    private final BigInteger minValue;
    private final BigInteger maxValue;
    private final TypeCategory category;

    IntegerType(String typeName, int byteSize, boolean signed,
                 BigInteger minValue, BigInteger maxValue, TypeCategory category) {
        this.typeName = typeName;
        this.byteSize = byteSize;
        this.signed = signed;
        this.minValue = minValue;
        this.maxValue = maxValue;
        this.category = category;
    }

    @Override public String typeName() { return typeName; }
    @Override public TypeCategory category() { return category; }
    @Override public int byteSize() { return byteSize; }
    @Override public boolean isSigned() { return signed; }
    @Override public boolean isPrimitive() { return true; }
    @Override public int bitWidth() { return byteSize * Byte.SIZE; }
    public BigInteger minValue() { return minValue; }
    public BigInteger maxValue() { return maxValue; }

    public boolean contains(BigInteger value) {
        return value != null && value.compareTo(minValue) >= 0 && value.compareTo(maxValue) <= 0;
    }

    @Override
    public boolean isAssignableTo(TypeDescriptor target) {
        if (target instanceof IntegerType destination) {
            return TypeSystem.canWiden(this, destination);
        }
        return target instanceof FloatingPointType;
    }

    public static Optional<IntegerType> fromName(String name) {
        return Optional.ofNullable(name == null ? null : BY_NAME.get(name));
    }

    public static IntegerType require(String name) {
        return fromName(name).orElseThrow(() ->
                new IllegalArgumentException("Unsupported integral type: " + name));
    }

    @Override public String toString() { return typeName; }
}
