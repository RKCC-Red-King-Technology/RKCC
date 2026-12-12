package rkcc.compiler.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;
import rkcc.compiler.diagnostics.DiagnosticCollector;
import rkcc.compiler.diagnostics.Diagnostic;
import rkcc.compiler.diagnostics.DiagnosticCode;
import rkcc.compiler.diagnostics.DiagnosticSeverity;
import rkcc.compiler.diagnostics.CompilerPhase;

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

    @Test
    void contextRecordsDuplicateDiagnosticsOnlyOnce() {
        CompilationContext context = new CompilationContext(CompilationRequest.of("int a = 1;"));
        Diagnostic diagnostic = new Diagnostic(
                DiagnosticCode.SYN_UNEXPECTED_TOKEN,
                DiagnosticSeverity.ERROR,
                CompilerPhase.SYNTAX_ANALYSIS,
                "unexpected token",
                null);

        context.record(diagnostic);
        context.record(diagnostic);

        assertEquals(1, context.diagnostics().size());
    }

    @Test
    void lexicalPhaseReturnsTokensAndRecordsLexicalFailure() {
        LexicalAnalysisPhase phase = new LexicalAnalysisPhase(new rkcc.compiler.lexer.Lexer());

        CompilationContext successContext = new CompilationContext(CompilationRequest.of("int a = 1;"));
        PhaseResult<java.util.List<rkcc.compiler.lexer.Token>> success =
                phase.execute(null, successContext);
        assertTrue(success.success());
        assertFalse(success.output().orElseThrow().isEmpty());

        CompilationContext failureContext =
                new CompilationContext(CompilationRequest.of("int a = 10 @ 20;"));
        PhaseResult<java.util.List<rkcc.compiler.lexer.Token>> failure =
                phase.execute(null, failureContext);
        assertFalse(failure.success());
        assertEquals(DiagnosticCode.LEX_UNEXPECTED_CHARACTER,
                failureContext.diagnostics().getErrors().get(0).code());
    }

    @Test
    void syntaxPhaseReturnsAstAndRecordsSyntaxFailure() {
        LexicalAnalysisPhase lexical = new LexicalAnalysisPhase(new rkcc.compiler.lexer.Lexer());
        SyntaxAnalysisPhase syntax = new SyntaxAnalysisPhase(new rkcc.compiler.parser.Parser());

        CompilationContext successContext =
                new CompilationContext(CompilationRequest.of("int a = 10 + 20;"));
        List<rkcc.compiler.lexer.Token> successTokens =
                lexical.execute(null, successContext).output().orElseThrow();
        PhaseResult<SyntaxPhaseOutput> success = syntax.execute(successTokens, successContext);
        assertTrue(success.success());
        assertEquals(1, success.output().orElseThrow().ast().statements().size());

        CompilationContext failureContext =
                new CompilationContext(CompilationRequest.of("int a = 10 +;"));
        List<rkcc.compiler.lexer.Token> failureTokens =
                lexical.execute(null, failureContext).output().orElseThrow();
        PhaseResult<SyntaxPhaseOutput> failure = syntax.execute(failureTokens, failureContext);
        assertFalse(failure.success());
        assertEquals(DiagnosticCode.SYN_INVALID_EXPRESSION,
                failureContext.diagnostics().getErrors().get(0).code());
    }

    @Test
    void semanticPhaseReturnsTypedOutputAndStopsOnUndefinedVariable() {
        LexicalAnalysisPhase lexical = new LexicalAnalysisPhase(new rkcc.compiler.lexer.Lexer());
        SyntaxAnalysisPhase syntax = new SyntaxAnalysisPhase(
                new rkcc.compiler.parser.Parser());
        SemanticAnalysisPhase semantic = new SemanticAnalysisPhase(
                new AstSemanticAdapter(),
                new rkcc.compiler.semantic.SemanticAnalyzer());

        CompilationContext successContext =
                new CompilationContext(CompilationRequest.of("int a = 10;"));
        List<rkcc.compiler.lexer.Token> successTokens =
                lexical.execute(null, successContext).output().orElseThrow();
        SyntaxPhaseOutput syntaxOutput =
                syntax.execute(successTokens, successContext).output().orElseThrow();
        PhaseResult<SemanticPhaseOutput> success =
                semantic.execute(syntaxOutput, successContext);
        assertTrue(success.success());
        assertEquals(1,
                success.output().orElseThrow().semanticResult().visibleSymbols().size());

        CompilationContext failureContext =
                new CompilationContext(CompilationRequest.of("int a = missing;"));
        List<rkcc.compiler.lexer.Token> failureTokens =
                lexical.execute(null, failureContext).output().orElseThrow();
        SyntaxPhaseOutput failureSyntax =
                syntax.execute(failureTokens, failureContext).output().orElseThrow();
        PhaseResult<SemanticPhaseOutput> failure =
                semantic.execute(failureSyntax, failureContext);
        assertFalse(failure.success());
        assertEquals(DiagnosticCode.SEM_UNDEFINED_VARIABLE,
                failureContext.diagnostics().getErrors().get(0).code());
    }

    @Test
    void codeGenerationPhaseProducesAssemblyAndRejectsUnsupportedTarget() {
        LexicalAnalysisPhase lexical = new LexicalAnalysisPhase(new rkcc.compiler.lexer.Lexer());
        SyntaxAnalysisPhase syntax = new SyntaxAnalysisPhase(new rkcc.compiler.parser.Parser());
        SemanticAnalysisPhase semantic = new SemanticAnalysisPhase(
                new AstSemanticAdapter(),
                new rkcc.compiler.semantic.SemanticAnalyzer());
        CodeGenerationPhase codegen =
                new CodeGenerationPhase(new rkcc.compiler.codegen.X86AssemblyGenerator());

        CompilationContext successContext =
                new CompilationContext(CompilationRequest.of("int a = 42;"));
        List<rkcc.compiler.lexer.Token> successTokens =
                lexical.execute(null, successContext).output().orElseThrow();
        SyntaxPhaseOutput syntaxOutput =
                syntax.execute(successTokens, successContext).output().orElseThrow();
        SemanticPhaseOutput semanticOutput =
                semantic.execute(syntaxOutput, successContext).output().orElseThrow();
        PhaseResult<String> success = codegen.execute(semanticOutput, successContext);
        assertTrue(success.success());
        assertTrue(success.output().orElseThrow().contains("v_a: resd 1"));

        CompilationContext targetContext = new CompilationContext(
                new CompilationRequest("target.java", "int a = 1;", true, "arm64-linux"));
        PhaseResult<String> targetFailure = codegen.execute(semanticOutput, targetContext);
        assertFalse(targetFailure.success());
        assertEquals(DiagnosticCode.GEN_UNSUPPORTED_TARGET,
                targetContext.diagnostics().getErrors().get(0).code());
    }

    @Test
    void resultFactoryCreatesConsistentFailureAndSuccessResults() {
        CompilationRequest request = CompilationRequest.of("int a = 1;");
        CompilationContext context = new CompilationContext(request);
        CompilationResult failure = CompilationResultFactory.failure(
                request,
                CompilationStage.LEXICAL_ANALYSIS,
                List.of(),
                null,
                null,
                null,
                null,
                context.diagnostics());
        assertFalse(failure.success());
        assertEquals(CompilationStage.LEXICAL_ANALYSIS,
                failure.failedStage().orElseThrow());
        assertTrue(failure.assembly().isEmpty());
    }

    @Test
    void pipelineExposesEachConfiguredPhase() {
        CompilerPipeline pipeline = new CompilerPipeline();

        assertEquals(CompilationStage.LEXICAL_ANALYSIS,
                pipeline.getLexicalPhase().stage());
        assertEquals(CompilationStage.SYNTAX_ANALYSIS,
                pipeline.getSyntaxPhase().stage());
        assertEquals(CompilationStage.SEMANTIC_ANALYSIS,
                pipeline.getSemanticPhase().stage());
        assertEquals(CompilationStage.CODE_GENERATION,
                pipeline.getCodeGenerationPhase().stage());
    }
}
