package compiler.nativecode.tree;

import compiler.nativecode.NativeType;

public final class NotExpression extends NativeExpression {
    private final NativeExpression value;

    public NotExpression(NativeExpression value) {
        if (value == null || value.getType() != NativeType.BOOLEAN) {
            throw new IllegalArgumentException("Operand must be boolean");
        }
        this.value = value;
    }

    public NativeExpression getValue() {
        return value;
    }

    @Override
    public NativeType getType() {
        return NativeType.BOOLEAN;
    }
}