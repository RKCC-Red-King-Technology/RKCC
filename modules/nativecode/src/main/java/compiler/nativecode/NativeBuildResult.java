package compiler.nativecode;

import java.nio.file.Path;

/** What a successful build produced. Nothing here is printed to the console. */
public final class NativeBuildResult {
    private final Path executable;
    private final String log;
    private final boolean programRun;
    private final int programExitCode;
    private final String programOutput;
    private final String programError;

    public NativeBuildResult(Path executable, String log, boolean programRun, int programExitCode,
            String programOutput, String programError) {
        this.executable = executable;
        this.log = log;
        this.programRun = programRun;
        this.programExitCode = programExitCode;
        this.programOutput = programOutput;
        this.programError = programError;
    }

    public Path getExecutable() {
        return executable;
    }
    public String getLog() {
        return log;
    }
    public boolean isProgramRun() {
        return programRun;
    }
    public int getProgramExitCode() {
        return programExitCode;
    }
    public String getProgramOutput() {
        return programOutput;
    }
    public String getProgramError() {
        return programError;
    }
}
