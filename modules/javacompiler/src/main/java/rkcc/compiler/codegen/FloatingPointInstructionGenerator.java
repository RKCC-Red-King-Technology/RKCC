package rkcc.compiler.codegen;

import java.util.List;
import java.util.Set;
import rkcc.compiler.diagnostics.DiagnosticCode;
import rkcc.compiler.types.FloatingPointType;
import rkcc.compiler.types.IntegerType;

/** Emits x86-64 SSE/SSE2 instructions for IEEE 754 float/double arithmetic and JLS numeric conversions. */
public class FloatingPointInstructionGenerator {
    private static final Set<String> CALLER_SAVED_GP = Set.of("rsi", "rdi", "r8", "r9", "r10", "r11");

    private final AssemblyEmitter emitter;
    private final MemoryAllocator memory;

    public FloatingPointInstructionGenerator(AssemblyEmitter emitter, MemoryAllocator memory) {
        this.emitter = emitter;
        this.memory = memory;
    }

    public void loadConstant(String xmmReg, FloatingPointType type, String constLabel) {
        if (type == FloatingPointType.FLOAT) {
            emitter.emit("movss", xmmReg, "dword [" + constLabel + "]");
        } else {
            emitter.emit("movsd", xmmReg, "qword [" + constLabel + "]");
        }
    }

    public void loadVariable(String xmmReg, FloatingPointType type, String memOperand) {
        if (type == FloatingPointType.FLOAT) {
            emitter.emit("movss", xmmReg, memOperand);
        } else {
            emitter.emit("movsd", xmmReg, memOperand);
        }
    }

    public void storeVariable(String memOperand, FloatingPointType type, String xmmReg) {
        if (type == FloatingPointType.FLOAT) {
            emitter.emit("movss", memOperand, xmmReg);
        } else {
            emitter.emit("movsd", memOperand, xmmReg);
        }
    }

    public void negate(String xmmReg, FloatingPointType type) {
        memory.markFloatingSignMaskNeeded();
        if (type == FloatingPointType.FLOAT) {
            emitter.emit("movss", "xmm0", "dword [__f32_sign_mask]");
            emitter.emit("xorps", xmmReg, "xmm0");
        } else {
            emitter.emit("movsd", "xmm0", "qword [__f64_sign_mask]");
            emitter.emit("xorpd", xmmReg, "xmm0");
        }
    }

    public void binary(
            String op,
            String leftXmm,
            String rightXmm,
            FloatingPointType type,
            List<String> liveScratchGp,
            List<String> liveOtherXmm) {
        boolean isFloat = type == FloatingPointType.FLOAT;
        switch (op) {
            case "+" -> emitter.emit(isFloat ? "addss" : "addsd", leftXmm, rightXmm);
            case "-" -> emitter.emit(isFloat ? "subss" : "subsd", leftXmm, rightXmm);
            case "*" -> emitter.emit(isFloat ? "mulss" : "mulsd", leftXmm, rightXmm);
            case "/" -> emitter.emit(isFloat ? "divss" : "divsd", leftXmm, rightXmm);
            case "%" -> emitRemainder(leftXmm, rightXmm, type, liveScratchGp, liveOtherXmm);
            default -> throw new AssemblyException(
                    DiagnosticCode.GEN_UNSUPPORTED_OPERATION,
                    "Unsupported floating-point operator: " + op,
                    null);
        }
    }

    public void integralToFloating(
            String destXmm,
            FloatingPointType targetType,
            String srcGp,
            IntegerType sourceType) {
        memory.markFloatingPointUsed();
        String srcOperand = sourceType == IntegerType.LONG
                ? RegisterAllocator.reg64(srcGp)
                : RegisterAllocator.reg32(srcGp);
        String op = targetType == FloatingPointType.FLOAT ? "cvtsi2ss" : "cvtsi2sd";
        emitter.emit(op, destXmm, srcOperand);
    }

    public void floatingToFloating(String xmmReg, FloatingPointType from, FloatingPointType to) {
        memory.markFloatingPointUsed();
        if (from == FloatingPointType.FLOAT && to == FloatingPointType.DOUBLE) {
            emitter.emit("cvtss2sd", xmmReg, xmmReg);
        } else if (from == FloatingPointType.DOUBLE && to == FloatingPointType.FLOAT) {
            emitter.emit("cvtsd2ss", xmmReg, xmmReg);
        }
    }

    /**
     * Converts IEEE 754 float/double in {@code srcXmm} to a Java integral value in {@code destGp},
     * enforcing JLS 5.1.3 rules (NaN -> 0, positive overflow -> MAX_VALUE, negative overflow -> MIN_VALUE).
     */
    public void floatingToIntegral(
            String destGp,
            IntegerType targetType,
            String srcXmm,
            FloatingPointType sourceType) {
        memory.markFloatingPointUsed();
        boolean isFloat = sourceType == FloatingPointType.FLOAT;
        boolean toLong = targetType == IntegerType.LONG;
        String zeroOp = isFloat ? "xorps" : "xorpd";
        String cmpOp = isFloat ? "ucomiss" : "ucomisd";
        String nanLabel = emitter.newLabel("fp_to_int_nan");
        String doneLabel = emitter.newLabel("fp_to_int_done");

        if (toLong) {
            String dest64 = RegisterAllocator.reg64(destGp);
            String dest32 = RegisterAllocator.reg32(destGp);
            emitter.emit(isFloat ? "cvttss2si" : "cvttsd2si", dest64, srcXmm);
            emitter.emit("mov", "rax", "0x8000000000000000");
            emitter.emit("cmp", dest64, "rax");
            emitter.emit("jne", doneLabel);
            emitter.emit(zeroOp, "xmm0", "xmm0");
            emitter.emit(cmpOp, srcXmm, "xmm0");
            emitter.emit("jp", nanLabel);
            emitter.emit("jbe", doneLabel);
            emitter.emit("mov", dest64, "0x7fffffffffffffff");
            emitter.emit("jmp", doneLabel);
            emitter.label(nanLabel);
            emitter.emit("xor", dest32, dest32);
            emitter.label(doneLabel);
            return;
        }

        String dest32 = RegisterAllocator.reg32(destGp);
        emitter.emit(isFloat ? "cvttss2si" : "cvttsd2si", dest32, srcXmm);
        emitter.emit("cmp", dest32, "-2147483648");
        emitter.emit("jne", doneLabel);
        emitter.emit(zeroOp, "xmm0", "xmm0");
        emitter.emit(cmpOp, srcXmm, "xmm0");
        emitter.emit("jp", nanLabel);
        emitter.emit("jbe", doneLabel);
        emitter.emit("mov", dest32, "2147483647");
        emitter.emit("jmp", doneLabel);
        emitter.label(nanLabel);
        emitter.emit("xor", dest32, dest32);
        emitter.label(doneLabel);

        switch (targetType) {
            case BYTE -> emitter.emit("movsx", dest32, RegisterAllocator.reg8(destGp));
            case SHORT -> emitter.emit("movsx", dest32, RegisterAllocator.reg16(destGp));
            case CHAR -> emitter.emit("movzx", dest32, RegisterAllocator.reg16(destGp));
            case INT -> { }
            case LONG -> throw new IllegalStateException("Handled above");
        }
    }

    private void emitRemainder(
            String leftXmm,
            String rightXmm,
            FloatingPointType type,
            List<String> liveScratchGp,
            List<String> liveOtherXmm) {
        List<String> gpToSpill = liveScratchGp.stream()
                .filter(CALLER_SAVED_GP::contains)
                .toList();
        int slotCount = 1 + gpToSpill.size() + liveOtherXmm.size();
        int alignedBytes = (slotCount * 8 + 15) & ~15;

        emitter.emit("mov", "rax", "rsp");
        emitter.emit("and", "rsp", "-16");
        emitter.emit("sub", "rsp", Integer.toString(alignedBytes));
        emitter.emit("mov", "qword [rsp]", "rax");

        int offset = 8;
        for (String gp : gpToSpill) {
            emitter.emit("mov", "qword [rsp + " + offset + "]", RegisterAllocator.reg64(gp));
            offset += 8;
        }
        for (String xmm : liveOtherXmm) {
            emitter.emit("movsd", "qword [rsp + " + offset + "]", xmm);
            offset += 8;
        }

        if (type == FloatingPointType.FLOAT) {
            emitter.emit("movss", "xmm0", leftXmm);
            emitter.emit("movss", "xmm1", rightXmm);
            emitter.emit("call", "fmodf");
        } else {
            emitter.emit("movsd", "xmm0", leftXmm);
            emitter.emit("movsd", "xmm1", rightXmm);
            emitter.emit("call", "fmod");
        }

        offset = 8;
        for (String gp : gpToSpill) {
            emitter.emit("mov", RegisterAllocator.reg64(gp), "qword [rsp + " + offset + "]");
            offset += 8;
        }
        for (String xmm : liveOtherXmm) {
            emitter.emit("movsd", xmm, "qword [rsp + " + offset + "]");
            offset += 8;
        }
        emitter.emit("mov", "rsp", "qword [rsp]");

        if (type == FloatingPointType.FLOAT) {
            emitter.emit("movss", leftXmm, "xmm0");
        } else {
            emitter.emit("movsd", leftXmm, "xmm0");
        }
    }
}
