package compiler.nativecode.build;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/** Runs assembler, linker, and program commands with time limits. */
final class NativeProcessRunner {
    private static final int MAX_OUTPUT_BYTES = 1024 * 1024;

    public NativeProcessResult run(List<String> command, Duration timeout)
            throws IOException, InterruptedException {
        if (command == null || command.isEmpty()) {
            throw new IllegalArgumentException("Command is required");
        }

        Process process = new ProcessBuilder(new ArrayList<String>(command)).start();
        try {
            try { process.getOutputStream().close(); } catch (IOException ignored) { }

            ByteArrayOutputStream output = new ByteArrayOutputStream();
            ByteArrayOutputStream error = new ByteArrayOutputStream();
            Thread reader = new Thread(() -> readOutput(process.getInputStream(), output));
            Thread errorReader = new Thread(() -> readOutput(process.getErrorStream(), error));
            reader.setDaemon(true);
            errorReader.setDaemon(true);
            reader.start();
            errorReader.start();

            boolean finished = process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS);
            if (!finished) {
                process.destroyForcibly();
                process.waitFor(2, TimeUnit.SECONDS);
            }
            reader.join(2000);
            errorReader.join(2000);
            return new NativeProcessResult(finished ? process.exitValue() : -1,
                    output.toString(StandardCharsets.UTF_8), error.toString(StandardCharsets.UTF_8), !finished);
        } finally {
            if (process.isAlive()) process.destroyForcibly();
        }
    }

    private void readOutput(InputStream input, ByteArrayOutputStream output) {
        byte[] buffer = new byte[8192];
        try (input) {
            int count;
            while ((count = input.read(buffer)) != -1) {
                int room = MAX_OUTPUT_BYTES - output.size();
                if (room > 0) output.write(buffer, 0, Math.min(room, count));
            }
        } catch (IOException ignored) { }
    }
}
