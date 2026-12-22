package compiler.nativecode.tree;

import compiler.nativecode.NativeType;
import compiler.nativecode.UnsupportedNativeFeatureException;

import java.util.ArrayList;
import java.util.List;

public final class FunctionCall extends NativeExpression {
    private final String name;
    private final List<NativeExpression> arguments;
    private final NativeType type;

    public FunctionCall(String name, List<NativeExpression> arguments, NativeType type) {
        if (name == null || name.isBlank() || arguments == null || !NativeParameter.isInteger(type)) {
            throw new IllegalArgumentException("Call needs a name, arguments and integer result type");
        }
        if (arguments.size() > 6) {
            throw new UnsupportedNativeFeatureException("more than 6 arguments", 1);
        }
        for (NativeExpression argument : arguments) {
            if (argument == null || !NativeParameter.isInteger(argument.getType())) {
                throw new IllegalArgumentException("Function arguments must be int or long");
            }
        }
        this.name = name;
        this.arguments = new ArrayList<NativeExpression>(arguments);
        this.type = type;
    }

    public String getName() {
        return name;
    }
    public List<NativeExpression> getArguments() {
        return new ArrayList<NativeExpression>(arguments);
    }

    @Override
    public NativeType getType() {
        return type;
    }
}