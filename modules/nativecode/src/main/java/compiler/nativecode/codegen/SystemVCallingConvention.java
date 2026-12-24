package compiler.nativecode.codegen;

import compiler.nativecode.NativeType;
import compiler.nativecode.tree.FunctionCall;
import compiler.nativecode.tree.NativeExpression;
import compiler.nativecode.tree.NativeFunction;
import compiler.nativecode.tree.NativeParameter;

import java.util.List;

/** Linux x86-64 integer calls. The frame starts with rsp aligned to 16 bytes. */
final class SystemVCallingConvention {
    private final String[] arguments = {"rdi", "rsi", "rdx", "rcx", "r8", "r9"};
    private final AssemblyWriter code;
    private int temporaryBytes;

    SystemVCallingConvention(AssemblyWriter code) {
        this.code = code;
    }

    void startFunction(String label, int frameSize) {
        temporaryBytes = 0;
        code.label(label);
        code.line("    push rbp");
        code.line("    mov rbp, rsp");
        if (frameSize > 0) code.line("    sub rsp, " + frameSize);
    }

    void receiveParameter(int index, int offset, NativeType type) {
        String register = arguments[index];
        if (type == NativeType.INT) {
            code.line("    movsxd rax, " + register32(index));
        } else {
            code.line("    mov rax, " + register);
        }
        code.line("    mov [rbp-" + offset + "], rax");
    }

    private String register32(int index) {
        String[] names = {"edi", "esi", "edx", "ecx", "r8d", "r9d"};
        return names[index];
    }

    void pushValue() {
        code.line("    push rax");
        temporaryBytes += 8;
    }

    void popValue(String register) {
        code.line("    pop " + register);
        temporaryBytes -= 8;
    }

    void call(FunctionCall call, FunctionTable functions, ExpressionGenerator expressions) {
        NativeFunction function = functions.get(call.getName());
        List<NativeParameter> parameters = function.getParameters();
        List<NativeExpression> values = call.getArguments();
        if (function.getReturnType() != call.getType() || parameters.size() != values.size()) {
            throw new IllegalArgumentException("Wrong signature for function: " + call.getName());
        }
        for (int i = 0; i < values.size(); i++) {
            checkConversion(values.get(i).getType(), parameters.get(i).getType());
        }
        // Evaluate left to right before loading registers, since arguments can call functions.
        for (NativeExpression value : values) {
            expressions.generate(value);
            pushValue();
        }
        for (int i = values.size() - 1; i >= 0; i--) popValue(arguments[i]);
        callAligned(functions.label(call.getName()));
    }

    void print() {
        code.line("    mov rsi, rax");
        code.line("    lea rdi, [rel print_format]");
        code.line("    xor eax, eax");
        callAligned("printf wrt ..plt");
    }

    void printNamed(String label) {
        code.line("    mov rdx, rax");
        code.line("    lea rsi, [rel " + label + "]");
        code.line("    lea rdi, [rel named_print_format]");
        code.line("    xor eax, eax");
        callAligned("printf wrt ..plt");
    }

    void exitWithError() {
        code.line("    mov edi, 1");
        code.line("    and rsp, -16");
        code.line("    call exit wrt ..plt");
    }

    void checkConversion(NativeType from, NativeType to) {
        if (!NativeParameter.isInteger(from) || !NativeParameter.isInteger(to)
                || (from == NativeType.LONG && to == NativeType.INT)) {
            throw new IllegalArgumentException("Cannot convert " + from + " to " + to);
        }
    }

    void returnValue(NativeType type) {
        if (type == NativeType.INT) code.line("    movsxd rax, eax");
    }

    private void callAligned(String name) {
        boolean padding = temporaryBytes % 16 != 0;
        if (padding) code.line("    sub rsp, 8");
        code.line("    call " + name);
        if (padding) code.line("    add rsp, 8");
    }

    void endFunction(String epilogue) {
        code.label(epilogue);
        code.line("    mov rsp, rbp");
        code.line("    pop rbp");
        code.line("    ret");
    }
}
