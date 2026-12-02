package rkcc.compiler.codegen;

import java.util.ArrayList;
import java.util.List;

/** Hands out and frees temporary x86-64 SSE/SSE2 XMM registers for floating-point expressions. */
public class XmmRegisterAllocator {
    // Keep xmm0-xmm3 out of the scratch pool so they are always available for
    // libm / printf ABI arguments, conversions, and comparison temporaries.
    private static final List<String> SCRATCH_POOL = List.of(
            "xmm4", "xmm5", "xmm6", "xmm7", "xmm8", "xmm9",
            "xmm10", "xmm11", "xmm12", "xmm13", "xmm14", "xmm15"
    );

    private final List<String> freeRegisters = new ArrayList<>(SCRATCH_POOL);
    private final List<String> usedRegisters = new ArrayList<>();

    public String allocate() {
        if (freeRegisters.isEmpty()) {
            throw new AssemblyException("Expression too complex: out of temporary XMM registers");
        }
        String reg = freeRegisters.remove(0);
        usedRegisters.add(reg);
        return reg;
    }

    public void free(String reg) {
        if (!usedRegisters.remove(reg)) {
            throw new AssemblyException("XMM register is not currently allocated: " + reg);
        }
        freeRegisters.add(0, reg);
    }

    public void assertAllFree() {
        if (!usedRegisters.isEmpty()) {
            throw new AssemblyException("Temporary XMM register leak detected: " + usedRegisters);
        }
    }

    public int availableCount() {
        return freeRegisters.size();
    }

    public List<String> usedRegisters() {
        return List.copyOf(usedRegisters);
    }
}
