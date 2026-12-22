package rkcc.compiler.ir;

/**
 * Typed Three-Address Code (TAC) opcodes preserving Java numeric and control-flow semantics.
 */
public enum TacOpcode {
    ASSIGN(false, false, false),
    ADD(true, false, false),
    SUB(true, false, false),
    MUL(true, false, false),
    DIV(true, false, false),
    MOD(true, false, false),
    BIT_AND(true, true, false),
    BIT_OR(true, true, false),
    BIT_XOR(true, true, false),
    SHL(true, true, false),
    SHR(true, true, false),
    USHR(true, true, false),
    NEG(false, false, false),
    UNARY_PLUS(false, false, false),
    BIT_NOT(false, true, false),
    CAST(false, false, false),
    LABEL(false, false, true),
    JUMP(false, false, true),
    BRANCH_IF_TRUE(false, false, true),
    BRANCH_IF_FALSE(false, false, true),
    NOP(false, false, false);

    private final boolean binary;
    private final boolean integralOnly;
    private final boolean controlFlow;

    TacOpcode(boolean binary, boolean integralOnly, boolean controlFlow) {
        this.binary = binary;
        this.integralOnly = integralOnly;
        this.controlFlow = controlFlow;
    }

    public boolean isBinary() {
        return binary;
    }

    public boolean isUnary() {
        return this == NEG || this == UNARY_PLUS || this == BIT_NOT || this == CAST;
    }

    public boolean isIntegralOnly() {
        return integralOnly;
    }

    public boolean isControlFlow() {
        return controlFlow;
    }

    public boolean isShift() {
        return this == SHL || this == SHR || this == USHR;
    }

    public boolean isCommutative() {
        return this == ADD || this == MUL || this == BIT_AND || this == BIT_OR || this == BIT_XOR;
    }
}
