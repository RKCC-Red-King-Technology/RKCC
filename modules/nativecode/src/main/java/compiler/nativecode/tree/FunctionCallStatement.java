package compiler.nativecode.tree;

public final class FunctionCallStatement extends NativeStatement {
    private final FunctionCall call;

    public FunctionCallStatement(FunctionCall call) {
        if (call == null) {
            throw new IllegalArgumentException("Call is required");
        }
        this.call = call;
    }

    public FunctionCall getCall() {
        return call;
    }
}