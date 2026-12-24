package compiler.nativecode.tree;

import compiler.nativecode.NativeType;
import compiler.nativecode.UnsupportedNativeFeatureException;

import java.util.ArrayList;
import java.util.List;

public final class NativeFunction {
    private final String name;
    private final List<NativeParameter> parameters;
    private final NativeType returnType;
    private final BlockStatement body;

    public NativeFunction(String name, List<NativeParameter> parameters, NativeType returnType,
            BlockStatement body) {
        if (name == null || name.isBlank() || parameters == null || !NativeParameter.isInteger(returnType)
                || body == null) {
            throw new IllegalArgumentException("Function needs a name, parameters, integer return type and body");
        }
        if (parameters.size() > 6) {
            throw new UnsupportedNativeFeatureException("more than 6 arguments", 1);
        }
        for (NativeParameter parameter : parameters) {
            if (parameter == null) {
                throw new IllegalArgumentException("Parameter is required");
            }
        }
        this.name = name;
        this.parameters = new ArrayList<NativeParameter>(parameters);
        this.returnType = returnType;
        this.body = body;
    }

    public String getName() {
        return name;
    }
    public List<NativeParameter> getParameters() {
        return new ArrayList<NativeParameter>(parameters);
    }
    public NativeType getReturnType() {
        return returnType;
    }
    public BlockStatement getBody() {
        return body;
    }
}