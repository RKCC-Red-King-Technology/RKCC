package compiler.nativecode.tree;

public final class Assignment extends NativeStatement {
    private final String name;
    private final NativeExpression value;

    public Assignment(String name, NativeExpression value) {
        if (name == null || name.isEmpty() || value == null) {
            throw new IllegalArgumentException("Variable name and value are required");
        }
        this.name = name;
        this.value = value;
    }

    public String getName() {
        return name;
    }
    public NativeExpression getValue() {
        return value;
    }
}