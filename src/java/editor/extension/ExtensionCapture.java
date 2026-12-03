package extension;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/** Job: ask VS Code for its installed extensions and turn the answer into a list. */
public class ExtensionCapture {

    private static final int TIMEOUT_SECONDS = 30;

    private final List<ExtensionInfo> extensions = new ArrayList<>();
    private String message = "Not captured yet";

    public boolean capture() {
        extensions.clear();
        File output = null;

        try {

            output = File.createTempFile("vscode-extensions", ".txt");

            ProcessBuilder builder = new ProcessBuilder(buildCommand());
            builder.redirectErrorStream(true);
            builder.redirectOutput(output);
            Process process = builder.start();

            if (!process.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                message = "VS Code did not answer within " + TIMEOUT_SECONDS + " seconds.";
                return false;
            }

            int exitCode = process.exitValue();

            if (exitCode != 0) {
                message = "VS Code failed (exit code " + exitCode
                        + "). Is it installed, with the 'code' command on PATH?";
                return false;
            }

            String text = new String(Files.readAllBytes(output.toPath()), StandardCharsets.UTF_8);
            List<String> lines = new ArrayList<>();

            for (String line : text.split("\\r?\\n")) {
                line = line.trim();

                if (!line.isEmpty()) {
                    lines.add(line);
                }
            }
            readLines(lines);
        }
        catch (IOException e) {
            message = "Could not run VS Code. Install it and add the 'code' command to PATH.";
            return false;
        }
        catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            message = "Capture was interrupted.";
            return false;
        }
        finally {
            if (output != null) {
                output.delete();
            }
        }

        if (extensions.isEmpty()) {
            message = "VS Code returned no extensions.";
            return false;
        }
        message = "Captured " + extensions.size() + " extensions.";
        return true;
    }

    private String[] buildCommand() {
        String os = System.getProperty("os.name").toLowerCase();

        if (os.contains("win")) {
            return new String[] {"cmd", "/c", "code", "--list-extensions", "--show-versions"};
        }
        return new String[] {"code", "--list-extensions", "--show-versions"};
    }

    private void readLines(List<String> lines) {
        for (String line : lines) {
            if (!line.matches("[A-Za-z0-9_-]+(\\.[A-Za-z0-9_-]+)+(@[A-Za-z0-9._+-]+)?")) {
                continue;
            }
            int at = line.indexOf('@');
            if (at == -1) {
                extensions.add(new ExtensionInfo(line, ""));
            }
            else {
                extensions.add(new ExtensionInfo(line.substring(0, at), line.substring(at + 1)));
            }
        }
    }
    public List<ExtensionInfo> getExtensions() {
        return new ArrayList<>(extensions);
    }
    public String getMessage() {
        return message;
    }
}