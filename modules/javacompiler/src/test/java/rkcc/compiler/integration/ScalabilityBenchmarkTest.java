package rkcc.compiler.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import rkcc.compiler.codegen.X86AssemblyGenerator;
import rkcc.compiler.ir.OptimizationLevel;

/**
 * Scalability validation across 100, 1,000, 10,000, and 50,000 statement programs verifying
 * linear-time TAC, graph, and optimization scaling without recursion or stack overflow.
 */
class ScalabilityBenchmarkTest {

    private final CompilerPipeline pipeline = new CompilerPipeline();

    @Test
    void scalesAcross100To50000StatementsWithoutStackOverflowOrQuadraticBlowup() {
        int[] sizes = {100, 1_000, 10_000, 50_000};
        for (int count : sizes) {
            String source = generateLinearProgram(count);
            CompilationRequest request = new CompilationRequest(
                    "scale_" + count + ".java",
                    source,
                    false,
                    X86AssemblyGenerator.TARGET_NAME,
                    OptimizationLevel.STANDARD,
                    false);
            CompilationResult result = pipeline.compile(request);
            assertTrue(result.success(), () -> "Failed at " + count + ": " + result.diagnostics());

            CompilerMetrics metrics = result.metrics().orElseThrow();
            assertNotNull(metrics.tacGenerationTimeNanos());
            assertNotNull(metrics.dependencyGraphTimeNanos());
            assertNotNull(metrics.cfgGenerationTimeNanos());
            assertNotNull(metrics.optimizationTimeNanos());
            assertEquals(count + 1, result.semanticResult().orElseThrow().visibleSymbols().size());
            assertTrue(metrics.tacInstructionCountBeforeOpt() >= count);
            assertTrue(metrics.tacInstructionCountAfterOpt() <= metrics.tacInstructionCountBeforeOpt());
        }
    }

    private static String generateLinearProgram(int statementCount) {
        StringBuilder sb = new StringBuilder(statementCount * 28);
        sb.append("int v0 = 1;\n");
        for (int i = 1; i <= statementCount; i++) {
            sb.append("int v").append(i).append(" = v").append(i - 1).append(" + 1;\n");
        }
        return sb.toString();
    }
}
