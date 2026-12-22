package compiler.nativecode;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

public class JavaReferenceRunner {
    public ReferenceResult run(String statements, String lastVariable) throws IOException, InterruptedException {
        return runSource(statements + "\nSystem.out.println(" + lastVariable + ");\n"
                + "System.exit((int) (" + lastVariable + " & 255));");
    }

    public ReferenceResult runProgram(String statements) throws IOException, InterruptedException {
        return runSource(statements);
    }

    public ReferenceResult runMethods(String methods, String main) throws IOException, InterruptedException {
        return runSource(main, methods);
    }

    private ReferenceResult runSource(String body) throws IOException, InterruptedException {
        return runSource(body, "");
    }

    private ReferenceResult runSource(String body, String methods) throws IOException, InterruptedException {
        Path folder = Files.createTempDirectory("rkcc-java-reference-");
        try {
            String source = "public class ReferenceProgram { public static void main(String[] args) {\n"
                    + body + "\n}\n" + methods + "\n}\n";
            Path file = folder.resolve("ReferenceProgram.java");
            Files.writeString(file, source);
            String suffix = System.getProperty("os.name").startsWith("Windows") ? ".exe" : "";
            Path bin = Path.of(System.getProperty("java.home"), "bin");
            Process compile = new ProcessBuilder(bin.resolve("javac" + suffix).toString(), "--release", "17", file.toString())
                    .redirectErrorStream(true).redirectOutput(folder.resolve("compile.log").toFile()).start();
            if (!compile.waitFor(20, TimeUnit.SECONDS)) {
                compile.destroyForcibly();
                throw new IOException("Java compilation timed out");
            }
            if (compile.exitValue() != 0) throw new IOException(Files.readString(folder.resolve("compile.log")));
            Process run = new ProcessBuilder(bin.resolve("java" + suffix).toString(), "-cp", folder.toString(), "ReferenceProgram")
                    .redirectOutput(folder.resolve("stdout").toFile())
                    .redirectError(folder.resolve("stderr").toFile()).start();
            if (!run.waitFor(10, TimeUnit.SECONDS)) {
                run.destroyForcibly();
                throw new IOException("Java program timed out");
            }
            return new ReferenceResult(run.exitValue(), Files.readString(folder.resolve("stdout")),
                    Files.readString(folder.resolve("stderr")));
        } finally {
            deleteFolder(folder);
        }
    }

    private void deleteFolder(Path folder) throws IOException {
        try (var files = Files.list(folder)) {
            for (Path file : files.toList()) Files.deleteIfExists(file);
        }
        Files.deleteIfExists(folder);
    }
}
