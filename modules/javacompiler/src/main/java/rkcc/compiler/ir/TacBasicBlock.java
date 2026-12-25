package rkcc.compiler.ir;

import java.util.List;
import java.util.Objects;

/**
 * Immutable basic block containing a contiguous slice of {@link TacInstruction}s.
 */
public record TacBasicBlock(
        String id,
        int index,
        List<TacInstruction> instructions,
        boolean entry,
        boolean exit) {

    public TacBasicBlock {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("Basic block id must not be blank");
        }
        if (index < 0) {
            throw new IllegalArgumentException("Basic block index must be >= 0");
        }
        instructions = List.copyOf(Objects.requireNonNull(instructions, "instructions must not be null"));
    }
}
