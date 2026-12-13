package rkcc.compiler.types;

/**
 * Java's primitive {@code boolean} type.
 */
public enum BooleanType implements TypeDescriptor {
    BOOLEAN;

    @Override
    public String typeName() {
        return "boolean";
    }

    @Override
    public TypeCategory category() {
        return TypeCategory.BOOLEAN;
    }

    @Override
    public int byteSize() {
        return 1;
    }

    @Override
    public boolean isSigned() {
        return false;
    }

    @Override
    public boolean isPrimitive() {
        return true;
    }

    @Override
    public boolean isAssignableTo(TypeDescriptor target) {
        return this == target;
    }

    @Override
    public String toString() {
        return typeName();
    }
}
