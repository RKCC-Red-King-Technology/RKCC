package rkcc.compiler.types;

/**
 * Common descriptor contract for all Java primitive numeric types ({@code byte},
 * {@code short}, {@code char}, {@code int}, {@code long}, {@code float}, and {@code double}).
 */
public sealed interface NumericType extends TypeDescriptor permits IntegerType, FloatingPointType {

    /**
     * Returns the storage width of this numeric type in bits ({@code 8}, {@code 16},
     * {@code 32}, or {@code 64}).
     */
    int bitWidth();

    /**
     * Returns {@code true} when this type is an IEEE 754 floating-point type
     * ({@code float} or {@code double}).
     */
    default boolean isFloatingPoint() {
        return category() == TypeCategory.FLOATING_POINT;
    }

    /**
     * Returns {@code true} when this type is a Java integral type
     * ({@code byte}, {@code short}, {@code char}, {@code int}, or {@code long}).
     */
    default boolean isIntegral() {
        return !isFloatingPoint();
    }
}
