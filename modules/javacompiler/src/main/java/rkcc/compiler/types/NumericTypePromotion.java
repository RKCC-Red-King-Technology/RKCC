package rkcc.compiler.types;

import java.util.Objects;
import java.util.Optional;

/**
 * Java numeric promotion rules (JLS 5.6) across all primitive numeric types:
 * {@code byte}, {@code short}, {@code char}, {@code int}, {@code long},
 * {@code float}, and {@code double}.
 */
public final class NumericTypePromotion {

    private NumericTypePromotion() {}

    /**
     * Resolves a canonical Java primitive numeric type name.
     */
    public static Optional<NumericType> resolve(String name) {
        Optional<IntegerType> integral = IntegerType.fromName(name);
        if (integral.isPresent()) {
            return Optional.of(integral.get());
        }
        return FloatingPointType.fromName(name).map(t -> t);
    }

    /**
     * JLS 5.6 unary numeric promotion: {@code byte}, {@code short}, and {@code char}
     * widen to {@code int}; {@code int}, {@code long}, {@code float}, and {@code double}
     * keep their type.
     */
    public static NumericType unary(NumericType operand) {
        Objects.requireNonNull(operand, "operand");
        if (operand instanceof FloatingPointType fp) {
            return fp;
        }
        return IntegerPromotion.unary((IntegerType) operand);
    }

    /**
     * JLS 5.6 binary numeric promotion priority:
     * {@code double} &gt; {@code float} &gt; {@code long} &gt; {@code int}.
     */
    public static NumericType binary(NumericType left, NumericType right) {
        Objects.requireNonNull(left, "left");
        Objects.requireNonNull(right, "right");
        if (left == FloatingPointType.DOUBLE || right == FloatingPointType.DOUBLE) {
            return FloatingPointType.DOUBLE;
        }
        if (left == FloatingPointType.FLOAT || right == FloatingPointType.FLOAT) {
            return FloatingPointType.FLOAT;
        }
        return IntegerPromotion.binary((IntegerType) left, (IntegerType) right);
    }
}
