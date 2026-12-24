package compiler.nativecode.tree;

import compiler.nativecode.NativeType;

public final class ComparisonExpression extends NativeExpression {
    private final String operator;
    private final NativeExpression left;
    private final NativeExpression right;

    public ComparisonExpression(String operator, NativeExpression left, NativeExpression right) {
        if (operator == null || left == null || right == null) {
            throw new IllegalArgumentException("Operator and operands are required");
        }
        if (!(operator.equals("==") || operator.equals("!=") || operator.equals("<")
                || operator.equals("<=") || operator.equals(">") || operator.equals(">="))) {
            throw new IllegalArgumentException("Unsupported comparison: " + operator);
        }
        if (left.getType() == NativeType.BOOLEAN || right.getType() == NativeType.BOOLEAN) {
            if (left.getType() != right.getType() || !(operator.equals("==") || operator.equals("!="))) {
                throw new IllegalArgumentException("Boolean comparison needs two booleans and == or !=");
            }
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