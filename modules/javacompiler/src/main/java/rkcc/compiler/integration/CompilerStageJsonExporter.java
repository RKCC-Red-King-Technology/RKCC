package rkcc.compiler.integration;

import java.math.BigInteger;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import rkcc.compiler.ast.AssignmentNode;
import rkcc.compiler.ast.AstNode;
import rkcc.compiler.ast.BinaryExpressionNode;
import rkcc.compiler.ast.BooleanLiteralNode;
import rkcc.compiler.ast.BlockStatementNode;
import rkcc.compiler.ast.BreakStatementNode;
import rkcc.compiler.ast.CastExpressionNode;
import rkcc.compiler.ast.CharacterLiteralNode;
import rkcc.compiler.ast.CompilationUnit;
import rkcc.compiler.ast.ForStatementNode;
import rkcc.compiler.ast.FloatingPointLiteralNode;
import rkcc.compiler.ast.IntegerLiteralNode;
import rkcc.compiler.ast.IfStatementNode;
import rkcc.compiler.ast.ContinueStatementNode;
import rkcc.compiler.ast.ExpressionStatementNode;
import rkcc.compiler.ast.Statement;
import rkcc.compiler.ast.UnaryExpressionNode;
import rkcc.compiler.ast.UpdateExpressionNode;
import rkcc.compiler.ast.VariableDeclarationNode;
import rkcc.compiler.ast.VariableReferenceNode;
import rkcc.compiler.ast.WhileStatementNode;
import rkcc.compiler.diagnostics.Diagnostic;
import rkcc.compiler.diagnostics.SourceLocation;
import rkcc.compiler.diagnostics.SourceSpan;
import rkcc.compiler.lexer.Token;
import rkcc.compiler.semantic.SemanticAnalysisResult;
import rkcc.compiler.semantic.Symbol;
import rkcc.compiler.semantic.TypedAst;
import rkcc.compiler.types.FloatingPointType;
import rkcc.compiler.types.NumericType;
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
                true);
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
        Optional<Boolean> booleanConstant = (typedAst != null)
                ? typedAst.booleanConstantOf(node)
                : Optional.empty();

        String constantJson = constant
                .map(c -> quote(c.toString()))
                .or(() -> floatingConstant.map(v -> quote(formatFloatingConstant(v, resolvedType.orElse(null)))))
                .or(() -> booleanConstant.map(v -> quote(v.toString())))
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
        } else if (node instanceof BreakStatementNode) {
            appendField(out, depth + 1, "kind", "\"break\"", true);
        } else if (node instanceof ContinueStatementNode) {
            appendField(out, depth + 1, "kind", "\"continue\"", true);
        } else if (node instanceof ExpressionStatementNode expressionStatement) {
            indent(out, depth + 1).append("\"expression\": ");
            appendAstNode(out, expressionStatement.expression(), typedAst, depth + 1);
            out.append('\n');
        } else if (node instanceof BlockStatementNode block) {
            indent(out, depth + 1).append("\"statements\": [\n");
            for (int i = 0; i < block.statements().size(); i++) {
                indent(out, depth + 2);
                appendAstNode(out, block.statements().get(i), typedAst, depth + 2);
                if (i + 1 < block.statements().size()) {
                    out.append(',');
                }
                out.append('\n');
            }
            indent(out, depth + 1).append("]\n");
        } else if (node instanceof IfStatementNode conditional) {
            indent(out, depth + 1).append("\"condition\": ");
            appendAstNode(out, conditional.condition(), typedAst, depth + 1);
            out.append(",\n");
            indent(out, depth + 1).append("\"thenBranch\": ");
            appendAstNode(out, conditional.thenBranch(), typedAst, depth + 1);
            out.append(",\n");
            indent(out, depth + 1).append("\"elseBranch\": ");
            if (conditional.elseBranch().isPresent()) {
                appendAstNode(out, conditional.elseBranch().get(), typedAst, depth + 1);
            } else {
                out.append("null");
            }
            out.append('\n');
        } else if (node instanceof WhileStatementNode loop) {
            indent(out, depth + 1).append("\"condition\": ");
            appendAstNode(out, loop.condition(), typedAst, depth + 1);
            out.append(",\n");
            indent(out, depth + 1).append("\"body\": ");
            appendAstNode(out, loop.body(), typedAst, depth + 1);
            out.append('\n');
        } else if (node instanceof ForStatementNode loop) {
            indent(out, depth + 1).append("\"initializer\": ");
            if (loop.initializer().isPresent()) {
                appendAstNode(out, loop.initializer().get(), typedAst, depth + 1);
            } else {
                out.append("null");
            }
            out.append(",\n");
            indent(out, depth + 1).append("\"condition\": ");
            if (loop.condition().isPresent()) {
                appendAstNode(out, loop.condition().get(), typedAst, depth + 1);
            } else {
                out.append("null");
            }
            out.append(",\n");
            indent(out, depth + 1).append("\"update\": ");
            if (loop.update().isPresent()) {
                appendAstNode(out, loop.update().get(), typedAst, depth + 1);
            } else {
                out.append("null");
            }
            out.append(",\n");
            indent(out, depth + 1).append("\"body\": ");
            appendAstNode(out, loop.body(), typedAst, depth + 1);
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
        } else if (node instanceof UpdateExpressionNode update) {
            appendStringField(out, depth + 1, "operator", update.operator().lexeme(), false);
            appendStringField(out, depth + 1, "variable", update.variableName(), false);
            appendField(out, depth + 1, "prefix", Boolean.toString(update.prefix()), true);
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
        } else if (node instanceof BooleanLiteralNode boolLit) {
            appendStringField(out, depth + 1, "lexeme", boolLit.lexeme(), true);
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
            boolean floatingPoint = sym.type() instanceof NumericType numeric && numeric.isFloatingPoint();
            int bitWidth = sym.type() instanceof NumericType numeric
                    ? numeric.bitWidth()
                    : sym.type().byteSize() * Byte.SIZE;
            appendField(out, 4, "floatingPoint", Boolean.toString(floatingPoint), false);
            appendField(out, 4, "bitWidth", Integer.toString(bitWidth), false);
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
            appendOptionalLocationField(out, 3, d.location(), false);
            appendOptionalDetailsField(out, 3, d.details(), false);
            appendOptionalSpanField(out, 3, d.span(), true);
            indent(out, 2).append('}');
            if (i + 1 < diagnostics.size()) {
                out.append(',');
            }
            out.append('\n');
        }
        indent(out, 1).append("],\n");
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

    private static void appendOptionalDetailsField(
            StringBuilder out,
            int depth,
            Optional<String> details,
            boolean last) {
        appendField(
                out,
                depth,
                "details",
                details.map(CompilerStageJsonExporter::quote).orElse("null"),
                last);
    }

    private static void appendOptionalSpanField(
            StringBuilder out,
            int depth,
            Optional<SourceSpan> span,
            boolean last) {
        if (span.isEmpty()) {
            appendField(out, depth, "span", "null", last);
            return;
        }
        SourceSpan value = span.get();
        indent(out, depth).append("\"span\": {\"start\": ")
                .append(locationJson(value.start()))
                .append(", \"end\": ")
                .append(locationJson(value.end()))
                .append('}');
        if (!last) {
            out.append(',');
        }
        out.append('\n');
    }

    private static String locationJson(SourceLocation location) {
        return "{\"line\": " + location.line()
                + ", \"column\": " + location.column()
                + ", \"offset\": " + location.offset()
                + '}';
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
