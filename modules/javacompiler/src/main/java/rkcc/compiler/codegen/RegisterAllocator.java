package rkcc.compiler.codegen;

import java.util.ArrayList;
import java.util.List;
import rkcc.compiler.types.IntegerType;

/** Hands out and frees temporary x86-64 registers for expression evaluation. */
public class RegisterAllocator {
    // Keep rax, rcx, and rdx out of the scratch pool because idiv, cdq/cqo,
    // variable shifts (cl), and syscalls use them directly.
    private static final List<String> SCRATCH_POOL = List.of(
            "rbx", "rsi", "rdi", "r8", "r9", "r10", "r11", "r12", "r13", "r14", "r15"
    );

    private final List<String> freeRegisters = new ArrayList<>(SCRATCH_POOL);
    private final List<String> usedRegisters = new ArrayList<>();

    public String allocate() {
        if (freeRegisters.isEmpty()) {
            throw new AssemblyException("Expression too complex: out of temporary registers");
        }
        String reg = freeRegisters.remove(0);
        usedRegisters.add(reg);
        return reg;
    }

    public void free(String reg) {
        if (!usedRegisters.remove(reg)) {
            throw new AssemblyException("Register is not currently allocated: " + reg);
        }
        freeRegisters.add(0, reg);
    }

    public void assertAllFree() {
        if (!usedRegisters.isEmpty()) {
            throw new AssemblyException("Temporary register leak detected: " + usedRegisters);
        }
    }

    public int availableCount() {
        return freeRegisters.size();
    }

    public List<String> usedRegisters() {
        return List.copyOf(usedRegisters);
    }

    public static String reg64(String reg) {
        return reg;
    }

    public static String reg32(String reg) {
        return switch (reg) {
            case "rax" -> "eax";
            case "rbx" -> "ebx";
            case "rcx" -> "ecx";
            case "rdx" -> "edx";
            case "rsi" -> "esi";
            case "rdi" -> "edi";
            default -> reg + "d";
        };
    }

    public static String reg16(String reg) {
        return switch (reg) {
            case "rax" -> "ax";
            case "rbx" -> "bx";
            case "rcx" -> "cx";
            case "rdx" -> "dx";
            case "rsi" -> "si";
            case "rdi" -> "di";
            default -> reg + "w";
        };
    }

    public static String reg8(String reg) {
        return switch (reg) {
            case "rax" -> "al";
            case "rbx" -> "bl";
            case "rcx" -> "cl";
            case "rdx" -> "dl";
            case "rsi" -> "sil";
            case "rdi" -> "dil";
            default -> reg + "b";
        };
    }

    public static String forType(String reg, IntegerType type) {
        return switch (type) {
            case BYTE -> reg8(reg);
            case SHORT, CHAR -> reg16(reg);
            case INT -> reg32(reg);
            case LONG -> reg64(reg);
        };
    }
}
