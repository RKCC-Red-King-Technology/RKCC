package rkcc.compiler.integration;

import java.util.Objects;
import rkcc.compiler.codegen.X86AssemblyGenerator;
import rkcc.compiler.diagnostics.CompilerException;
import rkcc.compiler.diagnostics.CompilerPhase;
import rkcc.compiler.diagnostics.Diagnostic;
import rkcc.compiler.diagnostics.DiagnosticCode;
import rkcc.compiler.diagnostics.DiagnosticSeverity;

/**
 * Compilation phase that generates target assembly from validated semantics.
 */
public final class CodeGenerationPhase implements CompilationPhase<SemanticPhaseOutput, String> {
    private final X86AssemblyGenerator generator;

    public CodeGenerationPhase(X86AssemblyGenerator generator) {
        this.generator = Objects.requireNonNull(generator, "generator must not be null");
    }

    @Override
    public CompilationStage stage() {
        return CompilationStage.CODE_GENERATION;
    }

    @Override
    public PhaseResult<String> execute(SemanticPhaseOutput input, CompilationContext context) {
        if (input == null) {
            throw new IllegalArgumentException("input must not be null");
        }
        if (context == null) {
            throw new IllegalArgumentException("context must not be null");
        }
        if (!generator.targetName().equals(context.request().targetArchitecture())) {
            context.record(new Diagnostic(
                    DiagnosticCode.GEN_UNSUPPORTED_TARGET,
                    DiagnosticSeverity.ERROR,
                    CompilerPhase.CODE_GENERATION,
                    "Unsupported target architecture '" + context.request().targetArchitecture()
                            + "' (expected '" + generator.targetName() + "')",
                    null));
            return PhaseResult.failure();
        }
        try {
            String assembly = generator.generate(
                    input.semanticNode(),
                    input.semanticResult());
            return PhaseResult.success(assembly);
        } catch (CompilerException ex) {
            context.record(ex.getDiagnostic());
            return PhaseResult.failure();
        }
    }
}
