package compiler.nativecode.build;

import compiler.nativecode.NativeBuildResult;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

/**
 * Assembles, links, and optionally runs generated NASM code.
 * Only build assembly you trust: NASM can include other files and --run executes the program.
 */
public final class NativeBuilder {
    private static final long MAX_ASSEMBLY_BYTES = 5L * 1024 * 1024;

    private final NativeToolchain toolchain;
    private final NativeProcessRunner processRunner;

    public NativeBuilder() {
        toolchain = NativeToolchain.detect();
        processRunner = new NativeProcessRunner();
    }

    public NativeBuildResult build(Path input, Path output, boolean runProgram) throws IOException, InterruptedException {
        if (input == null || output == null) {
            throw new IllegalArgumentException("Input and output paths are required");
        }
        if (!toolchain.isAvailable()) {
            throw new IllegalStateException(toolchain.getSummary());
        }
        input = input.toAbsolutePath().normalize();
        output = output.toAbsolutePath().normalize();
        if (!Files.isRegularFile(input)) {
            throw new IllegalArgumentException("Assembly file not found: " + input);
        }
        if (input.equals(output) || (Files.exists(output) && Files.isSameFile(input, output))) {
            throw new IllegalArgumentException("Output must not replace the assembly input.");
        }
        checkOutputPath(output);
        if (Files.size(input) > MAX_ASSEMBLY_BYTES) {
            throw new IllegalArgumentException("Assembly file is too large (limit 5 MB): " + input);
        }

        String assembly = Files.readString(input, StandardCharsets.UTF_8);
        boolean useGcc = requiresGcc(assembly);
        if (useGcc && toolchain.getGccVersion() == null) {
            throw new IllegalStateException("This assembly needs GCC. " + toolchain.gccHelp());
        }
        if (useGcc && !hasDirective(assembly, "global main")) {
            throw new IllegalArgumentException("Assembly that uses GCC must export 'main'.");
        }
        if (!useGcc && !hasDirective(assembly, "global _start")) {
            throw new IllegalArgumentException("Assembly must export 'main' (GCC) or '_start' (ld).");
        }

        if (output.getParent() != null) Files.createDirectories(output.getParent());
        StringBuilder log = new StringBuilder();
        Path work = Files.createTempDirectory("rkcc-native-");
        try {
            Path object = work.resolve("program.o");
            runStage("NASM", toolchain.makeCommand("nasm", "-f", "elf64",
                            toolchain.toExecutionPath(input.toString()), "-o", toolchain.toExecutionPath(object.toString())),
                    Duration.ofSeconds(20), log);

            List<String> linkCommand;
            if (useGcc) {
                linkCommand = toolchain.makeCommand("gcc", "-no-pie", toolchain.toExecutionPath(object.toString()),
                        "-lm", "-o", toolchain.toExecutionPath(output.toString()));
            } else {
                linkCommand = toolchain.makeCommand("ld", toolchain.toExecutionPath(object.toString()),
                        "-o", toolchain.toExecutionPath(output.toString()));
            }
            runStage(useGcc ? "GCC linker" : "GNU ld", linkCommand, Duration.ofSeconds(20), log);

            if (!runProgram) {
                return new NativeBuildResult(output, log.toString(), false, 0, "", "");
            }
            NativeProcessResult result = processRunner.run(toolchain.makeCommand(toolchain.toExecutionPath(output.toString())),
                    Duration.ofSeconds(10));
            if (result.isTimedOut()) {
                throw new IllegalStateException("Program timed out.");
            }
            return new NativeBuildResult(output, log.toString(), true, result.getExitCode(),
                    result.getOutput(), result.getError());
        } finally {
            deleteFolder(work);
        }
    }

    private void checkOutputPath(Path output) {
        if (Files.isDirectory(output)) {
            throw new IllegalArgumentException("Output is a directory: " + output);
        }
        Path fileName = output.getFileName();
        if (fileName == null) {
            throw new IllegalArgumentException("Output must be a file path: " + output);
        }
        String name = fileName.toString().toLowerCase(Locale.ROOT);
        if (name.endsWith(".asm") || name.endsWith(".s") || name.endsWith(".nasm") || name.endsWith(".java")) {
            throw new IllegalArgumentException("Output looks like a source file, refusing to overwrite it: " + output);
        }
    }

    private boolean requiresGcc(String assembly) {
        for (String line : assembly.split("\\R")) {
            String[] words = getWords(line);
            if (words.length > 1 && words[0].equalsIgnoreCase("global")
                    && words[1].equalsIgnoreCase("main")) return true;
            if (words.length > 1 && words[0].equalsIgnoreCase("extern")) return true;
        }
        return false;
    }

    private boolean hasDirective(String assembly, String directive) {
        String[] expected = directive.split("\\s+");
        for (String line : assembly.split("\\R")) {
            String[] words = getWords(line);
            if (words.length >= expected.length) {
                boolean match = true;
                for (int i = 0; i < expected.length; i++) {
                    if (!words[i].equalsIgnoreCase(expected[i])) match = false;
                }
                if (match) return true;
            }
        }
        return false;
    }

    private String[] getWords(String line) {
        int comment = line.indexOf(';');
        String text = comment >= 0 ? line.substring(0, comment) : line;
        text = text.trim();
        return text.isEmpty() ? new String[0] : text.split("\\s+");
    }

    private void runStage(String name, List<String> command, Duration timeout, StringBuilder log)
            throws IOException, InterruptedException {
        NativeProcessResult result = processRunner.run(command, timeout);
        String output = result.getOutput() + result.getError();
        log.append(name).append(" exit code: ").append(result.isTimedOut() ? "timeout" : result.getExitCode()).append('\n');
        if (!output.isBlank()) {
            log.append(output);
            if (!output.endsWith("\n")) log.append('\n');
        }
        if (result.isTimedOut()) {
            throw new IllegalStateException(name + " timed out.");
        }
        if (result.getExitCode() != 0) {
            throw new IllegalStateException(name + " failed (exit code " + result.getExitCode() + ")."
                    + (output.isBlank() ? "" : "\n" + output.trim()));
        }
    }

    private void deleteFolder(Path folder) {
        try (Stream<Path> paths = Files.walk(folder)) {
            paths.sorted(Comparator.reverseOrder()).forEach(path -> {
                try { Files.deleteIfExists(path); } catch (IOException ignored) { }
            });
        } catch (IOException ignored) { }
    }
}