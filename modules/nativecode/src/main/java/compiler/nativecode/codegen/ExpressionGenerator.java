package compiler.nativecode.codegen;

import compiler.nativecode.NativeType;
import compiler.nativecode.tree.BinaryExpression;
import compiler.nativecode.tree.BooleanValue;
import compiler.nativecode.tree.ComparisonExpression;
import compiler.nativecode.tree.FunctionCall;
import compiler.nativecode.tree.IntegerValue;
import compiler.nativecode.tree.LogicalExpression;
import compiler.nativecode.tree.NativeExpression;
import compiler.nativecode.tree.NotExpression;
import compiler.nativecode.tree.VariableReference;

final class ExpressionGenerator {
    private final AssemblyWriter code;
    private final LocalVariableTable locals;
    private final String divisionError;
    private final SystemVCallingConvention convention;
    private final FunctionTable functions;

    ExpressionGenerator(AssemblyWriter code, LocalVariableTable locals, String divisionError,
            SystemVCallingConvention convention, FunctionTable functions) {
        this.code = code;
        this.locals = locals;
        this.divisionError = divisionError;
        this.convention = convention;
        this.functions = functions;
    }

    void generate(NativeExpression expression) {
        if (expression instanceof IntegerValue) {
            code.line("    mov rax, " + ((IntegerValue) expression).getValue());
        } else if (expression instanceof VariableReference) {
            VariableReference reference = (VariableReference) expression;
            LocalVariableTable.Local local = locals.get(reference.getName());
            if (local.getType() != reference.getType()) {
                throw new IllegalArgumentException("Wrong type for variable: " + reference.getName());
            }
            if (!local.isInitialized()) {
                throw new IllegalArgumentException("Variable is not initialized: " + local.getName());
            }
            code.line("    mov rax, [rbp-" + local.getOffset() + "]");
        } else if (expression instanceof FunctionCall) {
            if (functions == null) {
                throw new IllegalArgumentException("Function calls need a program");
            }
            convention.call((FunctionCall) expression, functions, this);
        } else if (expression instanceof BooleanValue) {
            code.line("    mov eax, " + (((BooleanValue) expression).getValue() ? 1 : 0));
        } else if (expression instanceof ComparisonExpression) {
            compare((ComparisonExpression) expression);
        } else if (expression instanceof LogicalExpression) {
            logical((LogicalExpression) expression);
        } else if (expression instanceof NotExpression) {
            generate(((NotExpression) expression).getValue());
            code.line("    xor eax, 1");
        } else if (expression instanceof BinaryExpression) {
            generateBinary((BinaryExpression) expression);
        } else {
            throw new IllegalArgumentException("Unknown expression type");
        }
    }

    private void compare(ComparisonExpression comparison) {
        generate(comparison.getLeft());
        convention.pushValue();
        generate(comparison.getRight());
        code.line("    mov r10, rax");
        convention.popValue("rax");
        code.line("    cmp rax, r10");
        String operator = comparison.getOperator();
        String instruction;
        if (operator.equals("==")) instruction = "sete";
        else if (operator.equals("!=")) instruction = "setne";
        else if (operator.equals("<")) instruction = "setl";
        else if (operator.equals("<=")) instruction = "setle";
        else if (operator.equals(">")) instruction = "setg";
        else instruction = "setge";
        code.line("    " + instruction + " al");
        code.line("    movzx eax, al");
    }

    private void logical(LogicalExpression logical) {
        String end = code.newLabel("logical_end");
        generate(logical.getLeft());
        code.line("    test eax, eax");
        if (logical.getOperator().equals("&&")) code.line("    jz " + end);
        else code.line("    jnz " + end);
        generate(logical.getRight());
        code.label(end);
    }

    private void generateBinary(BinaryExpression binary) {
        generate(binary.getLeft());
        convention.pushValue();
        generate(binary.getRight());
        code.line("    mov r10, rax");
        convention.popValue("rax");

        String operator = binary.getOperator();
        if (operator.equals("+")) code.line("    add rax, r10");
        else if (operator.equals("-")) code.line("    sub rax, r10");
        else if (operator.equals("*")) code.line("    imul rax, r10");
        else divide(operator.equals("%"));

        // Keep Java int results sign-extended after 32-bit wraparound.
        if (binary.getType() == NativeType.INT) code.line("    movsxd rax, eax");
    }

    private void divide(boolean remainder) {
        String safe = code.newLabel("divide");
        String done = code.newLabel("division_done");
        code.line("    test r10, r10");
        code.line("    jz " + divisionError);
        // idiv traps on Long.MIN_VALUE / -1, which Java wraps.
        code.line("    mov rcx, 0x8000000000000000");
        code.line("    cmp rax, rcx");
        code.line("    jne " + safe);
        code.line("    cmp r10, -1");
        code.line("    jne " + safe);
        if (remainder) code.line("    xor eax, eax");
        code.line("    jmp " + done);
        code.label(safe);
        code.line("    cqo");
        code.line("    idiv r10");
        if (remainder) code.line("    mov rax, rdx");
        code.label(done);
    }
}
