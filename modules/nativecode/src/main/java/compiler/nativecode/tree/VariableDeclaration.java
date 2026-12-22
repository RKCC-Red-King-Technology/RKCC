package compiler.nativecode.tree;

import compiler.nativecode.NativeType;

public final class VariableDeclaration extends NativeStatement {
    private final String name;
    private final NativeType type;
    private final NativeExpression value;

    public VariableDeclaration(String name, NativeType type, NativeExpression value) {
        if (name == null || name.isEmpty() || type == null) {
            throw new IllegalArgumentException("Variable name and type are required");
        }
        this.name = name;
        this.type = type;
        this.value = value;
    }

    public String getName() {
        return name;
    }
    public NativeType getType() {
        return type;
    }
    public NativeExpression getValue() {
        return value;
    }
}