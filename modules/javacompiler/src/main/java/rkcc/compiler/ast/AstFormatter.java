package rkcc.compiler.ast;

/**
 * Formats a compilation unit as an indented, human-readable AST.
 */
public final class AstFormatter {

    /**
     * Formats a compilation unit and its child nodes.
     *
     * @param compilationUnit parsed source unit to format
     * @return the formatted AST
     * @throws IllegalArgumentException if the compilation unit is null
     */
    public String format(CompilationUnit compilationUnit) {
        if (compilationUnit == null) {
            throw new IllegalArgumentException("compilationUnit must not be null");
        }

        StringBuilder output = new StringBuilder();
        appendNode(compilationUnit, 0, output);
        return output.toString();
    }

    private void appendNode(AstNode node, int depth, StringBuilder output) {
        if (node instanceof CompilationUnit unit) {
            appendLine(output, depth, "CompilationUnit");
            for (Statement statement : unit.statements()) {
                appendNode(statement, depth + 1, output);
            }
        } else if (node instanceof VariableDeclarationNode declaration) {
            appendLine(output, depth, "VariableDeclaration");
            appendLine(output, depth + 1, "Type: " + declaration.typeName());
            appendLine(output, depth + 1, "Name: " + declaration.name());
            declaration.initializer().ifPresent(initializer -> {
                appendLine(output, depth + 1, "Initializer:");
                appendNode(initializer, depth + 2, output);
            });
        } else if (node instanceof AssignmentNode assignment) {
            appendLine(output, depth, "Assignment");
            appendLine(output, depth + 1, "Target: " + assignment.variableName());
            appendLine(output, depth + 1, "Value:");
            appendNode(assignment.value(), depth + 2, output);
        } else if (node instanceof BreakStatementNode) {
            appendLine(output, depth, "BreakStatement");
        } else if (node instanceof ContinueStatementNode) {
            appendLine(output, depth, "ContinueStatement");
        } else if (node instanceof ExpressionStatementNode expressionStatement) {
            appendLine(output, depth, "ExpressionStatement");
            appendNode(expressionStatement.expression(), depth + 1, output);
        } else if (node instanceof BlockStatementNode block) {
            appendLine(output, depth, "Block");
            for (Statement statement : block.statements()) {
                appendNode(statement, depth + 1, output);
            }
        } else if (node instanceof IfStatementNode conditional) {
            appendLine(output, depth, "IfStatement");
            appendLine(output, depth + 1, "Condition:");
            appendNode(conditional.condition(), depth + 2, output);
            appendLine(output, depth + 1, "Then:");
            appendNode(conditional.thenBranch(), depth + 2, output);
            conditional.elseBranch().ifPresent(elseBranch -> {
                appendLine(output, depth + 1, "Else:");
                appendNode(elseBranch, depth + 2, output);
            });
        } else if (node instanceof WhileStatementNode loop) {
            appendLine(output, depth, "WhileStatement");
            appendLine(output, depth + 1, "Condition:");
            appendNode(loop.condition(), depth + 2, output);
            appendLine(output, depth + 1, "Body:");
            appendNode(loop.body(), depth + 2, output);
        } else if (node instanceof ForStatementNode loop) {
            appendLine(output, depth, "ForStatement");
            appendLine(output, depth + 1, "Initializer:");
            loop.initializer().ifPresentOrElse(
                    initializer -> appendNode(initializer, depth + 2, output),
                    () -> appendLine(output, depth + 2, "Empty"));
            appendLine(output, depth + 1, "Condition:");
            loop.condition().ifPresentOrElse(
                    condition -> appendNode(condition, depth + 2, output),
                    () -> appendLine(output, depth + 2, "True"));
            appendLine(output, depth + 1, "Update:");
            loop.update().ifPresentOrElse(
                    update -> appendNode(update, depth + 2, output),
                    () -> appendLine(output, depth + 2, "Empty"));
            appendLine(output, depth + 1, "Body:");
            appendNode(loop.body(), depth + 2, output);
        } else if (node instanceof BinaryExpressionNode binary) {
            appendLine(output, depth, "BinaryExpression: " + binary.operator().lexeme());
            appendNode(binary.left(), depth + 1, output);
            appendNode(binary.right(), depth + 1, output);
        } else if (node instanceof UnaryExpressionNode unary) {
            appendLine(output, depth, "UnaryExpression: " + unary.operator().lexeme());
            appendNode(unary.operand(), depth + 1, output);
        } else if (node instanceof UpdateExpressionNode update) {
            appendLine(output, depth, "UpdateExpression: " + update.operator().lexeme()
                    + " (" + (update.prefix() ? "prefix" : "postfix") + ")");
            appendLine(output, depth + 1, "Variable: " + update.variableName());
        } else if (node instanceof CastExpressionNode cast) {
            appendLine(output, depth, "CastExpression: (" + cast.targetType() + ")");
            appendNode(cast.operand(), depth + 1, output);
        } else if (node instanceof IntegerLiteralNode literal) {
            appendLine(output, depth, "IntegerLiteral: " + literal.lexeme());
        } else if (node instanceof FloatingPointLiteralNode fpLiteral) {
            appendLine(output, depth, "FloatingPointLiteral: " + fpLiteral.lexeme());
        } else if (node instanceof CharacterLiteralNode character) {
            appendLine(output, depth, "CharacterLiteral: " + character.lexeme());
        } else if (node instanceof BooleanLiteralNode literal) {
            appendLine(output, depth, "BooleanLiteral: " + literal.lexeme());
        } else if (node instanceof VariableReferenceNode reference) {
            appendLine(output, depth, "VariableReference: " + reference.name());
        } else {
            throw new IllegalArgumentException("Unsupported AST node: " + node.getClass().getName());
        }
    }

    private static void appendLine(StringBuilder output, int depth, String line) {
        if (output.length() > 0) {
            output.append('\n');
        }
        output.append("  ".repeat(depth)).append(line);
    }
}
