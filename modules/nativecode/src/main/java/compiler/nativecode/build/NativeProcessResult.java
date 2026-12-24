package compiler.nativecode.build;

/** Stores the result of one assembler, linker, or program process. */
final class NativeProcessResult {
    private final int exitCode;
    private final String output;
    private final String error;
    private final boolean timedOut;

    public NativeProcessResult(int exitCode, String output, String error, boolean timedOut) {
        this.exitCode = exitCode;
        this.output = output == null ? "" : output;
        this.error = error == null ? "" : error;
        this.timedOut = timedOut;
    }

    public int getExitCode() {
        return exitCode;
    }
    public String getOutput() {
        return output;
    }
    public String getError() {
        return error;
    }
    public boolean isTimedOut() {
        return timedOut;
    }
}