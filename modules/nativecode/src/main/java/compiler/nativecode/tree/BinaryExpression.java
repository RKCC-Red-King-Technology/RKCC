package compiler.nativecode.tree;

import compiler.nativecode.NativeType;

public final class BinaryExpression extends NativeExpression {
    private final String operator;
    private final NativeExpression left;
    private final NativeExpression right;
    private final NativeType type;

    public BinaryExpression(String operator, NativeExpression left, NativeExpression right) {
        this(operator, left, right, resultType(left, right));
    }

    private static NativeType resultType(NativeExpression left, NativeExpression right) {
        if (left != null && right != null && left.getType() == NativeType.INT && right.getType() == NativeType.INT) {
            return NativeType.INT;
        }
        return NativeType.LONG;
    }

    public BinaryExpression(String operator, NativeExpression left, NativeExpression right, NativeType type) {
        if (operator == null || left == null || right == null || type == null) {
            throw new IllegalArgumentException("Operator, operands and type are required");
        }
        if (!isSupportedOperator(operator)) {
            throw new IllegalArgumentException("Unsupported operator: " + operator);
        }
        if (left.getType() == NativeType.BOOLEAN || right.getType() == NativeType.BOOLEAN
                || type == NativeType.BOOLEAN) {
            throw new IllegalArgumentException("Arithmetic needs integer operands and result");
        }
        if (type == NativeType.INT
                && (left.getType() != NativeType.INT || right.getType() != NativeType.INT)) {
            throw new IllegalArgumentException("An int expression needs int operands");
        }
        this.operator = operator;
        this.left = left;
        this.right = right;
        this.type = type;
    }

    static boolean isSupportedOperator(String operator) {
        return operator.equals("+") || operator.equals("-") || operator.equals("*")
                || operator.equals("/") || operator.equals("%");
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
        return type;
    }
}
