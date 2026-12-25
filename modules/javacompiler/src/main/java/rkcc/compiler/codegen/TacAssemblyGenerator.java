package rkcc.compiler.codegen;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import rkcc.compiler.diagnostics.DiagnosticCode;
import rkcc.compiler.ir.OptimizationLevel;
import rkcc.compiler.ir.TacFormatter;
import rkcc.compiler.ir.TacInstruction;
import rkcc.compiler.ir.TacOpcode;
import rkcc.compiler.ir.TacOperand;
import rkcc.compiler.ir.TacProgram;
import rkcc.compiler.types.FloatingPointType;
import rkcc.compiler.types.IntegerType;
import rkcc.compiler.types.NumericType;

/**
 * Experimental TAC-to-x86-64 NASM backend lowering a validated (and optionally optimized)
 * {@link TacProgram} directly into Linux x86-64 ELF64 assembly.
 *
 * <p>Retained alongside the legacy {@link X86AssemblyGenerator} AST backend so production
 * behavior stays preserved during migration.</p>
 */
public final class TacAssemblyGenerator {

    public String generate(TacProgram program) {
        return generate(program, X86AssemblyGenerator.OutputMode.DEFAULT, OptimizationLevel.NONE);
    }

    public String generate(
            TacProgram program,
            X86AssemblyGenerator.OutputMode outputMode,
            OptimizationLevel optimizationLevel) {
        Objects.requireNonNull(program, "program must not be null");
        X86AssemblyGenerator.OutputMode mode =
                outputMode == null ? X86AssemblyGenerator.OutputMode.DEFAULT : outputMode;
        OptimizationLevel optLevel =
                optimizationLevel == null ? OptimizationLevel.NONE : optimizationLevel;

        MemoryAllocator memory = new MemoryAllocator();
        AssemblyEmitter body = new AssemblyEmitter();
        ArithmeticInstructionGenerator arithmetic = new ArithmeticInstructionGenerator(body);
        BitwiseInstructionGenerator bitwise = new BitwiseInstructionGenerator(body);
        FloatingPointInstructionGenerator floating = new FloatingPointInstructionGenerator(body, memory);

        // Pre-declare root variables in deterministic root scope order so exit printing
        // matches X86AssemblyGenerator even if dead initializers were eliminated.
        Set<String> declaredSlots = new HashSet<>();
        declareRootVariablesFirst(program, memory, declaredSlots);

        // Enter inner scope so block-local variables and TAC temporaries are allocated in .bss
        // without being added to memory.getRootVariables() (exit prints only root variables).
        memory.enterScope();
        try {
            for (TacInstruction insn : program.instructions()) {
                emitInstruction(insn, memory, declaredSlots, body, arithmetic, bitwise, floating, optLevel);
            }
        } finally {
            memory.exitScope();
        }

        if (optLevel.isEnabled()) {
            body = new PeepholeOptimizer().optimize(body);
        }

        return assembleRuntimeWrapper(memory, body, mode);
    }

    private static void declareRootVariablesFirst(
            TacProgram program, MemoryAllocator memory, Set<String> declaredSlots) {
        Map<String, NumericType> rootTypes = new java.util.LinkedHashMap<>();
        for (TacInstruction insn : program.instructions()) {
            if (insn.destination().isPresent()
                    && insn.destination().get() instanceof TacOperand.VariableOperand v
                    && v.rootScope()) {
                rootTypes.putIfAbsent(v.scopedId(), v.numericType());
            }
            for (TacOperand op : insn.operands()) {
                if (op instanceof TacOperand.VariableOperand v && v.rootScope()) {
                    rootTypes.putIfAbsent(v.scopedId(), v.numericType());
                }
            }
        }
        for (String rootName : program.rootVariables()) {
            NumericType type = rootTypes.getOrDefault(rootName, IntegerType.INT);
            memory.declare(rootName, type);
            declaredSlots.add("var:" + rootName);
        }
    }

    private static void ensureSlotDeclared(
            TacOperand operand, MemoryAllocator memory, Set<String> declaredSlots) {
        if (operand instanceof TacOperand.TempOperand t) {
            String key = t.storageKey().orElseThrow();
            if (declaredSlots.add(key)) {
                memory.declare("@tac_" + t.name(), t.numericType());
            }
        } else if (operand instanceof TacOperand.VariableOperand v && !v.rootScope()) {
            String key = v.storageKey().orElseThrow();
            if (declaredSlots.add(key)) {
                memory.declare(slotName(v), v.numericType());
            }
        }
    }

    private static String slotName(TacOperand operand) {
        if (operand instanceof TacOperand.TempOperand t) {
            return "@tac_" + t.name();
        }
        if (operand instanceof TacOperand.VariableOperand v) {
            return v.rootScope() ? v.scopedId() : "@blk_" + v.scopedId().replace('#', '_');
        }
        throw new AssemblyException(
                DiagnosticCode.GEN_INVALID_ASSEMBLY_OPERAND,
                "Operand has no memory slot: " + operand.format(),
                null);
    }

    private static void emitInstruction(
            TacInstruction insn,
            MemoryAllocator memory,
            Set<String> declaredSlots,
            AssemblyEmitter body,
            ArithmeticInstructionGenerator arithmetic,
            BitwiseInstructionGenerator bitwise,
            FloatingPointInstructionGenerator floating,
            OptimizationLevel optLevel) {
        TacOpcode op = insn.opcode();
        if (op == TacOpcode.NOP) {
            return;
        }
        if (op == TacOpcode.LABEL) {
            String lbl = ((TacOperand.LabelOperand) insn.operands().get(0)).label();
            body.label("__tac_lbl_" + lbl);
            return;
        }
        if (op == TacOpcode.JUMP) {
            String lbl = ((TacOperand.LabelOperand) insn.operands().get(0)).label();
            body.emit("jmp", "__tac_lbl_" + lbl);
            return;
        }
        if (op == TacOpcode.BRANCH_IF_TRUE || op == TacOpcode.BRANCH_IF_FALSE) {
            String lbl = ((TacOperand.LabelOperand) insn.operands().get(1)).label();
            loadOperandGp("rbx", insn.operands().get(0), memory, body);
            body.emit("test", "ebx", "ebx");
            body.emit(op == TacOpcode.BRANCH_IF_TRUE ? "jnz" : "jz", "__tac_lbl_" + lbl);
            return;
        }

        TacOperand dst = insn.destination().orElseThrow();
        ensureSlotDeclared(dst, memory, declaredSlots);
        NumericType resultType = insn.resultType().orElseThrow();

        if (op == TacOpcode.ASSIGN) {
            TacOperand src = insn.operands().get(0);
            if (resultType instanceof FloatingPointType fp) {
                loadOperandXmm("xmm4", src, fp, memory, body, floating);
                floating.storeVariable(memory.operand(slotName(dst)), fp, "xmm4");
            } else {
                loadOperandGp("rbx", src, memory, body);
                body.emit("mov", memory.operand(slotName(dst)),
                        RegisterAllocator.forType("rbx", (IntegerType) resultType));
            }
            return;
        }

        if (op == TacOpcode.CAST) {
            TacOperand src = insn.operands().get(0);
            NumericType srcType = src.type().orElseThrow();
            emitCast(src, srcType, dst, resultType, memory, body, floating);
            return;
        }

        if (op.isUnary()) {
            TacOperand src = insn.operands().get(0);
            if (resultType instanceof FloatingPointType fp) {
                loadOperandXmm("xmm4", src, fp, memory, body, floating);
                if (op == TacOpcode.NEG) {
                    floating.negate("xmm4", fp);
                }
                floating.storeVariable(memory.operand(slotName(dst)), fp, "xmm4");
            } else {
                boolean isLong = resultType == IntegerType.LONG;
                loadOperandGp("rbx", src, memory, body);
                if (op == TacOpcode.NEG) {
                    arithmetic.negate("rbx", isLong);
                } else if (op == TacOpcode.BIT_NOT) {
                    bitwise.not("rbx", isLong);
                }
                body.emit("mov", memory.operand(slotName(dst)),
                        RegisterAllocator.forType("rbx", (IntegerType) resultType));
            }
            return;
        }

        // Binary operation
        TacOperand left = insn.operands().get(0);
        TacOperand right = insn.operands().get(1);

        if (resultType instanceof FloatingPointType fp) {
            loadOperandXmm("xmm4", left, fp, memory, body, floating);
            loadOperandXmm("xmm5", right, fp, memory, body, floating);
            String fpOp = TacFormatter.symbolFor(op);
            floating.binary(fpOp, "xmm4", "xmm5", fp, List.of(), List.of());
            floating.storeVariable(memory.operand(slotName(dst)), fp, "xmm4");
            return;
        }

        IntegerType intResult = (IntegerType) resultType;
        boolean isLong = intResult == IntegerType.LONG;
        loadOperandGp("rbx", left, memory, body);

        if (optLevel.isEnabled() && right instanceof TacOperand.ConstantOperand c && c.numericType().isIntegral()) {
            if (op.isShift()) {
                int dist = c.intValue().intValue() & (isLong ? 63 : 31);
                if (dist != 0) {
                    String mnemonic = switch (op) {
                        case SHL -> "shl";
                        case SHR -> "sar";
                        case USHR -> "shr";
                        default -> throw new IllegalStateException();
                    };
                    body.emit(mnemonic, isLong ? "rbx" : "ebx", Integer.toString(dist));
                }
                body.emit("mov", memory.operand(slotName(dst)),
                        RegisterAllocator.forType("rbx", intResult));
                return;
            }
            long imm = isLong ? c.intValue().longValue() : c.intValue().intValue();
            if (imm >= Integer.MIN_VALUE && imm <= Integer.MAX_VALUE && op != TacOpcode.DIV && op != TacOpcode.MOD) {
                String regOp = isLong ? "rbx" : "ebx";
                String immStr = Long.toString(imm);
                switch (op) {
                    case ADD -> { if (imm != 0) body.emit("add", regOp, immStr); }
                    case SUB -> { if (imm != 0) body.emit("sub", regOp, immStr); }
                    case MUL -> {
                        if (imm == 0) body.emit("xor", "ebx", "ebx");
                        else if (imm == -1) body.emit("neg", regOp);
                        else if (imm != 1) body.emit("imul", regOp + ", " + regOp, immStr);
                    }
                    case BIT_AND -> {
                        if (imm == 0) body.emit("xor", "ebx", "ebx");
                        else if (imm != -1) body.emit("and", regOp, immStr);
                    }
                    case BIT_OR -> {
                        if (imm == -1) body.emit("mov", regOp, "-1");
                        else if (imm != 0) body.emit("or", regOp, immStr);
                    }
                    case BIT_XOR -> { if (imm != 0) body.emit("xor", regOp, immStr); }
                    default -> throw new IllegalStateException();
                }
                body.emit("mov", memory.operand(slotName(dst)),
                        RegisterAllocator.forType("rbx", intResult));
                return;
            }
        }

        loadOperandGp("rsi", right, memory, body);
        switch (op) {
            case ADD -> arithmetic.add("rbx", "rsi", isLong);
            case SUB -> arithmetic.sub("rbx", "rsi", isLong);
            case MUL -> arithmetic.mul("rbx", "rsi", isLong);
            case DIV -> arithmetic.divide("rbx", "rsi", isLong, false);
            case MOD -> arithmetic.divide("rbx", "rsi", isLong, true);
            case BIT_AND -> bitwise.and("rbx", "rsi", isLong);
            case BIT_OR -> bitwise.or("rbx", "rsi", isLong);
            case BIT_XOR -> bitwise.xor("rbx", "rsi", isLong);
            case SHL -> bitwise.shift("<<", "rbx", "rsi", isLong);
            case SHR -> bitwise.shift(">>", "rbx", "rsi", isLong);
            case USHR -> bitwise.shift(">>>", "rbx", "rsi", isLong);
            default -> throw new AssemblyException(
                    DiagnosticCode.GEN_UNSUPPORTED_OPERATION,
                    "Unsupported TAC binary opcode: " + op,
                    null);
        }
        body.emit("mov", memory.operand(slotName(dst)), RegisterAllocator.forType("rbx", intResult));
    }

    private static void emitCast(
            TacOperand src,
            NumericType srcType,
            TacOperand dst,
            NumericType dstType,
            MemoryAllocator memory,
            AssemblyEmitter body,
            FloatingPointInstructionGenerator floating) {
        if (srcType instanceof IntegerType fromInt && dstType instanceof IntegerType toInt) {
            loadOperandGp("rbx", src, memory, body);
            switch (toInt) {
                case LONG -> {
                    if (fromInt != IntegerType.LONG && fromInt != IntegerType.CHAR) {
                        body.emit("movsxd", "rbx", "ebx");
                    }
                }
                case INT -> {
                    if (fromInt == IntegerType.LONG) {
                        body.emit("mov", "ebx", "ebx");
                    }
                }
                case BYTE -> body.emit("movsx", "ebx", "bl");
                case SHORT -> body.emit("movsx", "ebx", "bx");
                case CHAR -> body.emit("movzx", "ebx", "bx");
            }
            body.emit("mov", memory.operand(slotName(dst)), RegisterAllocator.forType("rbx", toInt));
            return;
        }
        if (srcType instanceof IntegerType fromInt && dstType instanceof FloatingPointType toFp) {
            loadOperandGp("rbx", src, memory, body);
            floating.integralToFloating("xmm4", toFp, "rbx", fromInt);
            floating.storeVariable(memory.operand(slotName(dst)), toFp, "xmm4");
            return;
        }
        if (srcType instanceof FloatingPointType fromFp && dstType instanceof FloatingPointType toFp) {
            loadOperandXmm("xmm4", src, fromFp, memory, body, floating);
            floating.floatingToFloating("xmm4", fromFp, toFp);
            floating.storeVariable(memory.operand(slotName(dst)), toFp, "xmm4");
            return;
        }
        FloatingPointType fromFp = (FloatingPointType) srcType;
        IntegerType toInt = (IntegerType) dstType;
        loadOperandXmm("xmm4", src, fromFp, memory, body, floating);
        floating.floatingToIntegral("rbx", toInt, "xmm4", fromFp);
        body.emit("mov", memory.operand(slotName(dst)), RegisterAllocator.forType("rbx", toInt));
    }

    private static void loadOperandGp(
            String reg, TacOperand operand, MemoryAllocator memory, AssemblyEmitter body) {
        if (operand instanceof TacOperand.ConstantOperand c) {
            IntegerType intType = (IntegerType) c.numericType();
            if (intType == IntegerType.LONG) {
                body.emit("mov", RegisterAllocator.reg64(reg),
                        "0x" + Long.toHexString(c.intValue().longValue()));
            } else {
                body.emit("mov", RegisterAllocator.reg32(reg),
                        Integer.toString(c.intValue().intValue()));
            }
            return;
        }
        IntegerType type = (IntegerType) operand.type().orElseThrow();
        String memOp = memory.operand(slotName(operand));
        switch (type) {
            case BYTE, SHORT -> body.emit("movsx", RegisterAllocator.reg32(reg), memOp);
            case CHAR -> body.emit("movzx", RegisterAllocator.reg32(reg), memOp);
            case INT -> body.emit("mov", RegisterAllocator.reg32(reg), memOp);
            case LONG -> body.emit("mov", RegisterAllocator.reg64(reg), memOp);
        }
    }

    private static void loadOperandXmm(
            String xmm,
            TacOperand operand,
            FloatingPointType expectedType,
            MemoryAllocator memory,
            AssemblyEmitter body,
            FloatingPointInstructionGenerator floating) {
        if (operand instanceof TacOperand.ConstantOperand c) {
            String label = expectedType == FloatingPointType.FLOAT
                    ? memory.floatConstantLabel(Float.floatToRawIntBits(c.asFloat()))
                    : memory.doubleConstantLabel(Double.doubleToRawLongBits(c.asDouble()));
            floating.loadConstant(xmm, expectedType, label);
            return;
        }
        floating.loadVariable(xmm, expectedType, memory.operand(slotName(operand)));
    }

    private static String assembleRuntimeWrapper(
            MemoryAllocator memory, AssemblyEmitter body, X86AssemblyGenerator.OutputMode mode) {
        boolean useLibcRuntime = memory.hasFloatingPoint() || mode == X86AssemblyGenerator.OutputMode.RAW_BITS;
        AssemblyEmitter out = new AssemblyEmitter();
        out.raw("default rel");
        if (useLibcRuntime) {
            out.raw("global main");
            out.raw("extern printf");
            out.raw("extern fflush");
            out.raw("extern fmod");
            out.raw("extern fmodf");
        } else {
            out.raw("global _start");
        }
        out.blank();

        emitDataSection(out, memory, useLibcRuntime, mode);
        if (memory.hasRodataConstants()) {
            out.blank();
            memory.emitRodata(out);
        }
        out.blank();

        out.section(".bss");
        out.raw("    __numbuf: resb 32");
        memory.emitBss(out);
        out.blank();

        out.section(".text");
        if (useLibcRuntime) {
            emitDivZeroHelper(out);
            out.blank();
            if (mode == X86AssemblyGenerator.OutputMode.DEFAULT) {
                emitPrintFloat32Helper(out);
                out.blank();
                emitPrintFloat64Helper(out);
                out.blank();
            }
            out.label("main");
            out.emit("push", "rbp");
            out.emit("mov", "rbp", "rsp");
            out.append(body);
            emitLibcVariablePrints(out, memory, mode);
            out.emit("xor", "edi", "edi");
            out.emit("call", "fflush");
            out.emit("xor", "eax", "eax");
            out.emit("pop", "rbp");
            out.emit("ret");
            return out.toString();
        }

        emitPrintHelper(out);
        out.blank();
        emitDivZeroHelper(out);
        out.blank();
        out.label("_start");
        out.append(body);
        emitVariablePrints(out, memory);
        out.emit("mov", "rax", "60");
        out.emit("xor", "rdi", "rdi");
        out.emit("syscall");
        return out.toString();
    }

    private static void emitDataSection(
            AssemblyEmitter out,
            MemoryAllocator memory,
            boolean useLibcRuntime,
            X86AssemblyGenerator.OutputMode mode) {
        out.section(".data");
        out.raw("    __div_zero_msg: db \"ArithmeticException: / by zero\", 10");
        out.raw("    __div_zero_len: equ $ - __div_zero_msg");
        if (useLibcRuntime) {
            out.raw("    __fmt_str_i64: db \"%s=%lld\", 10, 0");
            if (mode == X86AssemblyGenerator.OutputMode.RAW_BITS) {
                out.raw("    __fmt_str_f32_bits: db \"%s=0x%08x\", 10, 0");
                out.raw("    __fmt_str_f64_bits: db \"%s=0x%016llx\", 10, 0");
            } else {
                out.raw("    __fmt_str_f32_val: db \"%s=%.9g\", 10, 0");
                out.raw("    __fmt_str_f64_val: db \"%s=%.17g\", 10, 0");
                out.raw("    __fmt_str_special: db \"%s=%s\", 10, 0");
                out.raw("    __str_pos_zero: db \"0.0\", 0");
                out.raw("    __str_neg_zero: db \"-0.0\", 0");
                out.raw("    __str_pos_inf: db \"Infinity\", 0");
                out.raw("    __str_neg_inf: db \"-Infinity\", 0");
                out.raw("    __str_nan: db \"NaN\", 0");
            }
            for (Map.Entry<String, String> entry : memory.getRootVariables().entrySet()) {
                out.raw("    __name_" + entry.getValue() + ": db \"" + entry.getKey() + "\", 0");
            }
            return;
        }
        for (Map.Entry<String, String> entry : memory.getRootVariables().entrySet()) {
            out.raw("    __lbl_" + entry.getValue() + ": db \"" + entry.getKey() + "=\"");
            out.raw("    __lbl_" + entry.getValue() + "_len: equ $ - __lbl_" + entry.getValue());
        }
    }

    private static void emitLibcVariablePrints(
            AssemblyEmitter out, MemoryAllocator memory, X86AssemblyGenerator.OutputMode mode) {
        for (Map.Entry<String, String> entry : memory.getRootVariables().entrySet()) {
            String label = entry.getValue();
            NumericType type = memory.getTypeByLabel(label);
            if (type instanceof IntegerType intType) {
                out.emit("lea", "rdi", "[__fmt_str_i64]");
                out.emit("lea", "rsi", "[__name_" + label + "]");
                switch (intType) {
                    case BYTE -> out.emit("movsx", "rdx", "byte [" + label + "]");
                    case SHORT -> out.emit("movsx", "rdx", "word [" + label + "]");
                    case CHAR -> out.emit("movzx", "edx", "word [" + label + "]");
                    case INT -> out.emit("movsxd", "rdx", "dword [" + label + "]");
                    case LONG -> out.emit("mov", "rdx", "qword [" + label + "]");
                }
                out.emit("xor", "eax", "eax");
                out.emit("call", "printf");
                continue;
            }
            if (mode == X86AssemblyGenerator.OutputMode.RAW_BITS) {
                if (type == FloatingPointType.FLOAT) {
                    out.emit("lea", "rdi", "[__fmt_str_f32_bits]");
                    out.emit("lea", "rsi", "[__name_" + label + "]");
                    out.emit("mov", "edx", "dword [" + label + "]");
                } else {
                    out.emit("lea", "rdi", "[__fmt_str_f64_bits]");
                    out.emit("lea", "rsi", "[__name_" + label + "]");
                    out.emit("mov", "rdx", "qword [" + label + "]");
                }
                out.emit("xor", "eax", "eax");
                out.emit("call", "printf");
                continue;
            }
            out.emit("lea", "rsi", "[__name_" + label + "]");
            if (type == FloatingPointType.FLOAT) {
                out.emit("mov", "eax", "dword [" + label + "]");
                out.emit("call", "__print_f32");
            } else {
                out.emit("mov", "rax", "qword [" + label + "]");
                out.emit("call", "__print_f64");
            }
        }
    }

    private static void emitVariablePrints(AssemblyEmitter out, MemoryAllocator memory) {
        for (Map.Entry<String, String> entry : memory.getRootVariables().entrySet()) {
            String label = entry.getValue();
            IntegerType type = (IntegerType) memory.getTypeByLabel(label);
            out.emit("mov", "eax", "1");
            out.emit("mov", "edi", "1");
            out.emit("lea", "rsi", "[__lbl_" + label + "]");
            out.emit("mov", "edx", "__lbl_" + label + "_len");
            out.emit("syscall");
            switch (type) {
                case BYTE -> out.emit("movsx", "rax", "byte [" + label + "]");
                case SHORT -> out.emit("movsx", "rax", "word [" + label + "]");
                case CHAR -> out.emit("movzx", "eax", "word [" + label + "]");
                case INT -> out.emit("movsxd", "rax", "dword [" + label + "]");
                case LONG -> out.emit("mov", "rax", "qword [" + label + "]");
            }
            out.emit("call", "__print_i64");
        }
    }

    private static void emitPrintFloat32Helper(AssemblyEmitter out) {
        out.label("__print_f32");
        out.emit("push", "rbp");
        out.emit("mov", "rbp", "rsp");
        out.emit("test", "eax", "eax");
        out.emit("jz", ".pos_zero");
        out.emit("cmp", "eax", "0x80000000");
        out.emit("je", ".neg_zero");
        out.emit("cmp", "eax", "0x7f800000");
        out.emit("je", ".pos_inf");
        out.emit("cmp", "eax", "0xff800000");
        out.emit("je", ".neg_inf");
        out.emit("mov", "ecx", "eax");
        out.emit("and", "ecx", "0x7fffffff");
        out.emit("cmp", "ecx", "0x7f800000");
        out.emit("ja", ".nan");
        out.emit("movd", "xmm0", "eax");
        out.emit("cvtss2sd", "xmm0", "xmm0");
        out.emit("lea", "rdi", "[__fmt_str_f32_val]");
        out.emit("mov", "eax", "1");
        out.emit("call", "printf");
        out.emit("jmp", ".done");
        out.label(".pos_zero");
        out.emit("lea", "rdx", "[__str_pos_zero]");
        out.emit("jmp", ".special");
        out.label(".neg_zero");
        out.emit("lea", "rdx", "[__str_neg_zero]");
        out.emit("jmp", ".special");
        out.label(".pos_inf");
        out.emit("lea", "rdx", "[__str_pos_inf]");
        out.emit("jmp", ".special");
        out.label(".neg_inf");
        out.emit("lea", "rdx", "[__str_neg_inf]");
        out.emit("jmp", ".special");
        out.label(".nan");
        out.emit("lea", "rdx", "[__str_nan]");
        out.label(".special");
        out.emit("lea", "rdi", "[__fmt_str_special]");
        out.emit("xor", "eax", "eax");
        out.emit("call", "printf");
        out.label(".done");
        out.emit("pop", "rbp");
        out.emit("ret");
    }

    private static void emitPrintFloat64Helper(AssemblyEmitter out) {
        out.label("__print_f64");
        out.emit("push", "rbp");
        out.emit("mov", "rbp", "rsp");
        out.emit("test", "rax", "rax");
        out.emit("jz", ".pos_zero");
        out.emit("mov", "rcx", "0x8000000000000000");
        out.emit("cmp", "rax", "rcx");
        out.emit("je", ".neg_zero");
        out.emit("mov", "rcx", "0x7ff0000000000000");
        out.emit("cmp", "rax", "rcx");
        out.emit("je", ".pos_inf");
        out.emit("mov", "rcx", "0xfff0000000000000");
        out.emit("cmp", "rax", "rcx");
        out.emit("je", ".neg_inf");
        out.emit("mov", "rcx", "0x7fffffffffffffff");
        out.emit("and", "rcx", "rax");
        out.emit("mov", "rdx", "0x7ff0000000000000");
        out.emit("cmp", "rcx", "rdx");
        out.emit("ja", ".nan");
        out.emit("movq", "xmm0", "rax");
        out.emit("lea", "rdi", "[__fmt_str_f64_val]");
        out.emit("mov", "eax", "1");
        out.emit("call", "printf");
        out.emit("jmp", ".done");
        out.label(".pos_zero");
        out.emit("lea", "rdx", "[__str_pos_zero]");
        out.emit("jmp", ".special");
        out.label(".neg_zero");
        out.emit("lea", "rdx", "[__str_neg_zero]");
        out.emit("jmp", ".special");
        out.label(".pos_inf");
        out.emit("lea", "rdx", "[__str_pos_inf]");
        out.emit("jmp", ".special");
        out.label(".neg_inf");
        out.emit("lea", "rdx", "[__str_neg_inf]");
        out.emit("jmp", ".special");
        out.label(".nan");
        out.emit("lea", "rdx", "[__str_nan]");
        out.label(".special");
        out.emit("lea", "rdi", "[__fmt_str_special]");
        out.emit("xor", "eax", "eax");
        out.emit("call", "printf");
        out.label(".done");
        out.emit("pop", "rbp");
        out.emit("ret");
    }

    private static void emitPrintHelper(AssemblyEmitter out) {
        out.label("__print_i64");
        out.emit("lea", "rsi", "[__numbuf + 31]");
        out.emit("mov", "byte [rsi]", "10");
        out.emit("xor", "r8d", "r8d");
        out.emit("test", "rax", "rax");
        out.emit("jns", ".pos");
        out.emit("mov", "r8d", "1");
        out.emit("neg", "rax");
        out.label(".pos");
        out.emit("mov", "rcx", "10");
        out.label(".loop");
        out.emit("xor", "edx", "edx");
        out.emit("div", "rcx");
        out.emit("add", "dl", "'0'");
        out.emit("dec", "rsi");
        out.emit("mov", "[rsi]", "dl");
        out.emit("test", "rax", "rax");
        out.emit("jnz", ".loop");
        out.emit("test", "r8d", "r8d");
        out.emit("jz", ".write");
        out.emit("dec", "rsi");
        out.emit("mov", "byte [rsi]", "'-'");
        out.label(".write");
        out.emit("lea", "rdx", "[__numbuf + 32]");
        out.emit("sub", "rdx", "rsi");
        out.emit("mov", "eax", "1");
        out.emit("mov", "edi", "1");
        out.emit("syscall");
        out.emit("ret");
    }

    private static void emitDivZeroHelper(AssemblyEmitter out) {
        out.label("__div_zero");
        out.emit("mov", "eax", "1");
        out.emit("mov", "edi", "2");
        out.emit("lea", "rsi", "[__div_zero_msg]");
        out.emit("mov", "edx", "__div_zero_len");
        out.emit("syscall");
        out.emit("mov", "rax", "60");
        out.emit("mov", "rdi", "1");
        out.emit("syscall");
    }
}
