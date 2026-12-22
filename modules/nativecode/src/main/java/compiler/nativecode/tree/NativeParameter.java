package compiler.nativecode.tree;

import compiler.nativecode.NativeType;

public final class NativeParameter {
    private final String name;
    private final NativeType type;

    public NativeParameter(String name, NativeType type) {
        if (name == null || name.isBlank() || !isInteger(type)) {
            throw new IllegalArgumentException("Parameter needs a name and int or long type");
        }
        this.name = name;
        this.type = type;
    }

    public static boolean isInteger(NativeType type) {
        return type == NativeType.INT || type == NativeType.LONG;
    }

    public String getName() {
        return name;
    }
    public NativeType getType() {
        return type;
    }
}