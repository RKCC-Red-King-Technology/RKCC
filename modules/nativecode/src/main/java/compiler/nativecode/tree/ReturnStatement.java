package compiler.nativecode.tree;

public final class ReturnStatement extends NativeStatement {
    private final NativeExpression value;

    public ReturnStatement(NativeExpression value) {
        this.value = value;
    }

    public NativeExpression getValue() {
        return value;
    }
}