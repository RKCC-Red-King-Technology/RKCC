package compiler.nativecode;

class ReferenceResult {
    private final int exitCode;
    private final String output;
    private final String error;

    ReferenceResult(int exitCode, String output, String error) {
        this.exitCode = exitCode;
        this.output = output;
        this.error = error;
    }

    int getExitCode() {
        return exitCode;
    }

    String getOutput() {
        return output;
    }

    String getError() {
        return error;
    }
}
