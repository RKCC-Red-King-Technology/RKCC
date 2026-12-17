package rkcc.compiler.semantic;

import java.util.List;
import java.util.Objects;
import rkcc.compiler.ast.AstNode;

/**
 * Parser-neutral semantic view of one AST node. Jatin's concrete AST can be
 * adapted to this shape without changing the semantic engine.
 *
 * <p>Child conventions: declarations have zero or one initializer; assignments
 * have one RHS child; binary expressions have left/right children; unary and
 * cast expressions have one child; blocks/programs contain statements.</p>
 */
public record SemanticNode(
        AstNode sourceNode,
        Kind kind,
        String name,
        String typeName,
        String operator,
        String literal,
        boolean isFinal,
        List<SemanticNode> children) {

    public enum Kind {
        PROGRAM, BLOCK, IF_STATEMENT, WHILE_STATEMENT, FOR_STATEMENT, BREAK_STATEMENT, CONTINUE_STATEMENT, EMPTY,
        VARIABLE_DECLARATION, ASSIGNMENT, EXPRESSION_STATEMENT, UPDATE_EXPRESSION,
        IDENTIFIER, INTEGER_LITERAL, FLOATING_LITERAL, CHARACTER_LITERAL, BOOLEAN_LITERAL, BINARY_EXPRESSION,
        UNARY_EXPRESSION, CAST_EXPRESSION
    }

    public SemanticNode {
        Objects.requireNonNull(kind, "kind");
        children = List.copyOf(Objects.requireNonNull(children, "children"));
    }

    public static SemanticNode node(AstNode source, Kind kind, SemanticNode... children) {
        return new SemanticNode(source, kind, null, null, null, null, false, List.of(children));
    }

    public static SemanticNode block(AstNode source, List<SemanticNode> statements) {
        return new SemanticNode(source, Kind.BLOCK, null, null, null, null, false, statements);
    }

    public static SemanticNode ifStatement(
            AstNode source, SemanticNode condition, SemanticNode thenBranch, SemanticNode elseBranch) {
        return new SemanticNode(source, Kind.IF_STATEMENT, null, null, null, null, false,
                elseBranch == null
                        ? List.of(condition, thenBranch)
                        : List.of(condition, thenBranch, elseBranch));
    }

    public static SemanticNode whileStatement(AstNode source, SemanticNode condition, SemanticNode body) {
        return node(source, Kind.WHILE_STATEMENT, condition, body);
    }

    public static SemanticNode forStatement(
            AstNode source,
            SemanticNode initializer,
            SemanticNode condition,
            SemanticNode update,
            SemanticNode body) {
        return node(source, Kind.FOR_STATEMENT, initializer, condition, update, body);
    }

    public static SemanticNode breakStatement(AstNode source) {
        return node(source, Kind.BREAK_STATEMENT);
    }

    public static SemanticNode continueStatement(AstNode source) {
        return node(source, Kind.CONTINUE_STATEMENT);
    }

    public static SemanticNode empty() {
        return node(null, Kind.EMPTY);
    }

    public static SemanticNode declaration(AstNode source, String name, String typeName,
                                            boolean isFinal, SemanticNode initializer) {
        return new SemanticNode(source, Kind.VARIABLE_DECLARATION, name, typeName,
                null, null, isFinal, initializer == null ? List.of() : List.of(initializer));
    }

    public static SemanticNode identifier(AstNode source, String name) {
        return new SemanticNode(source, Kind.IDENTIFIER, name, null, null, null, false, List.of());
    }

    public static SemanticNode integerLiteral(AstNode source, String literal) {
        return new SemanticNode(source, Kind.INTEGER_LITERAL, null, null, null, literal, false, List.of());
    }

    public static SemanticNode floatingLiteral(AstNode source, String literal) {
        return new SemanticNode(source, Kind.FLOATING_LITERAL, null, null, null, literal, false, List.of());
    }

    public static SemanticNode characterLiteral(AstNode source, String literal) {
        return new SemanticNode(source, Kind.CHARACTER_LITERAL, null, null, null, literal, false, List.of());
    }

    public static SemanticNode booleanLiteral(AstNode source, String literal) {
        return new SemanticNode(source, Kind.BOOLEAN_LITERAL, null, null, null, literal, false, List.of());
    }

    public static SemanticNode binary(AstNode source, String operator, SemanticNode left, SemanticNode right) {
        return new SemanticNode(source, Kind.BINARY_EXPRESSION, null, null, operator, null,
                false, List.of(left, right));
    }

    public static SemanticNode unary(AstNode source, String operator, SemanticNode operand) {
        return new SemanticNode(source, Kind.UNARY_EXPRESSION, null, null, operator, null,
                false, List.of(operand));
    }

    public static SemanticNode cast(AstNode source, String targetType, SemanticNode operand) {
        return new SemanticNode(source, Kind.CAST_EXPRESSION, null, targetType, null, null,
                false, List.of(operand));
    }

    public static SemanticNode assignment(AstNode source, String name, SemanticNode value) {
        return new SemanticNode(source, Kind.ASSIGNMENT, name, null, "=", null,
                false, List.of(value));
    }

    public static SemanticNode update(AstNode source, String name, String operator, boolean prefix) {
        return new SemanticNode(source, Kind.UPDATE_EXPRESSION, name, null, operator,
                Boolean.toString(prefix), false, List.of());
    }

    public SemanticNode child(int index) {
        if (index < 0 || index >= children.size()) {
            throw new IllegalArgumentException(kind + " expects child " + index
                    + " but has " + children.size() + " child(ren)");
        }
        return children.get(index);
    }
}
