package rkcc.compiler.integration;

/**
 * Contract implemented by one compiler pipeline phase.
 *
 * @param <I> phase input type
 * @param <O> phase output type
 */
public interface CompilationPhase<I, O> {
    CompilationStage stage();

    PhaseResult<O> execute(I input, CompilationContext context);
}
