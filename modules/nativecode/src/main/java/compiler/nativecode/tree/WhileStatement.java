package compiler.nativecode.tree;

import compiler.nativecode.NativeType;

public final class WhileStatement extends NativeStatement {
    private final NativeExpression condition;
    private final NativeStatement body;

    public WhileStatement(NativeExpression condition, NativeStatement body) {
        if (condition == null || condition.getType() != NativeType.BOOLEAN || body == null) {
            throw new IllegalArgumentException("Boolean condition and body are required");
        }
        this.condition = condition;
        this.body = body;
    }

    public NativeExpression getCondition() {
        return condition;
    }
    public NativeStatement getBody() {
        return body;
    }
}