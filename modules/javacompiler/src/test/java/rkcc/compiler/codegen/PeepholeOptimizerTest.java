package rkcc.compiler.codegen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class PeepholeOptimizerTest {
    private static final PeepholeOptimizer PEEPHOLE = new PeepholeOptimizer();

    @Test
    void eliminatesStoreReloadPairsAcrossCommentsAndForwardsDifferentRegisters() {
        List<String> input = List.of(
                "    ; int a",
                "    mov ebx, 10",
                "    mov dword [v_a], ebx",
                "    ; int b",
                "    mov ebx, dword [v_a]",
                "    mov esi, dword [v_a]",
                "    add ebx, esi"
        );

        List<String> output = PEEPHOLE.optimizeLines(input);
        assertFalse(output.contains("    mov ebx, dword [v_a]"));
        assertFalse(output.contains("    mov esi, dword [v_a]"));
        assertTrue(output.contains("    mov esi, ebx"));
    }

    @Test
    void eliminatesRedundantMovesPushPopAndNoOpArithmetic() {
        List<String> input = List.of(
                "    mov rbx, rbx",
                "    add ebx, 0",
                "    sub rbx, 0",
                "    shl ebx, 0",
                "    imul ebx, ebx, 1",
                "    push r8",
                "    pop r8",
                "    push r9",
                "    pop r10",
                "    mov esi, 0"
        );

        List<String> output = PEEPHOLE.optimizeLines(input);
        assertEquals(List.of(
                "    mov r10, r9",
                "    xor esi, esi"
        ), output);
    }

    @Test
    void removesDeadRegisterWritesWithoutTouchingDependentReads() {
        List<String> input = List.of(
                "    mov ebx, 5",
                "    mov ebx, 42",
                "    mov esi, 7",
                "    mov esi, dword [v_x]",
                "    mov rdi, 3",
                "    mov rdi, rdi"
        );

        List<String> output = PEEPHOLE.optimizeLines(input);
        assertEquals(List.of(
                "    mov ebx, 42",
                "    mov esi, dword [v_x]",
                "    mov rdi, 3"
        ), output);
    }

    @Test
    void respectsLabelAndConditionalJumpBoundaries() {
        List<String> input = List.of(
                "    mov dword [v_a], ebx",
                ".L_target_0:",
                "    mov ebx, dword [v_a]",
                "    mov eax, 0",
                "    jz .L_done_1",
                "    jmp .L_done_1",
                ".L_done_1:"
        );

        List<String> output = PEEPHOLE.optimizeLines(input);
        // Must NOT eliminate reload across .L_target_0: and must NOT convert mov eax, 0 before jz
        // Must remove redundant jmp .L_done_1 immediately before .L_done_1:
        assertTrue(output.contains("    mov ebx, dword [v_a]"));
        assertTrue(output.contains("    mov eax, 0"));
        assertFalse(output.contains("    jmp .L_done_1"));
    }
}
