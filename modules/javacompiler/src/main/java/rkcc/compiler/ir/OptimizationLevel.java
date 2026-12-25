package rkcc.compiler.ir;

/**
 * Optimization level controlling optional IR and backend optimization passes.
 */
public enum OptimizationLevel {
    /** No IR or peephole optimizations ({@code -O0}, default). */
    NONE,
    /** Standard TAC-level and peephole optimizations ({@code -O1}). */
    STANDARD;

    public boolean isEnabled() {
        return this != NONE;
    }
}
