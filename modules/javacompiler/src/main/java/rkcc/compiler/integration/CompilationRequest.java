package rkcc.compiler.integration;

import rkcc.compiler.codegen.X86AssemblyGenerator;
import rkcc.compiler.semantic.OptimizationLevel;

/**
 * Immutable request describing a source compilation invocation.
 *
 * @param sourceName logical source filename or label (used in diagnostics and exports)
 * @param sourceCode non-null Java source text
 * @param generateAssembly whether to execute backend x86 assembly generation after semantic validation
 * @param targetArchitecture target backend identifier (defaults to {@link X86AssemblyGenerator#TARGET_NAME})
 * @param optimizationLevel optimization level applied during IR lowering and assembly generation
 */
public record CompilationRequest(
        String sourceName,
        String sourceCode,
        boolean generateAssembly,
        String targetArchitecture,
        OptimizationLevel optimizationLevel) {

    public CompilationRequest {
        if (sourceName == null || sourceName.isBlank()) {
            throw new IllegalArgumentException("sourceName must not be null or blank");
        }
        if (sourceCode == null) {
            throw new IllegalArgumentException("sourceCode must not be null");
        }
        if (targetArchitecture == null || targetArchitecture.isBlank()) {
            throw new IllegalArgumentException("targetArchitecture must not be null or blank");
        }
        if (optimizationLevel == null) {
            optimizationLevel = OptimizationLevel.NONE;
        }
        sourceName = sourceName.trim();
        targetArchitecture = targetArchitecture.trim();
    }

    /**
     * Backward-compatible 4-argument constructor defaulting to {@link OptimizationLevel#NONE}.
     */
    public CompilationRequest(
            String sourceName,
            String sourceCode,
            boolean generateAssembly,
            String targetArchitecture) {
        this(sourceName, sourceCode, generateAssembly, targetArchitecture, OptimizationLevel.NONE);
    }

    /**
     * Creates a full compilation request for inline source code using {@code "<memory>"}.
     */
    public static CompilationRequest of(String sourceCode) {
        return of("<memory>", sourceCode);
    }

    /**
     * Creates a full compilation request for inline source code at the specified optimization level.
     */
    public static CompilationRequest of(String sourceCode, OptimizationLevel optimizationLevel) {
        return of("<memory>", sourceCode, optimizationLevel);
    }

    /**
     * Creates a full compilation request for the named source input.
     */
    public static CompilationRequest of(String sourceName, String sourceCode) {
        return of(sourceName, sourceCode, OptimizationLevel.NONE);
    }

    /**
     * Creates a full compilation request for the named source input at the specified optimization level.
     */
    public static CompilationRequest of(
            String sourceName, String sourceCode, OptimizationLevel optimizationLevel) {
        return new CompilationRequest(
                sourceName, sourceCode, true, X86AssemblyGenerator.TARGET_NAME, optimizationLevel);
    }
}
