package compiler.nativecode.tree;

import compiler.nativecode.NativeType;

/** Base class for the expression tree used by native code generation. */
public abstract class NativeExpression {
    NativeExpression() { }

    public abstract NativeType getType();
}