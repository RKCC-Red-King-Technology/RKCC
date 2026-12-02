package rkcc.compiler.types;

import java.math.BigInteger;
import java.util.Objects;

/**
 * Validates and evaluates Java primitive numeric conversions (widening, integral
 * constant narrowing, and explicit casts) per JLS 5.1.2, 5.1.3, and 5.2.
 */
public final class NumericConversion {

    private static final TypeConverter INTEGRAL_CONVERTER = new TypeConverter();

    private NumericConversion() {}

    /**
     * Returns {@code true} when {@code source} implicitly widens to {@code target}.
     */
    public static boolean canWiden(NumericType source, NumericType target) {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(target, "target");
        if (source == target) {
            return true;
        }
        if (source instanceof IntegerType srcInt && target instanceof IntegerType dstInt) {
            return TypeSystem.canWiden(srcInt, dstInt);
        }
        if (source instanceof IntegerType && target instanceof FloatingPointType) {
            return true;
        }
        if (source == FloatingPointType.FLOAT && target == FloatingPointType.DOUBLE) {
            return true;
        }
        return false;
    }

    /**
     * Checks assignment compatibility. Implicit constant narrowing applies only to
     * {@code byte}, {@code short}, {@code char}, and {@code int} sources assigned to
     * {@code byte}, {@code short}, or {@code char}; floating-point expressions never
     * narrow implicitly.
     */
    public static boolean isAssignmentCompatible(
            NumericType source,
            NumericType target,
            BigInteger integralConstantValue) {
        if (canWiden(source, target)) {
            return true;
        }
        if (source instanceof IntegerType srcInt && target instanceof IntegerType dstInt) {
            return TypeSystem.isAssignmentCompatible(srcInt, dstInt, integralConstantValue);
        }
        return false;
    }

    /**
     * Evaluates an explicit cast from a compile-time integral constant to {@code target}.
     */
    public static double castIntegralToFloating(BigInteger value, FloatingPointType target) {
        Objects.requireNonNull(value, "value");
        Objects.requireNonNull(target, "target");
        return target == FloatingPointType.FLOAT ? value.floatValue() : value.doubleValue();
    }

    /**
     * Evaluates a JLS 5.1.3 narrowing primitive conversion from IEEE 754 {@code double}
     * (or {@code float}) to any Java integral type:
     * <ol>
     *   <li>NaN converts to {@code 0}.</li>
     *   <li>Out-of-range values saturate to {@code Integer.MIN_VALUE/MAX_VALUE} (or {@code Long} bounds).</li>
     *   <li>Targets smaller than {@code int} ({@code byte}, {@code short}, {@code char}) narrow from the
     *       saturated {@code int} value.</li>
     * </ol>
     */
    public static BigInteger castFloatingToIntegral(double value, IntegerType target) {
        Objects.requireNonNull(target, "target");
        if (target == IntegerType.LONG) {
            long narrowedLong = (long) value;
            return BigInteger.valueOf(narrowedLong);
        }
        int narrowedInt = (int) value;
        return INTEGRAL_CONVERTER.explicitCast(BigInteger.valueOf(narrowedInt), target);
    }

    /**
     * Evaluates a floating-to-floating conversion (either widening or narrowing).
     */
    public static double castFloatingToFloating(double value, FloatingPointType target) {
        Objects.requireNonNull(target, "target");
        return target == FloatingPointType.FLOAT ? (double) ((float) value) : value;
    }
}
