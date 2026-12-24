package compiler.nativecode.tree;

public final class PrintStatement extends NativeStatement {
    private final NativeExpression value;
    private final String name;

    public PrintStatement(NativeExpression value) {
        this(null, value);
    }

    public PrintStatement(String name, NativeExpression value) {
        if (value == null) {
            throw new IllegalArgumentException("Value is required");
        }
        if (name != null && name.isBlank()) {
            throw new IllegalArgumentException("Invalid variable name");
        }
        this.name = name;
        this.value = value;
    }

    public NativeExpression getValue() {
        return value;
    }
    public String getName() {
        return name;
    }
}
