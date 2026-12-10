package rkcc.studio.compiler.capabilities;

import java.util.Locale;

/**
 * Recognised compiler pipeline phases mapped from compiler diagnostics and timing reports.
 */
public enum CompilationStage {
    LEXICAL("Lexical"),
    SYNTAX("Syntax"),
    AST("AST"),
    SEMANTIC("Semantic"),
    OPTIMIZATION("Optimization"),
    CODEGEN("Code Generation"),
    ASSEMBLER("Assembler"),
    LINKER("Linker"),
    EXECUTION("Execution"),
    TOOLCHAIN("Toolchain"),
    UNKNOWN("Unknown");

    private final String displayName;

    CompilationStage(String displayName) {
        this.displayName = displayName;
    }

    public String displayName() {
        return displayName;
    }

    public static CompilationStage parseOrUnknown(String raw) {
        if (raw == null || raw.isBlank()) {
            return UNKNOWN;
        }
        String norm = raw.trim().toUpperCase(Locale.ROOT).replace('-', '_').replace(' ', '_');
        return switch (norm) {
            case "LEXER", "LEXICAL" -> LEXICAL;
            case "PARSER", "SYNTAX" -> SYNTAX;
            case "AST" -> AST;
            case "SEMANTIC", "TYPE_CHECK", "CHECKER", "LIMIT" -> SEMANTIC;
            case "OPTIMIZE", "OPTIMIZATION", "OPT" -> OPTIMIZATION;
            case "CODEGEN", "CODE_GENERATION", "ASSEMBLY" -> CODEGEN;
            case "ASSEMBLER", "NASM" -> ASSEMBLER;
            case "LINKER", "LD", "GCC" -> LINKER;
            case "RUN", "EXECUTION", "RUNTIME" -> EXECUTION;
            case "TOOLCHAIN", "CONFIG" -> TOOLCHAIN;
            default -> UNKNOWN;
        };
    }
}
