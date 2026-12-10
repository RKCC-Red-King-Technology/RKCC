package rkcc.studio.compiler.artifacts;

/**
 * Recognised artifact classifications produced by compiler, assembler, linker, or benchmark workflows.
 */
public enum ArtifactType {
    ASSEMBLY("x86-64 Assembly (.asm/.s)"),
    OBJECT("Object File (.o/.obj)"),
    BYTECODE("JVM Bytecode (.class)"),
    NATIVE_EXECUTABLE("Native Executable"),
    COMPILER_LOG("Compiler Log"),
    TOKENS_JSON("Token Export"),
    AST_JSON("AST Export"),
    IR("Intermediate Representation / Analysis"),
    OPTIMIZATION_REPORT("Optimization Report"),
    BENCHMARK_REPORT("Benchmark Report"),
    OTHER("Other Build Artifact");

    private final String displayName;

    ArtifactType(String displayName) {
        this.displayName = displayName;
    }

    public String displayName() {
        return displayName;
    }

    public static ArtifactType classifyFileName(String fileName) {
        if (fileName == null || fileName.isBlank()) {
            return OTHER;
        }
        String lower = fileName.trim().toLowerCase(java.util.Locale.ROOT);
        if (lower.endsWith(".asm") || lower.endsWith(".s")) {
            return ASSEMBLY;
        }
        if (lower.endsWith(".o") || lower.endsWith(".obj")) {
            return OBJECT;
        }
        if (lower.endsWith(".class")) {
            return BYTECODE;
        }
        if (lower.endsWith(".exe") || lower.endsWith(".out") || lower.endsWith(".elf")) {
            return NATIVE_EXECUTABLE;
        }
        if (lower.endsWith(".ll") || lower.endsWith(".mlir") || lower.endsWith(".ir")) {
            return IR;
        }
        if (lower.endsWith(".tokens.json")) {
            return TOKENS_JSON;
        }
        if (lower.endsWith(".ast.json")) {
            return AST_JSON;
        }
        if (lower.endsWith(".opt.json") || lower.endsWith(".opt.txt")) {
            return OPTIMIZATION_REPORT;
        }
        if (lower.endsWith(".log") || lower.endsWith(".txt")) {
            return COMPILER_LOG;
        }
        return OTHER;
    }
}
