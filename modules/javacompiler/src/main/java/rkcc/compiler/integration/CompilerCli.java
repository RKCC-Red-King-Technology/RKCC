package rkcc.compiler.integration;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Map;
import rkcc.compiler.codegen.AssemblyExecutionRequest;
import rkcc.compiler.codegen.AssemblyExecutionResult;
import rkcc.compiler.codegen.NativeExecutionException;
import rkcc.compiler.codegen.NativeExecutionService;
import rkcc.compiler.codegen.X86AssemblyGenerator;
import rkcc.compiler.diagnostics.Diagnostic;
import rkcc.compiler.diagnostics.DiagnosticFormatter;
import rkcc.compiler.graph.CallGraph;
import rkcc.compiler.graph.ControlFlowGraph;
import rkcc.compiler.graph.DependencyGraph;
import rkcc.compiler.ir.OptimizationLevel;
import rkcc.compiler.ir.TacFormatter;
import rkcc.compiler.ir.TacProgram;
import rkcc.compiler.lexer.Token;
import rkcc.compiler.semantic.SemanticAnalysisResult;
import rkcc.compiler.semantic.Symbol;
import rkcc.compiler.types.FloatingPointType;

/**
 * Command-line interface for the integrated RKCC JavaCompiler.
 *
 * <p>Executes the real {@link CompilerPipeline}, supports stage inspection
 * ({@code --tokens}, {@code --ast}, {@code --semantic}, {@code --json}),
 * assembly output file generation ({@code --output}), and returns structured
 * exit codes without leaking raw stack traces for user errors.</p>
 */
public final class CompilerCli {

    public static final int EXIT_SUCCESS = 0;
    public static final int EXIT_INVALID_ARGS = 2;
    public static final int EXIT_COMPILATION_ERROR = 3;
    public static final int EXIT_CODEGEN_ERROR = 4;
    public static final int EXIT_IO_ERROR = 5;

    private final CompilerPipeline pipeline;
    private final CompilerStageJsonExporter jsonExporter;
    private final DiagnosticFormatter diagnosticFormatter;

    /**
     * Creates a CLI backed by the default {@link CompilerPipeline}.
     */
    public CompilerCli() {
        this(new CompilerPipeline());
    }

    /**
     * Creates a CLI backed by the supplied {@link CompilerPipeline}.
     */
    public CompilerCli(CompilerPipeline pipeline) {
        if (pipeline == null) {
            throw new IllegalArgumentException("pipeline must not be null");
        }
        this.pipeline = pipeline;
        this.jsonExporter = new CompilerStageJsonExporter();
        this.diagnosticFormatter = new DiagnosticFormatter();
    }

    /**
     * Standard CLI entry point terminating the JVM with the returned exit code.
     */
    public static void main(String[] args) {
        int code = new CompilerCli().run(args, System.out, System.err);
        System.exit(code);
    }

    /**
     * Executes CLI parsing and compilation without calling {@code System.exit},
     * allowing deterministic unit and integration testing.
     *
     * @param args command-line arguments
     * @param out standard output stream
     * @param err standard error stream
     * @return process exit code ({@code 0}, {@code 2}, {@code 3}, {@code 4}, or {@code 5})
     */
    public int run(String[] args, PrintStream out, PrintStream err) {
        if (out == null || err == null) {
            throw new IllegalArgumentException("out and err streams must not be null");
        }
        if (args == null) {
            printUsage(err);
            return EXIT_INVALID_ARGS;
        }

        CliOptions options;
        try {
            options = parseArgs(args);
        } catch (IllegalArgumentException ex) {
            err.println("Argument error: " + ex.getMessage());
            printUsage(err);
            return EXIT_INVALID_ARGS;
        }

        if (options.help) {
            printUsage(out);
            return EXIT_SUCCESS;
        }
        if (options.targetInfo && options.inputFile == null) {
            printTargetInfo(out);
            return EXIT_SUCCESS;
        }
        if (options.inputFile == null) {
            err.println("Argument error: --input <file> is required.");
            printUsage(err);
            return EXIT_INVALID_ARGS;
        }

        Path inputPath = Path.of(options.inputFile);
        String sourceCode;
        try {
            sourceCode = Files.readString(inputPath);
        } catch (IOException ex) {
            err.println("I/O error: Failed to read input file '" + inputPath + "': " + ex.getMessage());
            return EXIT_IO_ERROR;
        }

        String sourceName = inputPath.getFileName() != null
                ? inputPath.getFileName().toString()
                : inputPath.toString();
        CompilationRequest request = new CompilationRequest(
                sourceName,
                sourceCode,
                true,
                X86AssemblyGenerator.TARGET_NAME,
                options.optimizationLevel,
                options.useTacBackend);
        CompilationResult result = pipeline.compile(request);

        if (options.json) {
            out.print(jsonExporter.toJson(result));
            if (!result.success()) {
                return failureExitCode(result);
            }
            return writeAssemblyIfRequested(options, result, out, err);
        }

        if (options.targetInfo) {
            printTargetInfo(out);
        }
        if (options.tokens && !result.tokens().isEmpty()) {
            printTokens(result, out);
        }
        if (options.ast && result.formattedAst().isPresent()) {
            printAst(result, out);
        }
        if (options.semantic && result.semanticResult().isPresent()) {
            printSemantic(result.semanticResult().get(), out);
        }
        if (options.tac && result.tacProgram().isPresent()) {
            printTac(result, out);
        }
        if (options.graphs && result.dependencyGraph().isPresent()) {
            printGraphs(result, out);
        }
        if (options.metrics && result.metrics().isPresent()) {
            printMetrics(result.metrics().get(), out);
        }

        if (!result.diagnostics().isEmpty()) {
            PrintStream diagStream = result.success() ? out : err;
            diagStream.println("Diagnostics for " + inputPath + ":");
            for (Diagnostic diagnostic : result.diagnostics()) {
                diagStream.println(diagnosticFormatter.format(diagnostic, sourceCode));
                diagStream.println();
            }
        }

        if (!result.success()) {
            err.println("Compilation failed at stage: "
                    + result.failedStage().map(CompilationStage::displayName).orElse("Unknown"));
            return failureExitCode(result);
        }

        int writeExit = writeAssemblyIfRequested(options, result, out, err);
        if (writeExit != EXIT_SUCCESS) {
            return writeExit;
        }

        if (options.outputFile == null || options.verbose) {
            out.println("=== GENERATED ASSEMBLY (" + result.targetArchitecture() + ") ===");
            out.print(result.assembly().orElseThrow());
        }
        if (options.runNative) {
            int nativeExit = executeNativeIfRequested(sourceName, result, out, err);
            if (nativeExit != EXIT_SUCCESS) {
                return nativeExit;
            }
        }
        if (options.verbose) {
            out.println("Compilation succeeded for " + inputPath);
        }
        return EXIT_SUCCESS;
    }

    private int writeAssemblyIfRequested(
            CliOptions options,
            CompilationResult result,
            PrintStream out,
            PrintStream err) {
        if (options.outputFile == null) {
            return EXIT_SUCCESS;
        }
        Path outputPath = Path.of(options.outputFile);
        if (Files.isDirectory(outputPath)) {
            err.println("I/O error: Output path '" + outputPath + "' is a directory.");
            return EXIT_IO_ERROR;
        }
        Path tempFile = null;
        try {
            Path parent = outputPath.toAbsolutePath().getParent();
            if (parent != null) {
                Files.createDirectories(parent);
                tempFile = Files.createTempFile(parent, ".rkcc-", ".asm.tmp");
            } else {
                tempFile = Files.createTempFile(".rkcc-", ".asm.tmp");
            }
            Files.writeString(tempFile, result.assembly().orElseThrow(), StandardCharsets.UTF_8);
            Files.move(tempFile, outputPath, StandardCopyOption.REPLACE_EXISTING);
            if (options.verbose || !options.json) {
                out.println("Wrote x86-64 assembly to: " + outputPath);
            }
            return EXIT_SUCCESS;
        } catch (IOException ex) {
            if (tempFile != null) {
                try {
                    Files.deleteIfExists(tempFile);
                } catch (IOException ignored) {
                    // Best-effort cleanup of temp file.
                }
            }
            err.println("I/O error: Failed to write output file '" + outputPath + "': " + ex.getMessage());
            return EXIT_IO_ERROR;
        }
    }

    private static int executeNativeIfRequested(
            String sourceName,
            CompilationResult result,
            PrintStream out,
            PrintStream err) {
        String baseName = sourceName.replaceAll("[^A-Za-z0-9_-]", "_");
        if (baseName.isEmpty()) {
            baseName = "program";
        }
        if (baseName.length() > 64) {
            baseName = baseName.substring(0, 64);
        }
        try {
            NativeExecutionService service = new NativeExecutionService();
            AssemblyExecutionResult execResult = service.execute(
                    new AssemblyExecutionRequest(baseName, result.assembly().orElseThrow()));
            out.println("=== NATIVE EXECUTION (exit=" + execResult.exitCode() + ") ===");
            if (!execResult.stdout().isEmpty()) {
                out.print(execResult.stdout());
            }
            if (!execResult.stderr().isEmpty()) {
                err.print(execResult.stderr());
            }
            return execResult.succeededZeroExit() ? EXIT_SUCCESS : EXIT_CODEGEN_ERROR;
        } catch (NativeExecutionException ex) {
            err.println("Native execution error: " + ex.getMessage());
            return EXIT_CODEGEN_ERROR;
        }
    }

    private static int failureExitCode(CompilationResult result) {
        if (result.failedStage().isPresent()
                && result.failedStage().get() == CompilationStage.CODE_GENERATION) {
            return EXIT_CODEGEN_ERROR;
        }
        return EXIT_COMPILATION_ERROR;
    }

    private static void printTokens(CompilationResult result, PrintStream out) {
        out.println("=== TOKENS (" + result.tokens().size() + ") ===");
        for (Token token : result.tokens()) {
            out.println("  " + token);
        }
    }

    private static void printAst(CompilationResult result, PrintStream out) {
        out.println("=== AST ===");
        out.println(result.formattedAst().orElseThrow());
    }

    private static void printSemantic(SemanticAnalysisResult semantic, PrintStream out) {
        out.println("=== SEMANTIC SYMBOL TABLE ===");
        if (semantic.visibleSymbols().isEmpty()) {
            out.println("  (no declared symbols)");
        } else {
            for (Map.Entry<String, Symbol> entry : semantic.visibleSymbols().entrySet()) {
                Symbol sym = entry.getValue();
                String ieeePrecision = sym.type() instanceof FloatingPointType fp
                        ? ", mantissa=" + fp.significandPrecisionBits() + "-bit"
                        : "";
                out.println("  " + sym.name()
                        + " : " + sym.type().typeName()
                        + " (width=" + sym.type().bitWidth() + "-bit"
                        + ", signed=" + sym.type().isSigned()
                        + ieeePrecision
                        + ", scope=" + sym.scopeDepth()
                        + (sym.isFinal() ? ", final" : "")
                        + sym.constantValue().map(v -> ", const=" + v).orElse("")
                        + ")");
            }
        }
    }

    private static void printTargetInfo(PrintStream out) {
        out.println("Backend Target: " + X86AssemblyGenerator.TARGET_NAME
                + " (Linux x86-64 ELF64, NASM syntax, integer syscalls / SSE2 + libc for float & double)");
    }

    private static void printUsage(PrintStream stream) {
        stream.println("Usage: rkcc-javac --input <source.java> [options]");
        stream.println("Options:");
        stream.println("  --input, -i <file>    Input Java source file");
        stream.println("  --output, -o <file>   Output .asm assembly file");
        stream.println("  --tokens              Print lexer tokens");
        stream.println("  --ast                 Print formatted AST");
        stream.println("  --semantic            Print semantic symbol table and types");
        stream.println("  --tac                 Print typed Three-Address Code (TAC)");
        stream.println("  --graphs              Print dependency, control-flow, and call graphs");
        stream.println("  --metrics             Print stage timings and structural metrics");
        stream.println("  -O0                   Disable TAC optimization (default)");
        stream.println("  -O1, --optimize       Enable post-TAC and peephole optimizations");
        stream.println("  --tac-codegen         Generate assembly via TAC backend lowering");
        stream.println("  --json                Output structured JSON stage snapshot");
        stream.println("  --target              Print x86 backend target details");
        stream.println("  -O0                   Disable optimizations (default)");
        stream.println("  -O1, --optimize       Enable IR folding, immediate lowering, and peephole optimizations");
        stream.println("  --run                 Assemble, link, and run native ELF64 binary (opt-in)");
        stream.println("  --verbose, -v         Print verbose compilation summary");
        stream.println("  --help, -h            Show this help message");
    }

    private static CliOptions parseArgs(String[] args) {
        CliOptions opts = new CliOptions();
        for (int i = 0; i < args.length; i++) {
            String arg = args[i];
            if (arg == null || arg.isBlank()) {
                throw new IllegalArgumentException("Empty argument at index " + i);
            }
            switch (arg) {
                case "--help", "-h" -> opts.help = true;
                case "--tokens" -> opts.tokens = true;
                case "--ast" -> opts.ast = true;
                case "--semantic" -> opts.semantic = true;
                case "--tac" -> opts.tac = true;
                case "--graphs" -> opts.graphs = true;
                case "--metrics" -> opts.metrics = true;
                case "-O0" -> opts.optimizationLevel = OptimizationLevel.NONE;
                case "-O1", "--optimize" -> opts.optimizationLevel = OptimizationLevel.STANDARD;
                case "--tac-codegen" -> opts.useTacBackend = true;
                case "--json" -> opts.json = true;
                case "--verbose", "-v" -> opts.verbose = true;
                case "--target" -> opts.targetInfo = true;
                case "--run" -> opts.runNative = true;
                case "--input", "-i" -> opts.inputFile = requireValue(args, ++i, arg);
                case "--output", "-o" -> opts.outputFile = requireValue(args, ++i, arg);
                default -> throw new IllegalArgumentException("Unknown option: " + arg);
            }
        }
        return opts;
    }

    private static String requireValue(String[] args, int index, String flag) {
        if (index >= args.length || args[index] == null || args[index].isBlank()
                || args[index].startsWith("-")) {
            throw new IllegalArgumentException("Missing value for option " + flag);
        }
        return args[index];
    }

    private static void printTac(CompilationResult result, PrintStream out) {
        TacFormatter formatter = new TacFormatter();
        out.println("=== TYPED TAC (UNOPTIMIZED) ===");
        out.print(formatter.format(result.tacProgram().orElseThrow()));
        if (result.optimizedTacProgram().isPresent()) {
            out.println("=== TYPED TAC (OPTIMIZED -O1) ===");
            out.print(formatter.format(result.optimizedTacProgram().get()));
        }
    }

    private static void printGraphs(CompilationResult result, PrintStream out) {
        DependencyGraph dep = result.dependencyGraph().orElseThrow();
        out.println("=== DEPENDENCY GRAPH (nodes=" + dep.nodes().size()
                + ", edges=" + dep.edges().size() + ") ===");
        for (DependencyGraph.Edge edge : dep.edges()) {
            out.println("  " + edge.sourceNodeId() + " --[" + edge.kind() + ":" + edge.symbol()
                    + "]--> " + edge.targetNodeId());
        }
        ControlFlowGraph cfg = result.controlFlowGraph().orElseThrow();
        out.println("=== CONTROL FLOW GRAPH (blocks=" + cfg.blocks().size()
                + ", edges=" + cfg.edges().size() + ", hasLoops=" + cfg.hasLoops() + ") ===");
        for (ControlFlowGraph.Edge edge : cfg.edges()) {
            out.println("  " + edge.sourceBlockId() + " --[" + edge.kind()
                    + "]--> " + edge.targetBlockId());
        }
        CallGraph cg = result.callGraph().orElseThrow();
        out.println("=== CALL GRAPH (supported=" + cg.supported() + ") ===");
        cg.blockedReason().ifPresent(reason -> out.println("  " + reason));
    }

    private static void printMetrics(CompilerMetrics m, PrintStream out) {
        out.println("=== BENCHMARK METRICS ===");
        out.println("  astGenMs=" + m.astGenerationTimeMillis()
                + ", semanticMs=" + m.semanticAnalysisTimeMillis()
                + ", tacGenMs=" + m.tacGenerationTimeMillis()
                + ", depGraphMs=" + m.dependencyGraphTimeMillis()
                + ", cfgGenMs=" + m.cfgGenerationTimeMillis()
                + ", callGraphMs=" + m.callGraphTimeMillis()
                + ", optMs=" + m.optimizationTimeMillis()
                + ", asmGenMs=" + m.assemblyGenerationTimeMillis());
        out.println("  tacBefore=" + m.tacInstructionCountBeforeOpt()
                + ", tacAfter=" + m.tacInstructionCountAfterOpt()
                + ", temps=" + m.temporaryVariableCount()
                + ", depEdges=" + m.dependencyGraphEdgeCount()
                + ", cfgBlocks=" + m.basicBlockCount());
    }

    private static final class CliOptions {
        private String inputFile;
        private String outputFile;
        private boolean tokens;
        private boolean ast;
        private boolean semantic;
        private boolean tac;
        private boolean graphs;
        private boolean metrics;
        private OptimizationLevel optimizationLevel = OptimizationLevel.NONE;
        private boolean useTacBackend;
        private boolean json;
        private boolean verbose;
        private boolean targetInfo;
        private boolean runNative;
        private boolean help;
    }
}
