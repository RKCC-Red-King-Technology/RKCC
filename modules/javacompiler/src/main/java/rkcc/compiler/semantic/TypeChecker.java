package rkcc.compiler.semantic;

import java.math.BigInteger;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import rkcc.compiler.types.IntegerPromotion;
import rkcc.compiler.types.IntegerType;
import rkcc.compiler.types.NumericConversion;
import rkcc.compiler.types.NumericType;
import rkcc.compiler.types.NumericTypePromotion;

/**
 * Type-checking rules for all primitive numeric types ({@code byte}, {@code short},
 * {@code char}, {@code int}, {@code long}, {@code float}, {@code double}):
 * assignment compatibility, operator validity, and operator result types.
 */
public final class TypeChecker {
    public static final Set<String> UNARY_OPERATORS = Set.of("+", "-", "~");
    public static final Set<String> FLOATING_UNARY_OPERATORS = Set.of("+", "-");
    public static final Set<String> SHIFT_OPERATORS = Set.of("<<", ">>", ">>>");
    public static final Set<String> FLOATING_BINARY_OPERATORS = Set.of("+", "-", "*", "/", "%");
    public static final Set<String> BINARY_OPERATORS =
            Set.of("+", "-", "*", "/", "%", "&", "|", "^", "<<", ">>", ">>>");

    public boolean isUnaryOperator(String op) { return op != null && UNARY_OPERATORS.contains(op); }

    public boolean isBinaryOperator(String op) { return op != null && BINARY_OPERATORS.contains(op); }

    public boolean isShiftOperator(String op) { return op != null && SHIFT_OPERATORS.contains(op); }

    public boolean supportsUnaryOperator(String op, NumericType operand) {
        if (op == null || operand == null) {
            return false;
        }
        return operand.isFloatingPoint() ? FLOATING_UNARY_OPERATORS.contains(op) : UNARY_OPERATORS.contains(op);
    }

    public boolean supportsBinaryOperator(String op, NumericType left, NumericType right) {
        if (op == null || left == null || right == null) {
            return false;
        }
        if (left.isFloatingPoint() || right.isFloatingPoint()) {
            return FLOATING_BINARY_OPERATORS.contains(op);
        }
        return BINARY_OPERATORS.contains(op);
    }

    /** Result type of a unary integral operator after unary numeric promotion. */
    public IntegerType unaryResultType(IntegerType operand) {
        return IntegerPromotion.unary(Objects.requireNonNull(operand, "operand"));
    }

    /** Result type of a unary numeric operator after unary numeric promotion. */
    public NumericType unaryResultType(NumericType operand) {
        return NumericTypePromotion.unary(Objects.requireNonNull(operand, "operand"));
    }

    /**
     * Result type of a binary integral operator. Shifts take the promoted type of the
     * left operand only; every other operator uses binary numeric promotion.
     */
    public IntegerType binaryResultType(String op, IntegerType left, IntegerType right) {
        Objects.requireNonNull(left, "left");
        Objects.requireNonNull(right, "right");
        return isShiftOperator(op) ? IntegerPromotion.shift(left) : IntegerPromotion.binary(left, right);
    }

    /**
     * Result type of a binary numeric operator across all primitive numeric types.
     */
    public NumericType binaryResultType(String op, NumericType left, NumericType right) {
        Objects.requireNonNull(left, "left");
        Objects.requireNonNull(right, "right");
        if (isShiftOperator(op) && left instanceof IntegerType leftInt && right instanceof IntegerType) {
            return IntegerPromotion.shift(leftInt);
        }
        return NumericTypePromotion.binary(left, right);
    }

    /**
     * Checks assignment conversion across all {@link NumericType}s.
     *
     * @param constant the compile-time integral constant value of the source, or null
     */
    public Optional<String> checkAssignment(NumericType source, NumericType target, BigInteger constant) {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(target, "target");
        if (NumericConversion.isAssignmentCompatible(source, target, constant)) return Optional.empty();
        if (source.isFloatingPoint()) {
            return Optional.of("Cannot implicitly convert " + source + " to " + target
                    + " (a floating-point expression needs an explicit cast)");
        }
        String detail = constant == null
                ? " (a non-constant " + source + " expression needs an explicit cast)"
                : " (constant value " + constant + " does not fit in " + target + ")";
        return Optional.of("Cannot implicitly convert " + source + " to " + target + detail);
    }

    public Optional<String> checkAssignment(IntegerType source, IntegerType target, BigInteger constant) {
        return checkAssignment((NumericType) source, (NumericType) target, constant);
    }
}
