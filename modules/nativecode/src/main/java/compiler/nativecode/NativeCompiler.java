package compiler.nativecode;

import compiler.nativecode.build.NativeBuilder;
import compiler.nativecode.codegen.NativeAssemblyGenerator;
import compiler.nativecode.tree.BinaryExpression;
import compiler.nativecode.tree.IntegerValue;
import compiler.nativecode.tree.NativeExpression;
import compiler.nativecode.tree.NativeProgram;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

/** Main class that connects code generation with the native build tools. */
public class NativeCompiler {
    private final NativeAssemblyGenerator codegen;
    private NativeBuilder builder;

    public NativeCompiler() {
        codegen = new NativeAssemblyGenerator();
    }

    public String generateAssembly(NativeExpression expression) {
        return codegen.generate(expression);
    }

    public String generateAssembly(NativeProgram program) {
        return codegen.generate(program);
    }

    public NativeBuildResult build(Path assembly, Path executable, boolean run) throws IOException, InterruptedException {
        if (assembly == null || executable == null) {
            throw new IllegalArgumentException("Assembly and executable paths are required");
        }
        if (builder == null) builder = new NativeBuilder();
        return builder.build(assembly, executable, run);
    }

    public static void main(String[] args) {
        try {
            new NativeCompiler().start(args);
        } catch (Exception ex) {
            String message = ex.getMessage() == null ? ex.toString() : ex.getMessage();
            System.err.println("Native compiler error: " + message);
            System.exit(1);
        }
    }

    private void start(String[] args) throws IOException, InterruptedException {
        if (args.length == 0 || args[0].equals("--help")) {
            showUsage();
            return;
        }

        boolean demo = false;
        boolean run = false;
        Path assembly = null;
        Path executable = null;
        for (int i = 0; i < args.length; i++) {
            if (args[i].equals("--demo") || args[i].equals("--input")) {
                if (i + 1 >= args.length || args[i + 1].startsWith("--")) {
                    throw new IllegalArgumentException("Missing path after " + args[i]);
                }
                if (assembly != null) {
                    throw new IllegalArgumentException("Use only one of --demo or --input.\n" + usage());
                }
                demo = args[i].equals("--demo");
                assembly = Path.of(args[++i]);
            } else if (args[i].equals("--output")) {
                if (i + 1 >= args.length || args[i + 1].startsWith("--")) {
                    throw new IllegalArgumentException("Missing path after --output");
                }
                executable = Path.of(args[++i]);
            } else if (args[i].equals("--run")) {
                run = true;
            } else {
                throw new IllegalArgumentException("Unknown option: " + args[i]);
            }
        }
        if (assembly == null) {
            throw new IllegalArgumentException("Choose --demo or --input.\n" + usage());
        }

        assembly = assembly.toAbsolutePath().normalize();
        if (assembly.getFileName() == null) {
            throw new IllegalArgumentException("Assembly path must point to a file.");
        }
        if (executable == null) {
            executable = defaultExecutable(assembly);
        } else {
            executable = executable.toAbsolutePath().normalize();
        }

        if (demo) {
            String name = assembly.getFileName().toString().toLowerCase(Locale.ROOT);
            if (!name.endsWith(".asm")) {
                throw new IllegalArgumentException("The --demo path must be a .asm file: " + assembly);
            }
            if (Files.isDirectory(assembly)) {
                throw new IllegalArgumentException("Path is a directory: " + assembly);
            }
            if (assembly.equals(executable)) {
                throw new IllegalArgumentException("Output must not replace the assembly input.");
            }
            NativeExpression expression = new BinaryExpression("*",
                    new BinaryExpression("+", new IntegerValue(17), new IntegerValue(25)),
                    new IntegerValue(2));
            if (assembly.getParent() != null) Files.createDirectories(assembly.getParent());
            Files.writeString(assembly, generateAssembly(expression), StandardCharsets.UTF_8);
            System.out.println("Generated assembly: " + assembly);
        }

        NativeBuildResult result = build(assembly, executable, run);
        System.out.print(result.getLog());
        System.out.println("Executable created: " + result.getExecutable());
        if (result.isProgramRun()) {
            System.out.println("Program exit code: " + result.getProgramExitCode());
            System.out.print(result.getProgramOutput());
            System.err.print(result.getProgramError());
        }
    }

    private Path defaultExecutable(Path assembly) {
        String original = assembly.getFileName().toString();
        String name = original.replaceFirst("(?i)\\.asm$", "");
        if (name.isEmpty()) name = "program";
        if (System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win")) {
            name += ".elf";
        } else if (name.equals(original)) {
            name += ".out";
        }
        return assembly.resolveSibling(name);
    }

    private void showUsage() {
        System.out.println(usage());
    }

    private String usage() {
        return "Usage:\n"
                + "  NativeCompiler --demo <output.asm> [--output <executable>] [--run]\n"
                + "  NativeCompiler --input <program.asm> [--output <executable>] [--run]";
    }
}
