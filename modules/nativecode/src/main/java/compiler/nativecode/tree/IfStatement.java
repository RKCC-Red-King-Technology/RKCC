package compiler.nativecode.tree;

import compiler.nativecode.NativeType;

public final class IfStatement extends NativeStatement {
    private final NativeExpression condition;
    private final NativeStatement thenBranch;
    private final NativeStatement elseBranch;

    public IfStatement(NativeExpression condition, NativeStatement thenBranch) {
        this(condition, thenBranch, null);
    }

    public IfStatement(NativeExpression condition, NativeStatement thenBranch, NativeStatement elseBranch) {
        if (condition == null || condition.getType() != NativeType.BOOLEAN || thenBranch == null) {
            throw new IllegalArgumentException("Boolean condition and then branch are required");
        }
        this.condition = condition;
        this.thenBranch = thenBranch;
        this.elseBranch = elseBranch;
    }

    public NativeExpression getCondition() {
        return condition;
    }
    public NativeStatement getThenBranch() {
        return thenBranch;
    }
    public NativeStatement getElseBranch() {
        return elseBranch;
    }
}