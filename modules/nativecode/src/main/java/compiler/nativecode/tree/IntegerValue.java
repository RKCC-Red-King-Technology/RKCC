package compiler.nativecode.tree;

import compiler.nativecode.NativeType;

public final class IntegerValue extends NativeExpression {
    private final long value;
    private final NativeType type;

    public IntegerValue(long value) {
        this(value, NativeType.LONG);
    }

    public IntegerValue(long value, NativeType type) {
        if (type == null || type == NativeType.BOOLEAN) {
            throw new IllegalArgumentException("Integer type is required");
        }
        if (type == NativeType.INT && (value < Integer.MIN_VALUE || value > Integer.MAX_VALUE)) {
            throw new IllegalArgumentException("Value does not fit in an int: " + value);
        }
        this.value = value;
        this.type = type;
    }

    public long getValue() {
        return value;
    }

    @Override
    public NativeType getType() {
        return type;
    }
}