package rkcc.compiler.integration;

import java.util.List;
import rkcc.compiler.ast.AssignmentNode;
import rkcc.compiler.ast.AstNode;
import rkcc.compiler.ast.BinaryExpressionNode;
import rkcc.compiler.ast.BooleanLiteralNode;
import rkcc.compiler.ast.BlockStatementNode;
import rkcc.compiler.ast.CastExpressionNode;
import rkcc.compiler.ast.CharacterLiteralNode;
import rkcc.compiler.ast.CompilationUnit;
import rkcc.compiler.ast.Expression;
import rkcc.compiler.ast.ForStatementNode;
import rkcc.compiler.ast.FloatingPointLiteralNode;
import rkcc.compiler.ast.IntegerLiteralNode;
import rkcc.compiler.ast.IfStatementNode;
import rkcc.compiler.ast.Statement;
import rkcc.compiler.ast.UnaryExpressionNode;
import rkcc.compiler.ast.UpdateExpressionNode;
import rkcc.compiler.ast.BreakStatementNode;
import rkcc.compiler.ast.ContinueStatementNode;
import rkcc.compiler.ast.ExpressionStatementNode;
import rkcc.compiler.ast.VariableDeclarationNode;
import rkcc.compiler.ast.VariableReferenceNode;
import rkcc.compiler.ast.WhileStatementNode;
import rkcc.compiler.semantic.SemanticAstAdapter;
import rkcc.compiler.semantic.SemanticNode;

/**
 * Adapts Jatin's concrete {@link AstNode} hierarchy into Janesh's parser-neutral
 * {@link SemanticNode} tree while retaining original {@code sourceNode} references
 * for accurate diagnostics, {@code TypedAst} mapping, and code generation.
 */
public final class AstSemanticAdapter implements SemanticAstAdapter {

    @Override
    public SemanticNode adapt(AstNode root) {
        if (root == null) {
            throw new IllegalArgumentException("root must not be null");
        }
        if (root instanceof CompilationUnit unit) {
            List<SemanticNode> children = unit.statements().stream()
                    .map(this::adaptStatement)
                    .toList();
            return new SemanticNode(
                    unit,
                    SemanticNode.Kind.PROGRAM,
                    null,
                    null,
                    null,
                    null,
                    false,
                    children);
        }
        if (root instanceof Statement stmt) {
            return adaptStatement(stmt);
        }
        if (root instanceof Expression expr) {
            return adaptExpression(expr);
        }
        throw new IllegalArgumentException("Unsupported AST root node: " + root.getClass().getName());
    }

    private SemanticNode adaptStatement(Statement statement) {
        if (statement instanceof BlockStatementNode block) {
            List<SemanticNode> children = block.statements().stream()
                    .map(this::adaptStatement)
                    .toList();
            return SemanticNode.block(block, children);
        }
        if (statement instanceof IfStatementNode conditional) {
            SemanticNode condition = adaptExpression(conditional.condition());
            SemanticNode thenBranch = adaptStatement(conditional.thenBranch());
            SemanticNode elseBranch = conditional.elseBranch()
                    .map(this::adaptStatement)
                    .orElse(null);
            return SemanticNode.ifStatement(conditional, condition, thenBranch, elseBranch);
        }
        if (statement instanceof WhileStatementNode loop) {
            return SemanticNode.whileStatement(
                    loop, adaptExpression(loop.condition()), adaptStatement(loop.body()));
        }
        if (statement instanceof ForStatementNode loop) {
            SemanticNode initializer = loop.initializer()
                    .map(this::adaptStatement)
                    .orElseGet(SemanticNode::empty);
            SemanticNode condition = loop.condition()
                    .map(this::adaptExpression)
                    .orElseGet(SemanticNode::empty);
            SemanticNode update = loop.update()
                    .map(this::adaptStatement)
                    .orElseGet(SemanticNode::empty);
            return SemanticNode.forStatement(
                    loop, initializer, condition, update, adaptStatement(loop.body()));
        }
        if (statement instanceof VariableDeclarationNode decl) {
            SemanticNode initializer = decl.initializer().map(this::adaptExpression).orElse(null);
            return SemanticNode.declaration(decl, decl.name(), decl.typeName(), false, initializer);
        }
        if (statement instanceof AssignmentNode assign) {
            return SemanticNode.assignment(assign, assign.variableName(), adaptExpression(assign.value()));
        }
        if (statement instanceof BreakStatementNode breakStatement) {
            return SemanticNode.breakStatement(breakStatement);
        }
        if (statement instanceof ContinueStatementNode continueStatement) {
            return SemanticNode.continueStatement(continueStatement);
        }
        if (statement instanceof ExpressionStatementNode expressionStatement) {
            return SemanticNode.node(
                    expressionStatement,
                    SemanticNode.Kind.EXPRESSION_STATEMENT,
                    adaptExpression(expressionStatement.expression()));
        }
        throw new IllegalArgumentException("Unsupported AST statement node: " + statement.getClass().getName());
    }

    private SemanticNode adaptExpression(Expression expression) {
        if (expression instanceof IntegerLiteralNode intLit) {
            return SemanticNode.integerLiteral(intLit, intLit.lexeme());
        }
        if (expression instanceof FloatingPointLiteralNode fpLit) {
            return SemanticNode.floatingLiteral(fpLit, fpLit.lexeme());
        }
        if (expression instanceof CharacterLiteralNode charLit) {
            return SemanticNode.characterLiteral(charLit, charLit.lexeme());
        }
        if (expression instanceof BooleanLiteralNode boolLit) {
            return SemanticNode.booleanLiteral(boolLit, boolLit.lexeme());
        }
        if (expression instanceof VariableReferenceNode varRef) {
            return SemanticNode.identifier(varRef, varRef.name());
        }
        if (expression instanceof UnaryExpressionNode unary) {
            return SemanticNode.unary(unary, unary.operator().lexeme(), adaptExpression(unary.operand()));
        }
        if (expression instanceof UpdateExpressionNode update) {
            return SemanticNode.update(
                    update,
                    update.variableName(),
                    update.operator().lexeme(),
                    update.prefix());
        }
        if (expression instanceof CastExpressionNode cast) {
            return SemanticNode.cast(cast, cast.targetType(), adaptExpression(cast.operand()));
        }
        if (expression instanceof BinaryExpressionNode binary) {
            return SemanticNode.binary(
                    binary,
                    binary.operator().lexeme(),
                    adaptExpression(binary.left()),
                    adaptExpression(binary.right()));
        }
        throw new IllegalArgumentException("Unsupported AST expression node: " + expression.getClass().getName());
    }
}
