package rkcc.compiler.integration;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import rkcc.compiler.ast.AstFormatter;
import rkcc.compiler.ast.CompilationUnit;
import rkcc.compiler.codegen.X86AssemblyGenerator;
import rkcc.compiler.core.TypeRegistry;
import rkcc.compiler.diagnostics.CompilerException;
import rkcc.compiler.diagnostics.CompilerPhase;
import rkcc.compiler.diagnostics.Diagnostic;
import rkcc.compiler.diagnostics.DiagnosticCode;
import rkcc.compiler.diagnostics.DiagnosticCollector;
import rkcc.compiler.diagnostics.DiagnosticSeverity;
import rkcc.compiler.lexer.Lexer;
import rkcc.compiler.lexer.ListTokenStream;
import rkcc.compiler.lexer.Token;
import rkcc.compiler.parser.FloatingPointTypeParser;
import rkcc.compiler.parser.IntegralTypeParser;
import rkcc.compiler.parser.Parser;
import rkcc.compiler.semantic.OptimizationLevel;
import rkcc.compiler.semantic.SemanticAnalysisResult;
import rkcc.compiler.semantic.SemanticAnalyzer;
import rkcc.compiler.semantic.SemanticAstAdapter;
import rkcc.compiler.semantic.SemanticAstOptimizer;
import rkcc.compiler.semantic.SemanticNode;

/**
 * Unified compiler pipeline orchestrating the real team modules in sequence:
 *
 * <pre>
 * Java Source -&gt; Lexer -&gt; TokenStream -&gt; Parser (with TypeRegistry)
 *             -&gt; AstSemanticAdapter -&gt; SemanticAnalyzer -&gt; X86AssemblyGenerator
 * </pre>
 *
 * <p>Each compilation runs with a fresh session-scoped {@link DiagnosticCollector}.
 * Compilation halts immediately on lexical or syntax failures, and skips assembly
 * generation whenever semantic or type validation produces errors.</p>
 */
public final class CompilerPipeline {

    private final Lexer lexer;
    private final TypeRegistry typeRegistry;
    private final Parser parser;
    private final SemanticAstAdapter semanticAdapter;
    private final SemanticAnalyzer semanticAnalyzer;
    private final SemanticAstOptimizer astOptimizer;
    private final X86AssemblyGenerator assemblyGenerator;
    private final AstFormatter astFormatter;

    /**
     * Creates a pipeline wired with the default production team implementations
     * and an integral {@link TypeRegistry} bound to {@link X86AssemblyGenerator}.
     */
    public CompilerPipeline() {
        this(createDefaultAssemblyGenerator());
    }

    private CompilerPipeline(X86AssemblyGenerator generator) {
        this(
                new Lexer(),
                createDefaultTypeRegistry(generator),
                new SemanticAstAdapter() {
                    private final AstSemanticAdapter delegate = new AstSemanticAdapter();

                    @Override
                    public SemanticNode adapt(rkcc.compiler.ast.AstNode root) {
                        return delegate.adapt(root);
                    }
                },
                new SemanticAnalyzer(),
                generator);
    }

    private CompilerPipeline(
            Lexer lexer,
            TypeRegistry typeRegistry,
            SemanticAstAdapter semanticAdapter,
            SemanticAnalyzer semanticAnalyzer,
            X86AssemblyGenerator assemblyGenerator) {
        this(
                lexer,
                typeRegistry,
                new Parser(typeRegistry),
                semanticAdapter,
                semanticAnalyzer,
                assemblyGenerator);
    }

    /**
     * Creates a pipeline with explicit dependency injection for every compiler stage.
     */
    public CompilerPipeline(
            Lexer lexer,
            TypeRegistry typeRegistry,
            Parser parser,
            SemanticAstAdapter semanticAdapter,
            SemanticAnalyzer semanticAnalyzer,
            X86AssemblyGenerator assemblyGenerator) {
        this.lexer = Objects.requireNonNull(lexer, "lexer must not be null");
        this.typeRegistry = Objects.requireNonNull(typeRegistry, "typeRegistry must not be null");
        this.parser = Objects.requireNonNull(parser, "parser must not be null");
        this.semanticAdapter = Objects.requireNonNull(semanticAdapter, "semanticAdapter must not be null");
        this.semanticAnalyzer = Objects.requireNonNull(semanticAnalyzer, "semanticAnalyzer must not be null");
        this.astOptimizer = new SemanticAstOptimizer();
        this.assemblyGenerator = Objects.requireNonNull(assemblyGenerator, "assemblyGenerator must not be null");
        this.astFormatter = new AstFormatter();
    }

    /**
     * Compiles inline Java source code into x86-64 NASM assembly.
     */
    public CompilationResult compile(String sourceCode) {
        return compile(CompilationRequest.of(sourceCode));
    }

    /**
     * Compiles named Java source code into x86-64 NASM assembly.
     */
    public CompilationResult compile(String sourceName, String sourceCode) {
        return compile(CompilationRequest.of(sourceName, sourceCode));
    }

    /**
     * Executes the full compilation pipeline for the supplied {@link CompilationRequest}.
     *
     * @param request non-null compilation request
     * @return immutable {@link CompilationResult} containing diagnostics and stage outputs
     */
    public CompilationResult compile(CompilationRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("request must not be null");
        }

        DiagnosticCollector diagnostics = new DiagnosticCollector();
        List<Token> tokens = List.of();
        CompilationUnit ast = null;
        String formattedAst = null;
        SemanticNode semanticNode = null;
        SemanticAnalysisResult semanticResult = null;

        // Stage 1: Lexical analysis
        try {
            tokens = lexer.tokenize(request.sourceCode(), diagnostics);
        } catch (CompilerException ex) {
            ensureDiagnosticRecorded(diagnostics, ex.getDiagnostic());
            return failure(
                    request,
                    CompilationStage.LEXICAL_ANALYSIS,
                    tokens,
                    null,
                    null,
                    null,
                    null,
                    diagnostics);
        }

        // Stage 2: Syntax analysis
        try {
            ast = parser.parse(new ListTokenStream(tokens), diagnostics);
            formattedAst = astFormatter.format(ast);
        } catch (CompilerException ex) {
            ensureDiagnosticRecorded(diagnostics, ex.getDiagnostic());
            return failure(
                    request,
                    CompilationStage.SYNTAX_ANALYSIS,
                    tokens,
                    null,
                    null,
                    null,
                    null,
                    diagnostics);
        }

        // Stage 3: Semantic analysis and type validation
        try {
            semanticNode = semanticAdapter.adapt(ast);
            semanticResult = semanticAnalyzer.analyze(semanticNode, diagnostics);
        } catch (CompilerException ex) {
            ensureDiagnosticRecorded(diagnostics, ex.getDiagnostic());
            return failure(
                    request,
                    CompilationStage.SEMANTIC_ANALYSIS,
                    tokens,
                    ast,
                    formattedAst,
                    semanticNode,
                    semanticResult,
                    diagnostics);
        }

        if (!semanticResult.success() || diagnostics.hasErrors()) {
            return failure(
                    request,
                    CompilationStage.SEMANTIC_ANALYSIS,
                    tokens,
                    ast,
                    formattedAst,
                    semanticNode,
                    semanticResult,
                    diagnostics);
        }

        if (!request.generateAssembly()) {
            return new CompilationResult(
                    true,
                    request.sourceName(),
                    request.targetArchitecture(),
                    Optional.empty(),
                    tokens,
                    Optional.of(ast),
                    Optional.of(formattedAst),
                    Optional.of(semanticNode),
                    Optional.of(semanticResult),
                    Optional.empty(),
                    diagnostics.getDiagnostics());
        }

        // Target compatibility check before code generation
        if (!assemblyGenerator.targetName().equals(request.targetArchitecture())) {
            diagnostics.report(new Diagnostic(
                    DiagnosticCode.GEN_UNSUPPORTED_TARGET,
                    DiagnosticSeverity.ERROR,
                    CompilerPhase.CODE_GENERATION,
                    "Unsupported target architecture '" + request.targetArchitecture()
                            + "' (expected '" + assemblyGenerator.targetName() + "')",
                    null));
            return failure(
                    request,
                    CompilationStage.CODE_GENERATION,
                    tokens,
                    ast,
                    formattedAst,
                    semanticNode,
                    semanticResult,
                    diagnostics);
        }

        // Stage 4: Optional IR optimization + x86 assembly generation
        try {
            OptimizationLevel optLevel = request.optimizationLevel();
            String assembly;
            if (optLevel.isEnabled()) {
                SemanticAstOptimizer.OptimizedProgram optimized =
                        astOptimizer.optimize(semanticNode, semanticResult.typedAst());
                SemanticAnalysisResult optimizedAnalysis = new SemanticAnalysisResult(
                        optimized.typedAst(),
                        semanticResult.visibleSymbols(),
                        semanticResult.diagnostics());
                assembly = assemblyGenerator.generate(
                        optimized.program(),
                        optimizedAnalysis,
                        X86AssemblyGenerator.OutputMode.DEFAULT,
                        optLevel);
            } else {
                assembly = assemblyGenerator.generate(semanticNode, semanticResult);
            }
            return new CompilationResult(
                    true,
                    request.sourceName(),
                    request.targetArchitecture(),
                    Optional.empty(),
                    tokens,
                    Optional.of(ast),
                    Optional.of(formattedAst),
                    Optional.of(semanticNode),
                    Optional.of(semanticResult),
                    Optional.of(assembly),
                    diagnostics.getDiagnostics());
        } catch (CompilerException ex) {
            ensureDiagnosticRecorded(diagnostics, ex.getDiagnostic());
            return failure(
                    request,
                    CompilationStage.CODE_GENERATION,
                    tokens,
                    ast,
                    formattedAst,
                    semanticNode,
                    semanticResult,
                    diagnostics);
        }
    }

    /**
     * Returns the {@link TypeRegistry} configured for this pipeline.
     */
    public TypeRegistry getTypeRegistry() {
        return typeRegistry;
    }

    /**
     * Returns the {@link X86AssemblyGenerator} configured for this pipeline.
     */
    public X86AssemblyGenerator getAssemblyGenerator() {
        return assemblyGenerator;
    }

    private static X86AssemblyGenerator createDefaultAssemblyGenerator() {
        return new X86AssemblyGenerator();
    }

    private static TypeRegistry createDefaultTypeRegistry(X86AssemblyGenerator generator) {
        TypeRegistry registry = new TypeRegistry();
        registry.register(new IntegralTypeParser(generator));
        registry.register(new FloatingPointTypeParser(generator));
        return registry;
    }

    private static void ensureDiagnosticRecorded(DiagnosticCollector collector, Diagnostic diagnostic) {
        if (!collector.getDiagnostics().contains(diagnostic)) {
            collector.report(diagnostic);
        }
    }

    private static CompilationResult failure(
            CompilationRequest request,
            CompilationStage failedStage,
            List<Token> tokens,
            CompilationUnit ast,
            String formattedAst,
            SemanticNode semanticNode,
            SemanticAnalysisResult semanticResult,
            DiagnosticCollector diagnostics) {
        return new CompilationResult(
                false,
                request.sourceName(),
                request.targetArchitecture(),
                Optional.of(failedStage),
                tokens,
                Optional.ofNullable(ast),
                Optional.ofNullable(formattedAst),
                Optional.ofNullable(semanticNode),
                Optional.ofNullable(semanticResult),
                Optional.empty(),
                diagnostics.getDiagnostics());
    }
}
