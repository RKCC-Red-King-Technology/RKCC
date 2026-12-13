package rkcc.compiler.types;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class BooleanTypeTest {
    @Test
    void describesBooleanStorageAndAssignmentCompatibility() {
        assertEquals("boolean", BooleanType.BOOLEAN.typeName());
        assertEquals(TypeCategory.BOOLEAN, BooleanType.BOOLEAN.category());
        assertEquals(1, BooleanType.BOOLEAN.byteSize());
        assertFalse(BooleanType.BOOLEAN.isSigned());
        assertTrue(BooleanType.BOOLEAN.isPrimitive());
        assertTrue(BooleanType.BOOLEAN.isAssignableTo(BooleanType.BOOLEAN));
        assertFalse(BooleanType.BOOLEAN.isAssignableTo(IntegerType.INT));
    }
}
