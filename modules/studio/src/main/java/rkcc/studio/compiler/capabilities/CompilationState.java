package rkcc.studio.compiler.capabilities;

/**
 * Explicit observable lifecycle state of a compiler, execution, or benchmark workflow.
 */
public enum CompilationState {
    IDLE("Idle"),
    VALIDATING("Validating"),
    COMPILING("Compiling"),
    ASSEMBLING("Assembling"),
    LINKING("Linking"),
    RUNNING("Running"),
    BENCHMARKING("Benchmarking"),
    COMPLETED("Completed"),
    FAILED("Failed"),
    CANCELLED("Cancelled");

    private final String displayLabel;

    CompilationState(String displayLabel) {
        this.displayLabel = displayLabel;
    }

    public String displayLabel() {
        return displayLabel;
    }

    public boolean isBusy() {
        return this == VALIDATING
            || this == COMPILING
            || this == ASSEMBLING
            || this == LINKING
            || this == RUNNING
            || this == BENCHMARKING;
    }
}
