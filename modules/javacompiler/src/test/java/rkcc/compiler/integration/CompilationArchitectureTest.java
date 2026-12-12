package rkcc.compiler.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import rkcc.compiler.diagnostics.DiagnosticCollector;

class CompilationArchitectureTest {
    @Test
    void compilationContextIsSessionScoped() {
        CompilationRequest request = CompilationRequest.of("int a = 1;");
        CompilationContext context = new CompilationContext(request);

        assertEquals(request, context.request());
        assertFalse(context.diagnostics().hasErrors());
        assertTrue(context.diagnostics() instanceof DiagnosticCollector);
    }

    @Test
    void phaseResultDistinguishesSuccessAndFailure() {
        assertEquals("assembly", PhaseResult.success("assembly").output().orElseThrow());
        assertTrue(PhaseResult.success("assembly").success());
        assertFalse(PhaseResult.failure().success());
        assertTrue(PhaseResult.failure().output().isEmpty());
    }

    @Test
    void architectureContractsRejectNullDependencies() {
        assertThrows(IllegalArgumentException.class, () -> new CompilationContext(null));
        assertThrows(IllegalArgumentException.class,
                () -> new CompilationContext(CompilationRequest.of("int a = 1;"), null));
    }
}
