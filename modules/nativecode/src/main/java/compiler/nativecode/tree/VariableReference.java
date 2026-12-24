package compiler.nativecode.tree;

import compiler.nativecode.NativeType;

public final class VariableReference extends NativeExpression {
    private final String name;
    private final NativeType type;

    public VariableReference(String name, NativeType type) {
        if (name == null || name.isEmpty() || type == null) {
            throw new IllegalArgumentException("Variable name and type are required");
        }
        this.name = name;
        this.type = type;
    }

    public String getName() {
        return name;
    }

    @Override
    public NativeType getType() {
        return type;
    }
}