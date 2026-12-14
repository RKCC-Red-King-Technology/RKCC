package rkcc.compiler.semantic;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;
import rkcc.compiler.types.BooleanType;
import rkcc.compiler.types.IntegerType;

class SymbolTableTest {
    @Test void detectsDuplicatesOnlyInCurrentScopeAndResolvesOutward() {
        SymbolTable table = new SymbolTable();
        assertTrue(table.declare("x", IntegerType.INT, null, false));
        assertFalse(table.declare("x", IntegerType.BYTE, null, false));
        table.enterScope();
        assertTrue(table.declare("x", IntegerType.BYTE, null, false));
        assertEquals(IntegerType.BYTE, table.resolve("x").orElseThrow().type());
        table.exitScope();
        assertEquals(IntegerType.INT, table.resolve("x").orElseThrow().type());
        assertTrue(table.resolve("missing").isEmpty());
    }

    @Test void preventsExitingGlobalScope() {
        SymbolTable table = new SymbolTable();
        assertThrows(IllegalStateException.class, table::exitScope);
    }

    @Test void storesBooleanSymbolsWithoutNumericCoercion() {
        SymbolTable table = new SymbolTable();
        assertTrue(table.declare("enabled", BooleanType.BOOLEAN, null, false));
        assertEquals(BooleanType.BOOLEAN, table.resolve("enabled").orElseThrow().type());
    }

    @Test void declareLocalRejectsShadowingOfEnclosingLocals() {
        SymbolTable table = new SymbolTable();
        assertTrue(table.declareLocal(new Symbol("x", IntegerType.INT, 0, null, false)));
        table.enterScope();
        assertFalse(table.declareLocal(new Symbol("x", IntegerType.BYTE, 1, null, false)));
        assertTrue(table.declareLocal(new Symbol("y", IntegerType.BYTE, 1, null, false)));
        table.exitScope();
        assertTrue(table.resolve("y").isEmpty());
        table.enterScope();
        assertTrue(table.declareLocal(new Symbol("y", IntegerType.LONG, 1, null, false)));
    }
}
