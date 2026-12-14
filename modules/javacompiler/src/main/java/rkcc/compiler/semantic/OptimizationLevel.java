package rkcc.compiler.semantic;

/**
 * Controls the optimization passes applied during semantic lowering and x86-64 code generation.
 */
public enum OptimizationLevel {
    /** No optimizations ({@code -O0}); preserves unoptimized lowering and instruction sequences. */
    NONE,
    /** Standard optimizations ({@code -O1}): IR constant/algebraic/DCE passes, immediate lowering, and peephole pass. */
    STANDARD;

    /**
     * Returns {@code true} when optimization passes are active.
     */
    public boolean isEnabled() {
        return this != NONE;
    }
}
