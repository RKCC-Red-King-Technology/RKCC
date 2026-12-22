package rkcc.compiler.ir;

import java.math.BigInteger;
import java.util.Objects;
import java.util.Optional;
import rkcc.compiler.types.FloatingPointType;
import rkcc.compiler.types.IntegerType;
import rkcc.compiler.types.NumericType;

/**
 * Strongly typed operand inside a {@link TacInstruction}.
 */
public sealed interface TacOperand
        permits TacOperand.ConstantOperand,
                TacOperand.TempOperand,
                TacOperand.VariableOperand,
                TacOperand.LabelOperand {

    Optional<NumericType> type();

    String format();

    /** Key used for dependency tracking and value numbering; empty for constants/labels. */
    default Optional<String> storageKey() {
        return Optional.empty();
    }

    /** Compile-time typed integral or IEEE 754 floating-point constant. */
    record ConstantOperand(
            NumericType numericType,
            BigInteger intValue,
            Double floatValue,
            String displayLexeme) implements TacOperand {

        public ConstantOperand {
            Objects.requireNonNull(numericType, "numericType must not be null");
            if (numericType.isIntegral() && intValue == null) {
                throw new IllegalArgumentException("Integral constant requires intValue");
            }
            if (numericType.isFloatingPoint() && floatValue == null) {
                throw new IllegalArgumentException("Floating-point constant requires floatValue");
            }
            if (displayLexeme == null || displayLexeme.isBlank()) {
                displayLexeme = defaultLexeme(numericType, intValue, floatValue);
            }
        }

        public static ConstantOperand ofIntegral(IntegerType type, BigInteger value) {
            return new ConstantOperand(type, value, null, defaultLexeme(type, value, null));
        }

        public static ConstantOperand ofFloating(FloatingPointType type, double value) {
            return new ConstantOperand(type, null, value, defaultLexeme(type, null, value));
        }

        @Override
        public Optional<NumericType> type() {
            return Optional.of(numericType);
        }

        @Override
        public String format() {
            return displayLexeme;
        }

        public double asDouble() {
            return floatValue != null ? floatValue : intValue.doubleValue();
        }

        public float asFloat() {
            return floatValue != null ? floatValue.floatValue() : intValue.floatValue();
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof ConstantOperand other)) return false;
            if (!numericType.equals(other.numericType)) return false;
            if (numericType.isIntegral()) {
                return Objects.equals(intValue, other.intValue);
            }
            // Bit-exact IEEE 754 equality (distinguishes -0.0 vs +0.0 and compares NaN bits cleanly)
            if (numericType == FloatingPointType.FLOAT) {
                return Float.floatToRawIntBits(floatValue.floatValue())
                        == Float.floatToRawIntBits(other.floatValue.floatValue());
            }
            return Double.doubleToRawLongBits(floatValue)
                    == Double.doubleToRawLongBits(other.floatValue);
        }

        @Override
        public int hashCode() {
            if (numericType.isIntegral()) {
                return Objects.hash(numericType, intValue);
            }
            long bits = numericType == FloatingPointType.FLOAT
                    ? Float.floatToRawIntBits(floatValue.floatValue())
                    : Double.doubleToRawLongBits(floatValue);
            return Objects.hash(numericType, bits);
        }

        private static String defaultLexeme(NumericType type, BigInteger i, Double f) {
            if (type instanceof FloatingPointType fp) {
                return fp == FloatingPointType.FLOAT ? Float.toString(f.floatValue()) + "f" : Double.toString(f);
            }
            return type == IntegerType.LONG ? i + "L" : i.toString();
        }
    }

    /** Compiler-generated SSA-like temporary ({@code t0}, {@code t1}, ...). */
    record TempOperand(String name, int id, NumericType numericType) implements TacOperand {
        public TempOperand {
            if (name == null || name.isBlank()) {
                throw new IllegalArgumentException("Temp name must not be blank");
            }
            if (id < 0) {
                throw new IllegalArgumentException("Temp id must be >= 0");
            }
            Objects.requireNonNull(numericType, "numericType must not be null");
        }

        @Override
        public Optional<NumericType> type() {
            return Optional.of(numericType);
        }

        @Override
        public String format() {
            return name;
        }

        @Override
        public Optional<String> storageKey() {
            return Optional.of("temp:" + name);
        }
    }

    /** Named Java variable scoped uniquely via {@code scopedId}. */
    record VariableOperand(
            String name,
            String scopedId,
            NumericType numericType,
            boolean rootScope) implements TacOperand {

        public VariableOperand {
            if (name == null || name.isBlank()) {
                throw new IllegalArgumentException("Variable name must not be blank");
            }
            if (scopedId == null || scopedId.isBlank()) {
                scopedId = name;
            }
            Objects.requireNonNull(numericType, "numericType must not be null");
        }

        @Override
        public Optional<NumericType> type() {
            return Optional.of(numericType);
        }

        @Override
        public String format() {
            return scopedId;
        }

        @Override
        public Optional<String> storageKey() {
            return Optional.of("var:" + scopedId);
        }
    }

    /** Basic-block or branch target label. */
    record LabelOperand(String label) implements TacOperand {
        public LabelOperand {
            if (label == null || label.isBlank()) {
                throw new IllegalArgumentException("Label must not be blank");
            }
        }

        @Override
        public Optional<NumericType> type() {
            return Optional.empty();
        }

        @Override
        public String format() {
            return label;
        }
    }
}
