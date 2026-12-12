package rkcc.compiler.integration;

import rkcc.compiler.diagnostics.DiagnosticCollector;

/**
 * Session-scoped state shared by compilation phases.
 */
public final class CompilationContext {
    private final CompilationRequest request;
    private final DiagnosticCollector diagnostics;

    public CompilationContext(CompilationRequest request) {
        this(request, new DiagnosticCollector());
    }

    public CompilationContext(CompilationRequest request, DiagnosticCollector diagnostics) {
        if (request == null) {
            throw new IllegalArgumentException("request must not be null");
        }
        if (diagnostics == null) {
            throw new IllegalArgumentException("diagnostics must not be null");
        }
        this.request = request;
        this.diagnostics = diagnostics;
    }

    public CompilationRequest request() {
        return request;
    }

    public DiagnosticCollector diagnostics() {
        return diagnostics;
    }
}
