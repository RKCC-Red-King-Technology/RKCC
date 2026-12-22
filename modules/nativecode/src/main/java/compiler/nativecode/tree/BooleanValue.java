package compiler.nativecode.tree;

import compiler.nativecode.NativeType;

public final class BooleanValue extends NativeExpression {
    private final boolean value;

    public BooleanValue(boolean value) {
        this.value = value;
    }
    public boolean getValue() {
        return value;
    }

    @Override
    public NativeType getType() {
        return NativeType.BOOLEAN;
    }
}