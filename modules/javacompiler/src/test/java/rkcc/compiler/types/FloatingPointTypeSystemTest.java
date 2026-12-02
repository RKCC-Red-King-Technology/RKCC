package rkcc.compiler.types;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigInteger;
import org.junit.jupiter.api.Test;

/**
 * Verifies IEEE 754 descriptors ({@link FloatingPointType}), Java binary numeric
 * promotion ({@link NumericTypePromotion}), conversions ({@link NumericConversion}),
 * and literal bounds checking ({@link FloatingPointLiteralParser}).
 */
class FloatingPointTypeSystemTest {

    @Test
    void validatesFloatingPointDescriptorsAndNumericTypeContract() {
        NumericType f = FloatingPointType.FLOAT;
        NumericType d = FloatingPointType.DOUBLE;

        assertEquals("float", f.typeName());
        assertEquals(TypeCategory.FLOATING_POINT, f.category());
        assertEquals(4, f.byteSize());
        assertEquals(32, f.bitWidth());
        assertTrue(f.isSigned());
        assertTrue(f.isPrimitive());
        assertTrue(f.isFloatingPoint());
        assertFalse(f.isIntegral());
        assertTrue(f.isAssignableTo(FloatingPointType.DOUBLE));

        assertEquals("double", d.typeName());
        assertEquals(8, d.byteSize());
        assertEquals(64, d.bitWidth());
        assertFalse(d.isAssignableTo(FloatingPointType.FLOAT));
        assertTrue(IntegerType.INT.isAssignableTo(FloatingPointType.FLOAT));
        assertTrue(IntegerType.LONG.isAssignableTo(FloatingPointType.DOUBLE));
    }

    @Test
    void implementsJavaBinaryAndUnaryNumericPromotion() {
        assertEquals(FloatingPointType.DOUBLE, NumericTypePromotion.binary(FloatingPointType.FLOAT, FloatingPointType.DOUBLE));
        assertEquals(FloatingPointType.DOUBLE, NumericTypePromotion.binary(IntegerType.LONG, FloatingPointType.DOUBLE));
        assertEquals(FloatingPointType.FLOAT, NumericTypePromotion.binary(IntegerType.LONG, FloatingPointType.FLOAT));
        assertEquals(FloatingPointType.FLOAT, NumericTypePromotion.binary(IntegerType.BYTE, FloatingPointType.FLOAT));
        assertEquals(IntegerType.LONG, NumericTypePromotion.binary(IntegerType.INT, IntegerType.LONG));
        assertEquals(IntegerType.INT, NumericTypePromotion.binary(IntegerType.BYTE, IntegerType.CHAR));

        assertEquals(FloatingPointType.FLOAT, NumericTypePromotion.unary(FloatingPointType.FLOAT));
        assertEquals(FloatingPointType.DOUBLE, NumericTypePromotion.unary(FloatingPointType.DOUBLE));
        assertEquals(IntegerType.INT, NumericTypePromotion.unary(IntegerType.SHORT));
    }

    @Test
    void evaluatesJavaNarrowingAndSaturationConversions() {
        assertTrue(NumericConversion.canWiden(IntegerType.BYTE, FloatingPointType.FLOAT));
        assertTrue(NumericConversion.canWiden(FloatingPointType.FLOAT, FloatingPointType.DOUBLE));
        assertFalse(NumericConversion.canWiden(FloatingPointType.DOUBLE, FloatingPointType.FLOAT));
        assertFalse(NumericConversion.isAssignmentCompatible(FloatingPointType.DOUBLE, FloatingPointType.FLOAT, null));

        // Saturation & NaN per JLS 5.1.3
        assertEquals(BigInteger.ZERO, NumericConversion.castFloatingToIntegral(Double.NaN, IntegerType.INT));
        assertEquals(BigInteger.ZERO, NumericConversion.castFloatingToIntegral(Double.NaN, IntegerType.LONG));
        assertEquals(BigInteger.valueOf(Integer.MAX_VALUE),
                NumericConversion.castFloatingToIntegral(Double.POSITIVE_INFINITY, IntegerType.INT));
        assertEquals(BigInteger.valueOf(Integer.MIN_VALUE),
                NumericConversion.castFloatingToIntegral(Double.NEGATIVE_INFINITY, IntegerType.INT));
        assertEquals(BigInteger.valueOf(Long.MAX_VALUE),
                NumericConversion.castFloatingToIntegral(1e30, IntegerType.LONG));
        assertEquals(BigInteger.valueOf(Long.MIN_VALUE),
                NumericConversion.castFloatingToIntegral(-1e30, IntegerType.LONG));

        // Narrowing to small integral types: double -> int (saturate) -> low bits
        assertEquals(BigInteger.valueOf(-126), NumericConversion.castFloatingToIntegral(130.5, IntegerType.BYTE));
        assertEquals(BigInteger.valueOf(-32768), NumericConversion.castFloatingToIntegral(32768.0, IntegerType.SHORT));
        assertEquals(BigInteger.valueOf(65), NumericConversion.castFloatingToIntegral(65.9, IntegerType.CHAR));
        assertEquals(BigInteger.valueOf(0), NumericConversion.castFloatingToIntegral(-0.9, IntegerType.CHAR));
    }

    @Test
    void parsesDecimalAndHexFloatingLiteralsWithRangeChecks() {
        FloatingPointLiteralParser parser = new FloatingPointLiteralParser();

        var f = parser.parse("4.2f");
        assertEquals(FloatingPointType.FLOAT, f.type());
        assertEquals(Float.floatToRawIntBits(4.2f), (int) f.rawBits());

        var d = parser.parse("1_000.25");
        assertEquals(FloatingPointType.DOUBLE, d.type());
        assertEquals(1000.25, d.doubleValue());

        var hexF = parser.parse("0x1.8p2f");
        assertEquals(FloatingPointType.FLOAT, hexF.type());
        assertEquals(6.0f, hexF.floatValue());

        var hexD = parser.parse("0x1.0p3");
        assertEquals(FloatingPointType.DOUBLE, hexD.type());
        assertEquals(8.0, hexD.doubleValue());

        assertEquals(0.0, parser.parse("0.0").doubleValue());
        assertEquals(0.0f, parser.parse("0.0f").floatValue());
        assertEquals(Float.MIN_VALUE, parser.parse("1.4e-45f").floatValue());
        assertEquals(Double.MIN_VALUE, parser.parse("4.9e-324").doubleValue());

        // JLS 3.10.2 literal overflow & underflow-to-zero rejection
        assertThrows(IllegalArgumentException.class, () -> parser.parse("1e39f"));
        assertThrows(IllegalArgumentException.class, () -> parser.parse("1e-50f"));
        assertThrows(IllegalArgumentException.class, () -> parser.parse("1e309"));
        assertThrows(IllegalArgumentException.class, () -> parser.parse("1e-325"));
    }
}
