package rkcc.compiler.integration;

import java.math.BigInteger;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import rkcc.compiler.ast.AssignmentNode;
import rkcc.compiler.ast.AstNode;
import rkcc.compiler.ast.BinaryExpressionNode;
import rkcc.compiler.ast.CastExpressionNode;
import rkcc.compiler.ast.CharacterLiteralNode;
import rkcc.compiler.ast.CompilationUnit;
import rkcc.compiler.ast.FloatingPointLiteralNode;
import rkcc.compiler.ast.IntegerLiteralNode;
import rkcc.compiler.ast.Statement;
import rkcc.compiler.ast.UnaryExpressionNode;
import rkcc.compiler.ast.VariableDeclarationNode;
import rkcc.compiler.ast.VariableReferenceNode;
import rkcc.compiler.diagnostics.Diagnostic;
import rkcc.compiler.diagnostics.SourceLocation;
import rkcc.compiler.graph.CallGraph;
import rkcc.compiler.graph.ControlFlowGraph;
import rkcc.compiler.graph.DependencyGraph;
import rkcc.compiler.ir.TacBasicBlock;
import rkcc.compiler.ir.TacInstruction;
import rkcc.compiler.ir.TacOperand;
import rkcc.compiler.ir.TacProgram;
import rkcc.compiler.lexer.Token;
import rkcc.compiler.semantic.SemanticAnalysisResult;
import rkcc.compiler.semantic.Symbol;
import rkcc.compiler.semantic.TypedAst;
import rkcc.compiler.types.FloatingPointType;
import rkcc.compiler.types.TypeDescriptor;

/**
 * Serializes {@link CompilationResult} stage outputs into structured JSON for
 * CLI inspection, debugging, and future RKCC Studio visualization without
 * introducing external JSON dependencies or JavaFX coupling.
 */
public final class CompilerStageJsonExporter {

    /**
     * Converts {@code result} into a formatted JSON string containing status,
     * tokens, AST, symbol table, typed nodes, diagnostics, and generated assembly.
     *
     * @param result non-null compilation result
     * @return pretty-printed JSON payload
     */
    public String toJson(CompilationResult result) {
        if (result == null) {
            throw new IllegalArgumentException("result must not be null");
        }
        StringBuilder out = new StringBuilder();
        out.append("{\n");
        appendField(out, 1, "success", Boolean.toString(result.success()), false);
        appendStringField(out, 1, "sourceName", result.sourceName(), false);
        appendStringField(out, 1, "targetArchitecture", result.targetArchitecture(), false);
        appendField(
                out,
                1,
                "failedStage",
                result.failedStage().map(s -> quote(s.name())).orElse("null"),
                false);

        appendTokens(out, result.tokens());
        appendAst(out, result.ast(), result.semanticResult());
        appendSemantic(out, result.semanticResult());
        appendDiagnostics(out, result.diagnostics());
        appendField(
                out,
                1,
                "assembly",
                result.assembly().map(CompilerStageJsonExporter::quote).orElse("null"),
                false);
        appendTac(out, "tac", result.tacProgram());
        appendTac(out, "optimizedTac", result.optimizedTacProgram());
        appendDependencyGraph(out, result.dependencyGraph());
        appendControlFlowGraph(out, result.controlFlowGraph());
        appendCallGraph(out, result.callGraph());
        appendMetrics(out, result.metrics());
        appendCapabilities(out);
        out.append("}\n");
        return out.toString();
    }

    private void appendTokens(StringBuilder out, List<Token> tokens) {
        indent(out, 1).append("\"tokens\": [\n");
        for (int i = 0; i < tokens.size(); i++) {
            Token token = tokens.get(i);
            indent(out, 2).append("{\n");
            appendStringField(out, 3, "type", token.type().name(), false);
            appendStringField(out, 3, "lexeme", token.lexeme(), false);
            appendLocationField(out, 3, token.location(), true);
            indent(out, 2).append('}');
            if (i + 1 < tokens.size()) {
                out.append(',');
            }
            out.append('\n');
        }
        indent(out, 1).append("],\n");
    }

    private void appendAst(
            StringBuilder out,
            Optional<CompilationUnit> ast,
            Optional<SemanticAnalysisResult> semanticResult) {
        if (ast.isEmpty()) {
            indent(out, 1).append("\"ast\": null,\n");
            return;
        }
        TypedAst typedAst = semanticResult.map(SemanticAnalysisResult::typedAst).orElse(null);
        indent(out, 1).append("\"ast\": ");
        appendAstNode(out, ast.get(), typedAst, 1);
        out.append(",\n");
    }

    private void appendAstNode(
            StringBuilder out,
            AstNode node,
            TypedAst typedAst,
            int depth) {
        out.append("{\n");
        appendStringField(out, depth + 1, "nodeKind", node.nodeKind(), false);

        Optional<TypeDescriptor> resolvedType = (typedAst != null)
                ? typedAst.typeOf(node).or(node::typeDescriptor)
                : node.typeDescriptor();
        Optional<BigInteger> constant = (typedAst != null)
                ? typedAst.constantOf(node)
                : Optional.empty();
        Optional<Double> floatingConstant = (typedAst != null)
                ? typedAst.floatingConstantOf(node)
                : Optional.empty();

        String constantJson = constant
                .map(c -> quote(c.toString()))
                .or(() -> floatingConstant.map(v -> quote(formatFloatingConstant(v, resolvedType.orElse(null)))))
                .orElse("null");

        appendField(
                out,
                depth + 1,
                "resolvedType",
                resolvedType.map(t -> quote(t.typeName())).orElse("null"),
                false);
        appendField(
                out,
                depth + 1,
                "constantValue",
                constantJson,
                false);
        appendOptionalLocationField(out, depth + 1, node.location(), false);

        if (node instanceof CompilationUnit unit) {
            indent(out, depth + 1).append("\"statements\": [\n");
            List<Statement> stmts = unit.statements();
            for (int i = 0; i < stmts.size(); i++) {
                indent(out, depth + 2);
                appendAstNode(out, stmts.get(i), typedAst, depth + 2);
                if (i + 1 < stmts.size()) {
                    out.append(',');
                }
                out.append('\n');
            }
            indent(out, depth + 1).append("]\n");
        } else if (node instanceof VariableDeclarationNode decl) {
            appendStringField(out, depth + 1, "declaredType", decl.typeName(), false);
            appendStringField(out, depth + 1, "name", decl.name(), false);
            if (decl.initializer().isPresent()) {
                indent(out, depth + 1).append("\"initializer\": ");
                appendAstNode(out, decl.initializer().get(), typedAst, depth + 1);
                out.append('\n');
            } else {
                appendField(out, depth + 1, "initializer", "null", true);
            }
        } else if (node instanceof AssignmentNode assign) {
            appendStringField(out, depth + 1, "target", assign.variableName(), false);
            indent(out, depth + 1).append("\"value\": ");
            appendAstNode(out, assign.value(), typedAst, depth + 1);
            out.append('\n');
        } else if (node instanceof BinaryExpressionNode bin) {
            appendStringField(out, depth + 1, "operator", bin.operator().lexeme(), false);
            indent(out, depth + 1).append("\"left\": ");
            appendAstNode(out, bin.left(), typedAst, depth + 1);
            out.append(",\n");
            indent(out, depth + 1).append("\"right\": ");
            appendAstNode(out, bin.right(), typedAst, depth + 1);
            out.append('\n');
        } else if (node instanceof UnaryExpressionNode un) {
            appendStringField(out, depth + 1, "operator", un.operator().lexeme(), false);
            indent(out, depth + 1).append("\"operand\": ");
            appendAstNode(out, un.operand(), typedAst, depth + 1);
            out.append('\n');
        } else if (node instanceof CastExpressionNode cast) {
            appendStringField(out, depth + 1, "targetType", cast.targetType(), false);
            indent(out, depth + 1).append("\"operand\": ");
            appendAstNode(out, cast.operand(), typedAst, depth + 1);
            out.append('\n');
        } else if (node instanceof IntegerLiteralNode intLit) {
            appendStringField(out, depth + 1, "lexeme", intLit.lexeme(), true);
        } else if (node instanceof FloatingPointLiteralNode fpLit) {
            appendStringField(out, depth + 1, "lexeme", fpLit.lexeme(), true);
        } else if (node instanceof CharacterLiteralNode charLit) {
            appendStringField(out, depth + 1, "lexeme", charLit.lexeme(), true);
        } else if (node instanceof VariableReferenceNode ref) {
            appendStringField(out, depth + 1, "name", ref.name(), true);
        } else {
            appendStringField(out, depth + 1, "class", node.getClass().getSimpleName(), true);
        }

        indent(out, depth).append('}');
    }

    private void appendSemantic(StringBuilder out, Optional<SemanticAnalysisResult> semanticResult) {
        if (semanticResult.isEmpty()) {
            indent(out, 1).append("\"semantic\": null,\n");
            return;
        }
        SemanticAnalysisResult res = semanticResult.get();
        indent(out, 1).append("\"semantic\": {\n");
        appendField(out, 2, "success", Boolean.toString(res.success()), false);
        indent(out, 2).append("\"symbols\": [\n");
        List<Map.Entry<String, Symbol>> entries = List.copyOf(res.visibleSymbols().entrySet());
        for (int i = 0; i < entries.size(); i++) {
            Symbol sym = entries.get(i).getValue();
            indent(out, 3).append("{\n");
            appendStringField(out, 4, "name", sym.name(), false);
            appendStringField(out, 4, "type", sym.type().typeName(), false);
            appendStringField(out, 4, "category", sym.type().category().name(), false);
            appendField(out, 4, "floatingPoint", Boolean.toString(sym.type().isFloatingPoint()), false);
            appendField(out, 4, "bitWidth", Integer.toString(sym.type().bitWidth()), false);
            appendField(out, 4, "signed", Boolean.toString(sym.type().isSigned()), false);
            appendField(out, 4, "scopeDepth", Integer.toString(sym.scopeDepth()), false);
            appendField(out, 4, "final", Boolean.toString(sym.isFinal()), false);
            appendField(
                    out,
                    4,
                    "constantValue",
                    sym.constantValue().map(c -> quote(c.toString())).orElse("null"),
                    false);
            appendOptionalLocationField(
                    out,
                    4,
                    Optional.ofNullable(sym.declarationLocation()),
                    true);
            indent(out, 3).append('}');
            if (i + 1 < entries.size()) {
                out.append(',');
            }
            out.append('\n');
        }
        indent(out, 2).append("]\n");
        indent(out, 1).append("},\n");
    }

    private void appendDiagnostics(StringBuilder out, List<Diagnostic> diagnostics) {
        indent(out, 1).append("\"diagnostics\": [\n");
        for (int i = 0; i < diagnostics.size(); i++) {
            Diagnostic d = diagnostics.get(i);
            indent(out, 2).append("{\n");
            appendStringField(out, 3, "code", d.code().code(), false);
            appendStringField(out, 3, "severity", d.severity().name(), false);
            appendStringField(out, 3, "phase", d.phase().name(), false);
            appendStringField(out, 3, "message", d.message(), false);
            appendOptionalLocationField(out, 3, d.location(), true);
            indent(out, 2).append('}');
            if (i + 1 < diagnostics.size()) {
                out.append(',');
            }
            out.append('\n');
        }
        indent(out, 1).append("],\n");
    }

    private void appendTac(StringBuilder out, String key, Optional<TacProgram> tacOpt) {
        if (tacOpt.isEmpty()) {
            appendField(out, 1, key, "null", false);
            return;
        }
        TacProgram tac = tacOpt.get();
        indent(out, 1).append(quote(key)).append(": {\n");
        appendStringField(out, 2, "sourceName", tac.sourceName(), false);
        appendField(out, 2, "instructionCount", Integer.toString(tac.instructions().size()), false);
        appendField(out, 2, "temporaryCount", Integer.toString(tac.temporaryCount()), false);
        appendField(out, 2, "basicBlockCount", Integer.toString(tac.basicBlocks().size()), false);

        indent(out, 2).append("\"instructions\": [\n");
        List<TacInstruction> insns = tac.instructions();
        for (int i = 0; i < insns.size(); i++) {
            TacInstruction insn = insns.get(i);
            indent(out, 3).append("{\n");
            appendField(out, 4, "index", Integer.toString(insn.index()), false);
            appendStringField(out, 4, "opcode", insn.opcode().name(), false);
            appendField(out, 4, "destination",
                    insn.destination().map(d -> quote(d.format())).orElse("null"), false);

            indent(out, 4).append("\"operands\": [");
            for (int j = 0; j < insn.operands().size(); j++) {
                if (j > 0) out.append(", ");
                out.append(quote(insn.operands().get(j).format()));
            }
            out.append("],\n");

            indent(out, 4).append("\"operandTypes\": [");
            for (int j = 0; j < insn.operands().size(); j++) {
                if (j > 0) out.append(", ");
                TacOperand op = insn.operands().get(j);
                out.append(op.type().map(t -> quote(t.typeName())).orElse("null"));
            }
            out.append("],\n");

            appendField(out, 4, "resultType",
                    insn.resultType().map(t -> quote(t.typeName())).orElse("null"), false);
            appendOptionalLocationField(out, 4, insn.metadata().sourceLocation(), false);
            indent(out, 4).append("\"metadata\": {");
            out.append("\"basicBlockId\": ").append(quote(insn.metadata().basicBlockId()))
                    .append(", \"mayTrap\": ").append(insn.metadata().mayTrap())
                    .append(", \"synthetic\": ").append(insn.metadata().synthetic())
                    .append("}\n");

            indent(out, 3).append('}');
            if (i + 1 < insns.size()) out.append(',');
            out.append('\n');
        }
        indent(out, 2).append("],\n");

        indent(out, 2).append("\"basicBlocks\": [\n");
        List<TacBasicBlock> blocks = tac.basicBlocks();
        for (int i = 0; i < blocks.size(); i++) {
            TacBasicBlock b = blocks.get(i);
            indent(out, 3).append("{")
                    .append("\"id\": ").append(quote(b.id()))
                    .append(", \"index\": ").append(b.index())
                    .append(", \"instructionCount\": ").append(b.instructions().size())
                    .append(", \"entry\": ").append(b.entry())
                    .append(", \"exit\": ").append(b.exit())
                    .append('}');
            if (i + 1 < blocks.size()) out.append(',');
            out.append('\n');
        }
        indent(out, 2).append("]\n");
        indent(out, 1).append("},\n");
    }

    private void appendDependencyGraph(StringBuilder out, Optional<DependencyGraph> depOpt) {
        if (depOpt.isEmpty()) {
            appendField(out, 1, "dependencyGraph", "null", false);
            return;
        }
        DependencyGraph graph = depOpt.get();
        indent(out, 1).append("\"dependencyGraph\": {\n");
        indent(out, 2).append("\"nodes\": [\n");
        List<DependencyGraph.Node> nodes = graph.nodes();
        for (int i = 0; i < nodes.size(); i++) {
            DependencyGraph.Node n = nodes.get(i);
            indent(out, 3).append("{")
                    .append("\"id\": ").append(quote(n.id()))
                    .append(", \"instructionIndex\": ").append(n.instructionIndex())
                    .append(", \"blockId\": ").append(quote(n.blockId()))
                    .append(", \"opcode\": ").append(quote(n.opcode().name()))
                    .append(", \"label\": ").append(quote(n.label()))
                    .append('}');
            if (i + 1 < nodes.size()) out.append(',');
            out.append('\n');
        }
        indent(out, 2).append("],\n");
        indent(out, 2).append("\"edges\": [\n");
        List<DependencyGraph.Edge> edges = graph.edges();
        for (int i = 0; i < edges.size(); i++) {
            DependencyGraph.Edge e = edges.get(i);
            indent(out, 3).append("{")
                    .append("\"id\": ").append(quote(e.id()))
                    .append(", \"source\": ").append(quote(e.sourceNodeId()))
                    .append(", \"target\": ").append(quote(e.targetNodeId()))
                    .append(", \"kind\": ").append(quote(e.kind().name()))
                    .append(", \"symbol\": ").append(quote(e.symbol()))
                    .append(", \"interBlock\": ").append(e.interBlock())
                    .append('}');
            if (i + 1 < edges.size()) out.append(',');
            out.append('\n');
        }
        indent(out, 2).append("]\n");
        indent(out, 1).append("},\n");
    }

    private void appendControlFlowGraph(StringBuilder out, Optional<ControlFlowGraph> cfgOpt) {
        if (cfgOpt.isEmpty()) {
            appendField(out, 1, "controlFlowGraph", "null", false);
            return;
        }
        ControlFlowGraph cfg = cfgOpt.get();
        indent(out, 1).append("\"controlFlowGraph\": {\n");
        appendStringField(out, 2, "entryBlockId", cfg.entryBlockId(), false);
        appendStringField(out, 2, "exitBlockId", cfg.exitBlockId(), false);
        appendField(out, 2, "hasLoops", Boolean.toString(cfg.hasLoops()), false);

        indent(out, 2).append("\"blocks\": [\n");
        List<ControlFlowGraph.BlockNode> blocks = cfg.blocks();
        for (int i = 0; i < blocks.size(); i++) {
            ControlFlowGraph.BlockNode b = blocks.get(i);
            indent(out, 3).append("{")
                    .append("\"id\": ").append(quote(b.id()))
                    .append(", \"entry\": ").append(b.entry())
                    .append(", \"exit\": ").append(b.exit())
                    .append(", \"instructionCount\": ").append(b.instructionCount())
                    .append(", \"reachable\": ").append(b.reachable())
                    .append('}');
            if (i + 1 < blocks.size()) out.append(',');
            out.append('\n');
        }
        indent(out, 2).append("],\n");

        indent(out, 2).append("\"edges\": [\n");
        List<ControlFlowGraph.Edge> edges = cfg.edges();
        for (int i = 0; i < edges.size(); i++) {
            ControlFlowGraph.Edge e = edges.get(i);
            indent(out, 3).append("{")
                    .append("\"id\": ").append(quote(e.id()))
                    .append(", \"source\": ").append(quote(e.sourceBlockId()))
                    .append(", \"target\": ").append(quote(e.targetBlockId()))
                    .append(", \"kind\": ").append(quote(e.kind().name()))
                    .append('}');
            if (i + 1 < edges.size()) out.append(',');
            out.append('\n');
        }
        indent(out, 2).append("],\n");

        indent(out, 2).append("\"unsupportedControlFlowFeatures\": [");
        for (int i = 0; i < cfg.unsupportedControlFlowFeatures().size(); i++) {
            if (i > 0) out.append(", ");
            out.append(quote(cfg.unsupportedControlFlowFeatures().get(i)));
        }
        out.append("]\n");
        indent(out, 1).append("},\n");
    }

    private void appendCallGraph(StringBuilder out, Optional<CallGraph> cgOpt) {
        if (cgOpt.isEmpty()) {
            appendField(out, 1, "callGraph", "null", false);
            return;
        }
        CallGraph cg = cgOpt.get();
        indent(out, 1).append("\"callGraph\": {\n");
        appendField(out, 2, "supported", Boolean.toString(cg.supported()), false);
        appendField(out, 2, "blockedReason", cg.blockedReason().map(CompilerStageJsonExporter::quote).orElse("null"), false);
        appendField(out, 2, "entryMethodId", cg.entryMethodId().map(CompilerStageJsonExporter::quote).orElse("null"), false);
        indent(out, 2).append("\"methods\": [");
        List<CallGraph.MethodNode> methods = cg.methods();
        for (int i = 0; i < methods.size(); i++) {
            CallGraph.MethodNode m = methods.get(i);
            if (i > 0) out.append(", ");
            out.append("{\"id\": ").append(quote(m.id()))
                    .append(", \"name\": ").append(quote(m.name()))
                    .append(", \"signature\": ").append(quote(m.signature()))
                    .append(", \"entry\": ").append(m.entry()).append('}');
        }
        out.append("],\n");
        indent(out, 2).append("\"edges\": [");
        List<CallGraph.CallEdge> edges = cg.edges();
        for (int i = 0; i < edges.size(); i++) {
            CallGraph.CallEdge e = edges.get(i);
            if (i > 0) out.append(", ");
            out.append("{\"id\": ").append(quote(e.id()))
                    .append(", \"caller\": ").append(quote(e.callerId()))
                    .append(", \"callee\": ").append(quote(e.calleeId()))
                    .append(", \"kind\": ").append(quote(e.kind().name()))
                    .append(", \"callSiteCount\": ").append(e.callSiteCount()).append('}');
        }
        out.append("]\n");
        indent(out, 1).append("},\n");
    }

    private void appendMetrics(StringBuilder out, Optional<CompilerMetrics> metricsOpt) {
        if (metricsOpt.isEmpty()) {
            appendField(out, 1, "metrics", "null", false);
            return;
        }
        CompilerMetrics m = metricsOpt.get();
        indent(out, 1).append("\"metrics\": {\n");
        appendNullableNumber(out, 2, "astGenerationTimeNanos", m.astGenerationTimeNanos(), false);
        appendNullableNumber(out, 2, "semanticAnalysisTimeNanos", m.semanticAnalysisTimeNanos(), false);
        appendNullableNumber(out, 2, "tacGenerationTimeNanos", m.tacGenerationTimeNanos(), false);
        appendNullableNumber(out, 2, "dependencyGraphTimeNanos", m.dependencyGraphTimeNanos(), false);
        appendNullableNumber(out, 2, "cfgGenerationTimeNanos", m.cfgGenerationTimeNanos(), false);
        appendNullableNumber(out, 2, "callGraphTimeNanos", m.callGraphTimeNanos(), false);
        appendNullableNumber(out, 2, "optimizationTimeNanos", m.optimizationTimeNanos(), false);
        appendNullableNumber(out, 2, "assemblyGenerationTimeNanos", m.assemblyGenerationTimeNanos(), false);
        appendNullableNumber(out, 2, "tacInstructionCountBeforeOpt", m.tacInstructionCountBeforeOpt(), false);
        appendNullableNumber(out, 2, "tacInstructionCountAfterOpt", m.tacInstructionCountAfterOpt(), false);
        appendNullableNumber(out, 2, "temporaryVariableCount", m.temporaryVariableCount(), false);
        appendNullableNumber(out, 2, "dependencyGraphNodeCount", m.dependencyGraphNodeCount(), false);
        appendNullableNumber(out, 2, "dependencyGraphEdgeCount", m.dependencyGraphEdgeCount(), false);
        appendNullableNumber(out, 2, "cfgNodeCount", m.cfgNodeCount(), false);
        appendNullableNumber(out, 2, "cfgEdgeCount", m.cfgEdgeCount(), false);
        appendNullableNumber(out, 2, "basicBlockCount", m.basicBlockCount(), false);
        appendNullableNumber(out, 2, "callGraphNodeCount", m.callGraphNodeCount(), false);
        appendNullableNumber(out, 2, "callGraphEdgeCount", m.callGraphEdgeCount(), true);
        indent(out, 1).append("},\n");
    }

    private void appendCapabilities(StringBuilder out) {
        indent(out, 1).append("\"capabilities\": {\n");
        appendField(out, 2, "methodsSupported", "false", false);
        appendField(out, 2, "controlFlowBranchesSupported", "false", false);
        appendField(out, 2, "tacCodegenAvailable", "true", true);
        indent(out, 1).append("}\n");
    }

    private static void appendNullableNumber(
            StringBuilder out, int depth, String key, Number val, boolean last) {
        appendField(out, depth, key, val == null ? "null" : val.toString(), last);
    }

    private static void appendLocationField(
            StringBuilder out,
            int depth,
            SourceLocation loc,
            boolean last) {
        indent(out, depth).append("\"location\": {")
                .append("\"line\": ").append(loc.line())
                .append(", \"column\": ").append(loc.column())
                .append(", \"offset\": ").append(loc.offset())
                .append('}');
        if (!last) {
            out.append(',');
        }
        out.append('\n');
    }

    private static void appendOptionalLocationField(
            StringBuilder out,
            int depth,
            Optional<SourceLocation> loc,
            boolean last) {
        if (loc.isPresent()) {
            appendLocationField(out, depth, loc.get(), last);
        } else {
            appendField(out, depth, "location", "null", last);
        }
    }

    private static void appendStringField(
            StringBuilder out,
            int depth,
            String key,
            String value,
            boolean last) {
        appendField(out, depth, key, quote(value), last);
    }

    private static void appendField(
            StringBuilder out,
            int depth,
            String key,
            String rawJsonValue,
            boolean last) {
        indent(out, depth).append(quote(key)).append(": ").append(rawJsonValue);
        if (!last) {
            out.append(',');
        }
        out.append('\n');
    }

    private static String formatFloatingConstant(Double value, TypeDescriptor type) {
        if (type == FloatingPointType.FLOAT) {
            return Float.toString(value.floatValue());
        }
        return Double.toString(value);
    }

    private static StringBuilder indent(StringBuilder out, int depth) {
        return out.append("  ".repeat(depth));
    }

    private static String quote(String value) {
        if (value == null) {
            return "null";
        }
        StringBuilder sb = new StringBuilder(value.length() + 2);
        sb.append('"');
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            switch (ch) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\b' -> sb.append("\\b");
                case '\f' -> sb.append("\\f");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                default -> {
                    if (ch < 0x20) {
                        sb.append(String.format("\\u%04x", (int) ch));
                    } else {
                        sb.append(ch);
                    }
                }
            }
        }
        sb.append('"');
        return sb.toString();
    }
}
