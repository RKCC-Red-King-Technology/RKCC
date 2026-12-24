package compiler.nativecode.tree;

import compiler.nativecode.NativeType;

public final class LogicalExpression extends NativeExpression {
    private final String operator;
    private final NativeExpression left;
    private final NativeExpression right;

    public LogicalExpression(String operator, NativeExpression left, NativeExpression right) {
        if (!("&&".equals(operator) || "||".equals(operator))) {
            throw new IllegalArgumentException("Unsupported logical operator: " + operator);
        }
        if (left == null || right == null || left.getType() != NativeType.BOOLEAN
                || right.getType() != NativeType.BOOLEAN) {
            throw new IllegalArgumentException("Logical operands must be boolean");
        }
        this.operator = operator;
        this.left = left;
        this.right = right;
    }

    public String getOperator() {
        return operator;
    }
    public NativeExpression getLeft() {
        return left;
    }
    public NativeExpression getRight() {
        return right;
    }

    @Override
    public NativeType getType() {
        return NativeType.BOOLEAN;
    }
}