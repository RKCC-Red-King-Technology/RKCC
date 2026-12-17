package rkcc.compiler.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigInteger;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import rkcc.compiler.ast.AstNode;
import rkcc.compiler.ast.VariableDeclarationNode;
import rkcc.compiler.codegen.X86AssemblyGenerator;
import rkcc.compiler.core.AbstractTypeParser;
import rkcc.compiler.core.AssemblyGenerationContext;
import rkcc.compiler.diagnostics.DiagnosticCode;
import rkcc.compiler.lexer.TokenType;
import rkcc.compiler.parser.IntegralTypeParser;
import rkcc.compiler.semantic.SemanticAnalysisResult;
import rkcc.compiler.types.IntegerType;

/**
 * End-to-end integration tests executing the real production compiler pipeline:
 * {@code Lexer -> TokenStream -> Parser (TypeRegistry) -> AstSemanticAdapter -> SemanticAnalyzer -> X86AssemblyGenerator}.
 */
class CompilerPipelineIntegrationTest {

    private final CompilerPipeline pipeline = new CompilerPipeline();
    private final CompilerStageJsonExporter jsonExporter = new CompilerStageJsonExporter();

    @Test
    void compilesArithmeticProgramEndToEndThroughAllRealStages() {
        String source = """
                int a = 10;
                int b = 20;
                int c = (a + b) * 3 - 5;
                """;

        CompilationResult result = pipeline.compile("arithmetic.java", source);

        assertTrue(result.success(), result.formatDiagnostics(source));
        assertTrue(result.failedStage().isEmpty());
        assertFalse(result.tokens().isEmpty());
        assertEquals(TokenType.EOF, result.tokens().get(result.tokens().size() - 1).type());
        assertTrue(result.ast().isPresent());
        assertEquals(3, result.ast().get().statements().size());
        assertTrue(result.formattedAst().orElseThrow().contains("BinaryExpression: *"));

        SemanticAnalysisResult semantic = result.semanticResult().orElseThrow();
        assertEquals(IntegerType.INT, semantic.visibleSymbols().get("a").type());
        assertEquals(IntegerType.INT, semantic.visibleSymbols().get("b").type());
        assertEquals(IntegerType.INT, semantic.visibleSymbols().get("c").type());

        String asm = result.assembly().orElseThrow();
        assertTrue(asm.contains("default rel"));
        assertTrue(asm.contains("global _start"));
        assertTrue(asm.contains("v_a: resd 1"));
        assertTrue(asm.contains("v_b: resd 1"));
        assertTrue(asm.contains("v_c: resd 1"));
        assertTrue(asm.contains("imul "));
        assertTrue(asm.contains("sub "));
        assertTrue(asm.contains("mov rax, 60"));
    }

    @Test
    void supportsAllFiveJavaIntegralTypesIncludingUnsignedCharAndDelegation() {
        String source = """
                byte b = 127;
                short s = 32000;
                char ch = 'A';
                int i = ch + b;
                long l = 100000L + i;
                """;

        CompilationResult result = pipeline.compile("integrals.java", source);

        assertTrue(result.success(), result.formatDiagnostics(source));
        SemanticAnalysisResult semantic = result.semanticResult().orElseThrow();
        assertEquals(IntegerType.BYTE, semantic.visibleSymbols().get("b").type());
        assertEquals(IntegerType.SHORT, semantic.visibleSymbols().get("s").type());
        assertEquals(IntegerType.CHAR, semantic.visibleSymbols().get("ch").type());
        assertFalse(semantic.visibleSymbols().get("ch").type().isSigned());
        assertEquals(IntegerType.INT, semantic.visibleSymbols().get("i").type());
        assertEquals(IntegerType.LONG, semantic.visibleSymbols().get("l").type());

        String asm = result.assembly().orElseThrow();
        assertTrue(asm.contains("v_b: resb 1"));
        assertTrue(asm.contains("v_s: resw 1"));
        assertTrue(asm.contains("v_ch: resw 1"));
        assertTrue(asm.contains("v_i: resd 1"));
        assertTrue(asm.contains("v_l: resq 1"));
        assertTrue(asm.contains("movzx "));

        // Verify TypeRegistry + AbstractTypeParser -> X86AssemblyGenerator SPI delegation
        AbstractTypeParser<?> registered = pipeline.getTypeRegistry().resolve("char").orElseThrow();
        assertTrue(registered instanceof IntegralTypeParser);
        @SuppressWarnings("unchecked")
        AbstractTypeParser<AstNode> integralParser = (AbstractTypeParser<AstNode>) registered;
        String spiAsm = integralParser.generateAssembly(
                result.ast().get().statements().get(2),
                new AssemblyGenerationContext(X86AssemblyGenerator.TARGET_NAME, ".text", Map.of()));
        assertTrue(spiAsm.contains("section .text"));
    }

    @Test
    void verifiesJavaIntegerSemanticsWraparoundExtremesAndDivByZeroWarning() {
        String source = """
                int max = 2147483647;
                int min = -2147483648;
                int wrapped = 2147483647 + 1;
                long lmin = -9223372036854775808L;
                int div = 10 / 0;
                """;

        CompilationResult result = pipeline.compile("semantics.java", source);

        assertTrue(result.success(), result.formatDiagnostics(source));
        assertTrue(result.hasWarnings());
        assertFalse(result.hasErrors());
        assertEquals(DiagnosticCode.SEM_CONSTANT_DIVISION_BY_ZERO, result.diagnostics().get(0).code());

        var unit = result.ast().orElseThrow();
        var wrappedInit = ((VariableDeclarationNode) unit.statements().get(2)).initializer().orElseThrow();
        assertEquals(
                Optional.of(BigInteger.valueOf(Integer.MIN_VALUE)),
                result.semanticResult().orElseThrow().typedAst().constantOf(wrappedInit));
        assertTrue(result.assembly().orElseThrow().contains("jz __div_zero"));
    }

    @Test
    void rejectsLexicalSyntaxSemanticAndTargetErrorsWithoutGeneratingAssembly() {
        // Lexical error
        CompilationResult lexFail = pipeline.compile("lex_err.java", "int a = 10 @ 20;");
        assertFalse(lexFail.success());
        assertEquals(CompilationStage.LEXICAL_ANALYSIS, lexFail.failedStage().orElseThrow());
        assertEquals(DiagnosticCode.LEX_UNEXPECTED_CHARACTER, lexFail.diagnostics().get(0).code());
        assertTrue(lexFail.assembly().isEmpty());

        // Syntax error
        CompilationResult synFail = pipeline.compile("syn_err.java", "int a = 10 +;");
        assertFalse(synFail.success());
        assertEquals(CompilationStage.SYNTAX_ANALYSIS, synFail.failedStage().orElseThrow());
        assertEquals(DiagnosticCode.SYN_INVALID_EXPRESSION, synFail.diagnostics().get(0).code());
        assertTrue(synFail.assembly().isEmpty());

        // Undefined variable
        CompilationResult undefFail = pipeline.compile("undef.java", "int a = missing + 1;");
        assertFalse(undefFail.success());
        assertEquals(CompilationStage.SEMANTIC_ANALYSIS, undefFail.failedStage().orElseThrow());
        assertEquals(DiagnosticCode.SEM_UNDEFINED_VARIABLE, undefFail.diagnostics().get(0).code());
        assertTrue(undefFail.assembly().isEmpty());

        // Duplicate variable
        CompilationResult dupFail = pipeline.compile("dup.java", "int a = 1;\nint a = 2;");
        assertFalse(dupFail.success());
        assertEquals(DiagnosticCode.SEM_DUPLICATE_DECLARATION, dupFail.diagnostics().get(0).code());
        assertTrue(dupFail.assembly().isEmpty());

        // Narrowing overflow / non-constant conversion
        CompilationResult narrowFail = pipeline.compile("narrow.java", "byte b = 128;");
        assertFalse(narrowFail.success());
        assertEquals(DiagnosticCode.TYP_INVALID_CONVERSION, narrowFail.diagnostics().get(0).code());
        assertTrue(narrowFail.assembly().isEmpty());

        // Uninitialized read
        CompilationResult uninitFail = pipeline.compile("uninit.java", "int x;\nint y = x;");
        assertFalse(uninitFail.success());
        assertEquals(DiagnosticCode.SEM_UNINITIALIZED_VARIABLE, uninitFail.diagnostics().get(0).code());
        assertTrue(uninitFail.assembly().isEmpty());

        // Out-of-range decimal literal without unary minus
        CompilationResult rangeFail = pipeline.compile("range.java", "int x = 2147483648;");
        assertFalse(rangeFail.success());
        assertEquals(DiagnosticCode.TYP_INTEGER_OUT_OF_RANGE, rangeFail.diagnostics().get(0).code());
        assertTrue(rangeFail.assembly().isEmpty());

        // Unsupported backend target
        CompilationResult targetFail = pipeline.compile(
                new CompilationRequest("target.java", "int a = 1;", true, "arm64-linux"));
        assertFalse(targetFail.success());
        assertEquals(CompilationStage.CODE_GENERATION, targetFail.failedStage().orElseThrow());
        assertEquals(DiagnosticCode.GEN_UNSUPPORTED_TARGET, targetFail.diagnostics().get(0).code());
        assertTrue(targetFail.assembly().isEmpty());
    }

    @Test
    void exportsStructuredJsonStageSnapshotForVisualization() {
        CompilationResult result = pipeline.compile("vis.java", "int x = 10 + 20;");
        String json = jsonExporter.toJson(result);

        assertTrue(json.contains("\"success\": true"));
        assertTrue(json.contains("\"sourceName\": \"vis.java\""));
        assertTrue(json.contains("\"tokens\": ["));
        assertTrue(json.contains("\"ast\": {"));
        assertTrue(json.contains("\"symbols\": ["));
        assertTrue(json.contains("\"name\": \"x\""));
        assertTrue(json.contains("\"type\": \"int\""));
        assertTrue(json.contains("\"constantValue\": \"30\""));
        assertTrue(json.contains("\"assembly\": \"default rel\\n"));
    }

    @Test
    void exportsActionableDiagnosticDetailsAndLocationsToJson() {
        CompilationResult result = pipeline.compile(
                "diagnostic.java",
                "int value = missing;");
        String json = jsonExporter.toJson(result);

        assertFalse(result.success());
        assertTrue(json.contains("\"code\": \"SEM001\""));
        assertTrue(json.contains("\"details\":"));
        assertTrue(json.contains("Declare 'missing'"));
        assertTrue(json.contains("\"location\":"));
        assertTrue(json.contains("\"line\":"));
        assertTrue(json.contains("\"column\":"));
        assertTrue(json.contains("\"offset\":"));
    }

    @Test
    void supportsSemanticOnlyCompilationWithoutBackendGeneration() {
        CompilationRequest request = new CompilationRequest(
                "semantic-only.java",
                "int a = 10;\nint b = a + 5;",
                false,
                X86AssemblyGenerator.TARGET_NAME);

        CompilationResult result = pipeline.compile(request);

        assertTrue(result.success(), result.formatDiagnostics(request.sourceCode()));
        assertTrue(result.failedStage().isEmpty());
        assertTrue(result.ast().isPresent());
        assertTrue(result.semanticResult().isPresent());
        assertTrue(result.assembly().isEmpty());
        assertEquals(2, result.semanticResult().orElseThrow().visibleSymbols().size());
    }

    @Test
    void compilesBooleanDeclarationsAssignmentsAndLiteralsEndToEnd() {
        String source = """
                boolean enabled = true;
                boolean disabled = false;
                boolean copied;
                copied = enabled;
                """;

        CompilationResult result = pipeline.compile("boolean.java", source);

        assertTrue(result.success(), result.formatDiagnostics(source));
        assertEquals(rkcc.compiler.types.BooleanType.BOOLEAN,
                result.semanticResult().orElseThrow().visibleSymbols().get("enabled").type());
        assertTrue(result.formattedAst().orElseThrow().contains("BooleanLiteral: true"));

        String assembly = result.assembly().orElseThrow();
        assertTrue(assembly.contains("v_enabled: resb 1"));
        assertTrue(assembly.contains("v_disabled: resb 1"));
        assertTrue(assembly.contains("v_copied: resb 1"));
        assertTrue(assembly.contains("mov ebx, 1"));
        assertTrue(assembly.contains("mov byte [v_enabled], bl"));
        assertTrue(assembly.contains("movzx ebx, byte [v_enabled]"));
        var firstDeclaration = (rkcc.compiler.ast.VariableDeclarationNode) result.ast()
                .orElseThrow().statements().get(0);
        assertTrue(result.semanticResult().orElseThrow().typedAst()
                .booleanConstantOf(firstDeclaration.initializer().orElseThrow()).orElseThrow());

        String json = jsonExporter.toJson(result);
        assertTrue(json.contains("\"resolvedType\": \"boolean\""));
        assertTrue(json.contains("\"constantValue\": \"true\""));
    }

    @Test
    void rejectsNumericBooleanAssignmentAndBooleanArithmetic() {
        CompilationResult mismatch = pipeline.compile("mismatch.java", "boolean enabled = 1;");
        assertFalse(mismatch.success());
        assertEquals(CompilationStage.SEMANTIC_ANALYSIS, mismatch.failedStage().orElseThrow());
        assertEquals(DiagnosticCode.TYP_TYPE_MISMATCH, mismatch.diagnostics().get(0).code());
        assertTrue(mismatch.assembly().isEmpty());

        CompilationResult arithmetic =
                pipeline.compile("arithmetic.java", "boolean enabled = true + false;");
        assertFalse(arithmetic.success());
        assertEquals(CompilationStage.SEMANTIC_ANALYSIS, arithmetic.failedStage().orElseThrow());
        assertEquals(DiagnosticCode.TYP_TYPE_MISMATCH, arithmetic.diagnostics().get(0).code());
        assertTrue(arithmetic.assembly().isEmpty());

        CompilationResult uninitialized =
                pipeline.compile("uninitialized.java", "boolean enabled; boolean copy = enabled;");
        assertFalse(uninitialized.success());
        assertEquals(DiagnosticCode.SEM_UNINITIALIZED_VARIABLE,
                uninitialized.diagnostics().get(0).code());
        assertTrue(uninitialized.assembly().isEmpty());
    }

    @Test
    void compilesBooleanLogicAndNumericComparisonsWithJavaPrecedence() {
        String source = """
                boolean precedence = true || false && false;
                boolean negated = !false;
                boolean equality = true == !false;
                boolean ordering = 1 + 2 * 3 >= 7;
                boolean floating = 0.0 / 0.0 != 1.0;
                """;

        CompilationResult result = pipeline.compile("boolean-operators.java", source);

        assertTrue(result.success(), result.formatDiagnostics(source));
        var unit = result.ast().orElseThrow();
        var typedAst = result.semanticResult().orElseThrow().typedAst();
        for (int i = 0; i < unit.statements().size(); i++) {
            var declaration = (VariableDeclarationNode) unit.statements().get(i);
            assertTrue(typedAst.booleanConstantOf(declaration.initializer().orElseThrow()).orElseThrow(),
                    declaration.name());
        }

        String assembly = result.assembly().orElseThrow();
        assertTrue(assembly.contains("ucomisd"));
        assertTrue(assembly.contains("jp "));
        assertTrue(assembly.contains("jge "));
        assertTrue(assembly.contains("je "));
        assertTrue(assembly.contains("setne "));
        assertTrue(assembly.contains("logical_short"));

        String guardedSource = "boolean guarded = false && (1 / 0 == 0);";
        CompilationResult guarded = pipeline.compile("short-circuit.java", guardedSource);
        assertTrue(guarded.success(), guarded.formatDiagnostics(guardedSource));
        String guardedAssembly = guarded.assembly().orElseThrow();
        assertTrue(guardedAssembly.indexOf("jz .L_logical_short")
                < guardedAssembly.indexOf("jz __div_zero"));
    }

    @Test
    void rejectsNonBooleanLogicalOperandsAndNonNumericRelationalOperands() {
        CompilationResult logical = pipeline.compile("bad-logical.java", "boolean value = 1 && true;");
        assertFalse(logical.success());
        assertEquals(CompilationStage.SEMANTIC_ANALYSIS, logical.failedStage().orElseThrow());
        assertEquals(DiagnosticCode.TYP_TYPE_MISMATCH, logical.diagnostics().get(0).code());
        assertTrue(logical.assembly().isEmpty());

        CompilationResult relational = pipeline.compile("bad-relational.java", "boolean value = true < false;");
        assertFalse(relational.success());
        assertEquals(CompilationStage.SEMANTIC_ANALYSIS, relational.failedStage().orElseThrow());
        assertEquals(DiagnosticCode.TYP_TYPE_MISMATCH, relational.diagnostics().get(0).code());
        assertTrue(relational.assembly().isEmpty());
    }

    @Test
    void compilesIfElseWithScopedBlocksAndDefiniteAssignmentMerge() {
        String source = """
                int selected;
                boolean condition = 2 < 3;
                if (condition) {
                    selected = 10;
                } else {
                    selected = 20;
                }
                int result = selected;
                """;

        CompilationResult result = pipeline.compile("if-else.java", source);

        assertTrue(result.success(), result.formatDiagnostics(source));
        assertTrue(result.formattedAst().orElseThrow().contains("IfStatement"));
        assertTrue(result.formattedAst().orElseThrow().contains("Block"));
        assertTrue(result.semanticResult().orElseThrow().visibleSymbols().containsKey("result"));
        String json = jsonExporter.toJson(result);
        assertTrue(json.contains("\"nodeKind\": \"IfStatement\""));
        assertTrue(json.contains("\"thenBranch\":"));
        assertTrue(json.contains("\"elseBranch\":"));
        String assembly = result.assembly().orElseThrow();
        assertTrue(assembly.contains("jz .L_if_else"));
        assertTrue(assembly.contains("jmp .L_if_end"));
        assertTrue(assembly.contains("v_selected: resd 1"));
    }

    @Test
    void validatesIfConditionsAndBranchDefiniteAssignment() {
        CompilationResult branchAssigned = pipeline.compile(
                "branch-assigned.java",
                "int value; boolean condition = true; "
                        + "if (condition) { value = 1; } else { value = 2; } int copy = value;");
        assertTrue(branchAssigned.success(), branchAssigned.formatDiagnostics(""));

        CompilationResult constantBranch = pipeline.compile(
                "constant-branch.java", "int value; if (true) { value = 1; } int copy = value;");
        assertTrue(constantBranch.success(), constantBranch.formatDiagnostics(""));

        CompilationResult maybeUnassigned = pipeline.compile(
                "maybe-unassigned.java",
                "boolean condition = true; int value; "
                        + "if (condition) { value = 1; } int copy = value;");
        assertFalse(maybeUnassigned.success());
        assertEquals(DiagnosticCode.SEM_UNINITIALIZED_VARIABLE,
                maybeUnassigned.diagnostics().get(0).code());

        CompilationResult badCondition = pipeline.compile("bad-condition.java", "if (1) { int value = 1; }");
        assertFalse(badCondition.success());
        assertEquals(DiagnosticCode.TYP_TYPE_MISMATCH, badCondition.diagnostics().get(0).code());
    }

    @Test
    void rejectsBlockLocalEscapingItsScopeAndDeclarationWithoutBranchBlock() {
        CompilationResult escaped = pipeline.compile(
                "escaped.java", "if (true) { int scoped = 1; } int copy = scoped;");
        assertFalse(escaped.success());
        assertEquals(DiagnosticCode.SEM_UNDEFINED_VARIABLE, escaped.diagnostics().get(0).code());

        CompilationResult nakedDeclaration = pipeline.compile(
                "naked-declaration.java", "if (true) int scoped = 1;");
        assertFalse(nakedDeclaration.success());
        assertEquals(CompilationStage.SYNTAX_ANALYSIS, nakedDeclaration.failedStage().orElseThrow());
    }

    @Test
    void compilesWhileAndThreeClauseForLoopsEndToEnd() {
        String source = """
                int counter = 0;
                while (counter < 2) {
                    counter = counter + 1;
                }
                int sum = 0;
                for (int index = 0; index < 3; index = index + 1) {
                    sum = sum + index;
                }
                int result = sum;
                """;

        CompilationResult result = pipeline.compile("loops.java", source);

        assertTrue(result.success(), result.formatDiagnostics(source));
        assertFalse(result.semanticResult().orElseThrow().visibleSymbols().containsKey("index"));
        assertTrue(result.semanticResult().orElseThrow().visibleSymbols().containsKey("result"));
        String formattedAst = result.formattedAst().orElseThrow();
        assertTrue(formattedAst.contains("WhileStatement"));
        assertTrue(formattedAst.contains("ForStatement"));
        String json = jsonExporter.toJson(result);
        assertTrue(json.contains("\"nodeKind\": \"WhileStatement\""));
        assertTrue(json.contains("\"nodeKind\": \"ForStatement\""));

        String assembly = result.assembly().orElseThrow();
        assertTrue(assembly.contains(".L_while_condition"));
        assertTrue(assembly.contains(".L_for_condition"));
        assertTrue(assembly.contains(".L_for_end"));
    }

    @Test
    void validatesLoopConditionsScopesAndLoopDefiniteAssignment() {
        CompilationResult whileCondition =
                pipeline.compile("while-condition.java", "while (1) { }");
        assertFalse(whileCondition.success());
        assertEquals(DiagnosticCode.TYP_TYPE_MISMATCH, whileCondition.diagnostics().get(0).code());

        CompilationResult badForCondition = pipeline.compile(
                "bad-for-condition.java", "for (int index = 0; 1; index = index + 1) { }");
        assertFalse(badForCondition.success());
        assertEquals(DiagnosticCode.TYP_TYPE_MISMATCH, badForCondition.diagnostics().get(0).code());

        CompilationResult forCondition = pipeline.compile(
                "for-condition.java", "for (int index = 0; index < 1; index = index + 1) { }");
        assertTrue(forCondition.success(), forCondition.formatDiagnostics(""));

        CompilationResult uninitializedAfterLoop = pipeline.compile(
                "loop-assignment.java",
                "boolean condition = false; int value; "
                        + "while (condition) { value = 1; } int copy = value;");
        assertFalse(uninitializedAfterLoop.success());
        assertEquals(DiagnosticCode.SEM_UNINITIALIZED_VARIABLE,
                uninitializedAfterLoop.diagnostics().get(0).code());

        CompilationResult escaped = pipeline.compile(
                "for-scope.java", "for (int index = 0; index < 1; index = index + 1) { } int copy = index;");
        assertFalse(escaped.success());
        assertEquals(DiagnosticCode.SEM_UNDEFINED_VARIABLE, escaped.diagnostics().get(0).code());

        CompilationResult omittedClauses = pipeline.compile(
                "for-omitted.java", "for (;;) { }");
        assertTrue(omittedClauses.success(), omittedClauses.formatDiagnostics(""));
        assertTrue(omittedClauses.formattedAst().orElseThrow().contains("True"));

        CompilationResult outerAssignment = pipeline.compile(
                "for-outer-assignment.java",
                "int index; for (index = 0; index < 1; index = index + 1) { } int copy = index;");
        assertTrue(outerAssignment.success(), outerAssignment.formatDiagnostics(""));
    }

    @Test
    void compilesBreakContinueAndIncrementDecrementUpdates() {
        String source = """
                int i = 0;
                while (i < 10) {
                    i++;
                    if (i == 2) {
                        continue;
                    }
                    if (i == 4) {
                        break;
                    }
                }
                int j = 0;
                for (; j < 3; ++j) {
                    j--;
                }
                """;

        CompilationResult result = pipeline.compile("loop-control.java", source);
        assertTrue(result.success(), result.formatDiagnostics(source));
        assertTrue(result.formattedAst().orElseThrow().contains("UpdateExpression"));
        assertTrue(result.assembly().orElseThrow().contains("jmp "));
        assertTrue(jsonExporter.toJson(result).contains("BreakStatement"));
    }

    @Test
    void rejectsLoopControlOutsideLoopsAndInvalidUpdateTargets() {
        CompilationResult breakOutside = pipeline.compile("break-outside.java", "break;");
        assertFalse(breakOutside.success());
        assertEquals(DiagnosticCode.SEM_CONTROL_FLOW, breakOutside.diagnostics().get(0).code());

        CompilationResult continueOutside = pipeline.compile("continue-outside.java", "continue;");
        assertFalse(continueOutside.success());
        assertEquals(DiagnosticCode.SEM_CONTROL_FLOW, continueOutside.diagnostics().get(0).code());

        CompilationResult booleanUpdate = pipeline.compile(
                "boolean-update.java", "boolean enabled = true; enabled++;");
        assertFalse(booleanUpdate.success());
        assertEquals(DiagnosticCode.TYP_TYPE_MISMATCH,
                booleanUpdate.diagnostics().get(0).code());

    }
}
