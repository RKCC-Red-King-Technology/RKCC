package rkcc.compiler.codegen;

import java.math.BigInteger;
import java.util.List;
import java.util.Optional;
import java.util.ArrayDeque;
import java.util.Deque;
import rkcc.compiler.diagnostics.DiagnosticCode;
import rkcc.compiler.diagnostics.SourceLocation;
import rkcc.compiler.semantic.SemanticNode;
import rkcc.compiler.semantic.TypedAst;
import rkcc.compiler.types.FloatingPointLiteralParser;
import rkcc.compiler.types.FloatingPointType;
import rkcc.compiler.types.BooleanType;
import rkcc.compiler.types.IntegerPromotion;
import rkcc.compiler.types.IntegerType;
import rkcc.compiler.types.NumericType;
import rkcc.compiler.types.NumericTypePromotion;
import rkcc.compiler.types.RangeValidator;
import rkcc.compiler.types.TypeDescriptor;

/** Lowers SemanticNode statements and expressions into x86-64 NASM instructions (GP + SSE/SSE2). */
public class InstructionGenerator {
    private record ExprResult(String register, NumericType type) { }
    private record LoopLabels(String continueLabel, String breakLabel) { }

    private final AssemblyEmitter emitter;
    private final RegisterAllocator registers;
    private final XmmRegisterAllocator xmmRegisters;
    private final MemoryAllocator memory;
    private final TypedAst typedAst;
    private final RangeValidator rangeValidator = new RangeValidator();
    private final FloatingPointLiteralParser floatingLiteralParser = new FloatingPointLiteralParser();
    private final ArithmeticInstructionGenerator arithmetic;
    private final BitwiseInstructionGenerator bitwise;
    private final FloatingPointInstructionGenerator floating;
    private final Deque<LoopLabels> loopLabels = new ArrayDeque<>();

    public InstructionGenerator(
            AssemblyEmitter emitter,
            RegisterAllocator registers,
            MemoryAllocator memory,
            TypedAst typedAst) {
        this(emitter, registers, new XmmRegisterAllocator(), memory, typedAst);
    }

    public InstructionGenerator(
            AssemblyEmitter emitter,
            RegisterAllocator registers,
            XmmRegisterAllocator xmmRegisters,
            MemoryAllocator memory,
            TypedAst typedAst) {
        this.emitter = emitter;
        this.registers = registers;
        this.xmmRegisters = xmmRegisters;
        this.memory = memory;
        this.typedAst = typedAst;
        this.arithmetic = new ArithmeticInstructionGenerator(emitter);
        this.bitwise = new BitwiseInstructionGenerator(emitter);
        this.floating = new FloatingPointInstructionGenerator(emitter, memory);
    }

    public void generateStatement(SemanticNode node) {
        switch (node.kind()) {
            case PROGRAM -> {
                for (SemanticNode child : node.children()) {
                    generateStatement(child);
                }
            }
            case BLOCK -> {
                memory.enterScope();
                try {
                    for (SemanticNode child : node.children()) {
                        generateStatement(child);
                    }
                } finally {
                    memory.exitScope();
                }
            }
            case IF_STATEMENT -> generateIfStatement(node);
            case WHILE_STATEMENT -> generateWhileStatement(node);
            case FOR_STATEMENT -> generateForStatement(node);
            case BREAK_STATEMENT -> {
                LoopLabels labels = loopLabels.peek();
                if (labels == null) {
                    throw new AssemblyException(
                            DiagnosticCode.SEM_CONTROL_FLOW,
                            "break statement is only valid inside a loop",
                            locationOf(node));
                }
                emitter.emit("jmp", labels.breakLabel());
            }
            case CONTINUE_STATEMENT -> {
                LoopLabels labels = loopLabels.peek();
                if (labels == null) {
                    throw new AssemblyException(
                            DiagnosticCode.SEM_CONTROL_FLOW,
                            "continue statement is only valid inside a loop",
                            locationOf(node));
                }
                emitter.emit("jmp", labels.continueLabel());
            }
            case VARIABLE_DECLARATION -> {
                TypeDescriptor targetType = requireStorageType(node.typeName(), node);
                memory.declare(node.name(), targetType);
                if (!node.children().isEmpty()) {
                    SemanticNode init = node.child(0);
                    emitter.comment(targetType.typeName() + " " + node.name());
                    ExprResult rhs = generateExpression(init);
                    store(node.name(), targetType, rhs);
                }
            }
            case ASSIGNMENT -> {
                TypeDescriptor targetType = memory.lookupDescriptor(node.name());
                SemanticNode rhsNode = node.child(0);
                emitter.comment(node.name() + " = ...");
                ExprResult rhs = generateExpression(rhsNode);
                store(node.name(), targetType, rhs);
            }
            case EXPRESSION_STATEMENT -> {
                ExprResult result = generateExpression(node.child(0));
                freeResult(result);
            }
            default -> throw new AssemblyException(
                    DiagnosticCode.GEN_UNSUPPORTED_OPERATION,
                    "Unsupported statement kind: " + node.kind(),
                    locationOf(node));
        }
        registers.assertAllFree();
        xmmRegisters.assertAllFree();
    }

    private void generateIfStatement(SemanticNode node) {
        ExprResult condition = generateExpression(node.child(0));
        String conditionRegister = RegisterAllocator.reg32(condition.register());
        emitter.emit("test", conditionRegister, conditionRegister);
        registers.free(condition.register());

        String elseLabel = emitter.newLabel("if_else");
        String endLabel = emitter.newLabel("if_end");
        emitter.emit("jz", elseLabel);
        generateStatement(node.child(1));
        if (node.children().size() == 3) {
            emitter.emit("jmp", endLabel);
            emitter.label(elseLabel);
            generateStatement(node.child(2));
        } else {
            emitter.label(elseLabel);
        }
        emitter.label(endLabel);
    }

    private void generateWhileStatement(SemanticNode node) {
        String conditionLabel = emitter.newLabel("while_condition");
        String endLabel = emitter.newLabel("while_end");
        emitter.label(conditionLabel);
        ExprResult condition = generateExpression(node.child(0));
        String conditionRegister = RegisterAllocator.reg32(condition.register());
        emitter.emit("test", conditionRegister, conditionRegister);
        registers.free(condition.register());
        emitter.emit("jz", endLabel);
        loopLabels.push(new LoopLabels(conditionLabel, endLabel));
        try {
            generateStatement(node.child(1));
        } finally {
            loopLabels.pop();
        }
        emitter.emit("jmp", conditionLabel);
        emitter.label(endLabel);
    }

    private void generateForStatement(SemanticNode node) {
        memory.enterScope();
        try {
            if (node.child(0).kind() != SemanticNode.Kind.EMPTY) {
                generateStatement(node.child(0));
            }
            String conditionLabel = emitter.newLabel("for_condition");
            String updateLabel = emitter.newLabel("for_update");
            String endLabel = emitter.newLabel("for_end");
            emitter.label(conditionLabel);
            if (node.child(1).kind() != SemanticNode.Kind.EMPTY) {
                ExprResult condition = generateExpression(node.child(1));
                String conditionRegister = RegisterAllocator.reg32(condition.register());
                emitter.emit("test", conditionRegister, conditionRegister);
                registers.free(condition.register());
                emitter.emit("jz", endLabel);
            }
            loopLabels.push(new LoopLabels(updateLabel, endLabel));
            try {
                generateStatement(node.child(3));
            } finally {
                loopLabels.pop();
            }
            emitter.label(updateLabel);
            if (node.child(2).kind() != SemanticNode.Kind.EMPTY) {
                generateStatement(node.child(2));
            }
            emitter.emit("jmp", conditionLabel);
            emitter.label(endLabel);
        } finally {
            memory.exitScope();
        }
    }

    private void store(String varName, TypeDescriptor targetType, ExprResult rhs) {
        if (targetType == BooleanType.BOOLEAN) {
            if (rhs.type() != IntegerType.INT) {
                freeResult(rhs);
                throw new AssemblyException(
                        DiagnosticCode.GEN_INVALID_ASSEMBLY_OPERAND,
                        "Boolean value must be represented by an integer 0 or 1",
                        null);
            }
            emitter.emit("mov", memory.operand(varName), RegisterAllocator.reg8(rhs.register()));
            registers.free(rhs.register());
            return;
        }
        NumericType numericTarget = (NumericType) targetType;
        ExprResult converted = convertValue(rhs, numericTarget);
        if (numericTarget instanceof IntegerType targetInt) {
            emitter.emit("mov", memory.operand(varName), RegisterAllocator.forType(converted.register(), targetInt));
            registers.free(converted.register());
        } else {
            floating.storeVariable(memory.operand(varName), (FloatingPointType) numericTarget, converted.register());
            xmmRegisters.free(converted.register());
        }
    }

    private ExprResult generateExpression(SemanticNode node) {
        return switch (node.kind()) {
            case INTEGER_LITERAL -> emitIntegerLiteral(node);
            case CHARACTER_LITERAL -> emitCharLiteral(node);
            case BOOLEAN_LITERAL -> emitBooleanLiteral(node);
            case FLOATING_LITERAL -> emitFloatingLiteral(node);
            case IDENTIFIER -> emitLoad(node.name());
            case UNARY_EXPRESSION -> emitUnary(node);
            case BINARY_EXPRESSION -> emitBinary(node);
            case CAST_EXPRESSION -> emitCast(node);
            case UPDATE_EXPRESSION -> emitUpdate(node);
            default -> throw new AssemblyException(
                    DiagnosticCode.GEN_UNSUPPORTED_OPERATION,
                    "Unsupported expression kind: " + node.kind(),
                    locationOf(node));
        };
    }

    private ExprResult emitIntegerLiteral(SemanticNode node) {
        String reg = registers.allocate();
        IntegerType type = (IntegerType) resolveType(node);
        Optional<BigInteger> folded = constantFromTypedAst(node);
        BigInteger value = folded.orElseGet(() -> rangeValidator.parseJavaIntegerLiteral(node.literal()).value());

        if (type == IntegerType.LONG) {
            emitter.emit("mov", RegisterAllocator.reg64(reg), "0x" + Long.toHexString(value.longValue()));
        } else {
            emitter.emit("mov", RegisterAllocator.reg32(reg), Integer.toString(value.intValue()));
        }
        return new ExprResult(reg, type);
    }

    private ExprResult emitCharLiteral(SemanticNode node) {
        String reg = registers.allocate();
        int code = constantFromTypedAst(node)
                .map(BigInteger::intValue)
                .orElseGet(() -> rangeValidator.parseJavaCharacterLiteral(node.literal()));
        emitter.emit("mov", RegisterAllocator.reg32(reg), Integer.toString(code));
        return new ExprResult(reg, IntegerType.CHAR);
    }

    private ExprResult emitBooleanLiteral(SemanticNode node) {
        String reg = registers.allocate();
        emitter.emit("mov", RegisterAllocator.reg32(reg), "true".equals(node.literal()) ? "1" : "0");
        return new ExprResult(reg, IntegerType.INT);
    }

    private ExprResult emitFloatingLiteral(SemanticNode node) {
        FloatingPointType type = (FloatingPointType) resolveType(node);
        String constLabel;
        Optional<Double> folded = floatingConstantFromTypedAst(node);
        if (folded.isPresent()) {
            double val = folded.get();
            constLabel = type == FloatingPointType.FLOAT
                    ? memory.floatConstantLabel(Float.floatToRawIntBits((float) val))
                    : memory.doubleConstantLabel(Double.doubleToRawLongBits(val));
        } else {
            FloatingPointLiteralParser.ParsedFloatingLiteral parsed =
                    floatingLiteralParser.parse(node.literal());
            type = parsed.type();
            constLabel = type == FloatingPointType.FLOAT
                    ? memory.floatConstantLabel((int) parsed.rawBits())
                    : memory.doubleConstantLabel(parsed.rawBits());
        }
        String xmm = xmmRegisters.allocate();
        floating.loadConstant(xmm, type, constLabel);
        return new ExprResult(xmm, type);
    }

    private ExprResult emitLoad(String name) {
        TypeDescriptor descriptor = memory.lookupDescriptor(name);
        String memOp = memory.operand(name);
        if (descriptor == BooleanType.BOOLEAN) {
            String reg = registers.allocate();
            emitter.emit("movzx", RegisterAllocator.reg32(reg), memOp);
            return new ExprResult(reg, IntegerType.INT);
        }
        NumericType type = (NumericType) descriptor;
        if (type instanceof IntegerType intType) {
            String reg = registers.allocate();
            switch (intType) {
                case BYTE, SHORT -> emitter.emit("movsx", RegisterAllocator.reg32(reg), memOp);
                case CHAR -> emitter.emit("movzx", RegisterAllocator.reg32(reg), memOp);
                case INT -> emitter.emit("mov", RegisterAllocator.reg32(reg), memOp);
                case LONG -> emitter.emit("mov", RegisterAllocator.reg64(reg), memOp);
            }
            return new ExprResult(reg, intType);
        }
        FloatingPointType fpType = (FloatingPointType) type;
        String xmm = xmmRegisters.allocate();
        floating.loadVariable(xmm, fpType, memOp);
        return new ExprResult(xmm, fpType);
    }

    private ExprResult emitUpdate(SemanticNode node) {
        TypeDescriptor targetType = memory.lookupDescriptor(node.name());
        if (!(targetType instanceof IntegerType intType)) {
            throw new AssemblyException(
                    DiagnosticCode.TYP_TYPE_MISMATCH,
                    "Increment/decrement is supported only for integral variables",
                    locationOf(node));
        }
        ExprResult oldValue = emitLoad(node.name());
        boolean isLong = intType == IntegerType.LONG;
        boolean postfix = "false".equals(node.literal());
        String oldRegister = oldValue.register();

        if (postfix) {
            String copy = registers.allocate();
            emitter.emit("mov", isLong ? RegisterAllocator.reg64(copy) : RegisterAllocator.reg32(copy),
                    isLong ? RegisterAllocator.reg64(oldRegister) : RegisterAllocator.reg32(oldRegister));
            emitter.emit("++".equals(node.operator()) ? "inc" : "dec",
                    isLong ? RegisterAllocator.reg64(oldRegister) : RegisterAllocator.reg32(oldRegister));
            store(node.name(), targetType, new ExprResult(oldRegister, intType));
            return new ExprResult(copy, intType);
        }

        String copy = registers.allocate();
        emitter.emit("++".equals(node.operator()) ? "inc" : "dec",
                isLong ? RegisterAllocator.reg64(oldRegister) : RegisterAllocator.reg32(oldRegister));
        emitter.emit("mov", isLong ? RegisterAllocator.reg64(copy) : RegisterAllocator.reg32(copy),
                isLong ? RegisterAllocator.reg64(oldRegister) : RegisterAllocator.reg32(oldRegister));
        store(node.name(), targetType, new ExprResult(oldRegister, intType));
        return new ExprResult(copy, intType);
    }

    private ExprResult emitUnary(SemanticNode node) {
        if ("!".equals(node.operator())) {
            ExprResult operand = generateExpression(node.child(0));
            emitter.emit("xor", RegisterAllocator.reg32(operand.register()), "1");
            return new ExprResult(operand.register(), IntegerType.INT);
        }
        // Java allows -2147483648 and -9223372036854775808L only directly under unary minus.
        if ("-".equals(node.operator()) && node.child(0).kind() == SemanticNode.Kind.INTEGER_LITERAL) {
            String raw = node.child(0).literal();
            if (rangeValidator.isMinIntDecimalLiteral(raw)) {
                String reg = registers.allocate();
                emitter.emit("mov", RegisterAllocator.reg32(reg), "-2147483648");
                return new ExprResult(reg, IntegerType.INT);
            }
            if (rangeValidator.isMinLongDecimalLiteral(raw)) {
                String reg = registers.allocate();
                emitter.emit("mov", RegisterAllocator.reg64(reg), "0x8000000000000000");
                return new ExprResult(reg, IntegerType.LONG);
            }
        }

        ExprResult operand = generateExpression(node.child(0));
        NumericType resultType = NumericTypePromotion.unary(operand.type());
        operand = convertValue(operand, resultType);

        if (resultType instanceof FloatingPointType fpType) {
            switch (node.operator()) {
                case "+" -> { }
                case "-" -> floating.negate(operand.register(), fpType);
                default -> {
                    freeResult(operand);
                    throw new AssemblyException(
                            DiagnosticCode.GEN_UNSUPPORTED_OPERATION,
                            "Unsupported unary operator: " + node.operator(),
                            locationOf(node));
                }
            }
            return operand;
        }

        boolean isLong = resultType == IntegerType.LONG;
        switch (node.operator()) {
            case "+" -> { }
            case "-" -> arithmetic.negate(operand.register(), isLong);
            case "~" -> bitwise.not(operand.register(), isLong);
            default -> {
                freeResult(operand);
                throw new AssemblyException(
                        DiagnosticCode.GEN_UNSUPPORTED_OPERATION,
                        "Unsupported unary operator: " + node.operator(),
                        locationOf(node));
            }
        }
        return operand;
    }

    private ExprResult emitBinary(SemanticNode node) {
        String op = node.operator();
        if ("&&".equals(op) || "||".equals(op)) {
            return emitLogical(node, op);
        }
        if (isComparisonOperator(op)) {
            return emitComparison(node, op);
        }
        SemanticNode leftNode = node.child(0);
        SemanticNode rightNode = node.child(1);
        ExprResult left = generateExpression(leftNode);
        ExprResult right;

        if (left.type().isIntegral() && registers.availableCount() <= 2) {
            emitter.emit("push", RegisterAllocator.reg64(left.register()));
            registers.free(left.register());
            right = generateExpression(rightNode);
            String leftReg = registers.allocate();
            emitter.emit("pop", RegisterAllocator.reg64(leftReg));
            left = new ExprResult(leftReg, left.type());
        } else if (left.type().isFloatingPoint() && xmmRegisters.availableCount() <= 2) {
            FloatingPointType leftFp = (FloatingPointType) left.type();
            emitter.emit("sub", "rsp", "8");
            floating.storeVariable(
                    (leftFp == FloatingPointType.FLOAT ? "dword" : "qword") + " [rsp]",
                    leftFp,
                    left.register());
            xmmRegisters.free(left.register());
            right = generateExpression(rightNode);
            String leftXmm = xmmRegisters.allocate();
            floating.loadVariable(
                    leftXmm,
                    leftFp,
                    (leftFp == FloatingPointType.FLOAT ? "dword" : "qword") + " [rsp]");
            emitter.emit("add", "rsp", "8");
            left = new ExprResult(leftXmm, leftFp);
        } else {
            right = generateExpression(rightNode);
        }

        if ("<<".equals(op) || ">>".equals(op) || ">>>".equals(op)) {
            if (left.type().isFloatingPoint() || right.type().isFloatingPoint()) {
                freeResult(right);
                freeResult(left);
                throw new AssemblyException(
                        DiagnosticCode.GEN_UNSUPPORTED_OPERATION,
                        "Shift operator is not supported for floating-point operands: " + op,
                        locationOf(node));
            }
            boolean isLong = left.type() == IntegerType.LONG;
            bitwise.shift(op, left.register(), right.register(), isLong);
            registers.free(right.register());
            return new ExprResult(left.register(), isLong ? IntegerType.LONG : IntegerType.INT);
        }

        NumericType promoted = NumericTypePromotion.binary(left.type(), right.type());
        if (promoted instanceof FloatingPointType fpType) {
            left = convertValue(left, fpType);
            right = convertValue(right, fpType);
            String leftXmm = left.register();
            String rightXmm = right.register();
            List<String> liveOtherXmm = xmmRegisters.usedRegisters().stream()
                    .filter(reg -> !reg.equals(leftXmm) && !reg.equals(rightXmm))
                    .toList();
            floating.binary(op, leftXmm, rightXmm, fpType, registers.usedRegisters(), liveOtherXmm);
            xmmRegisters.free(rightXmm);
            return new ExprResult(leftXmm, fpType);
        }

        boolean isLong = promoted == IntegerType.LONG;
        left = convertValue(left, promoted);
        right = convertValue(right, promoted);
        String leftReg = left.register();
        String rightReg = right.register();

        switch (op) {
            case "+" -> arithmetic.add(leftReg, rightReg, isLong);
            case "-" -> arithmetic.sub(leftReg, rightReg, isLong);
            case "*" -> arithmetic.mul(leftReg, rightReg, isLong);
            case "/" -> arithmetic.divide(leftReg, rightReg, isLong, false);
            case "%" -> arithmetic.divide(leftReg, rightReg, isLong, true);
            case "&" -> bitwise.and(leftReg, rightReg, isLong);
            case "|" -> bitwise.or(leftReg, rightReg, isLong);
            case "^" -> bitwise.xor(leftReg, rightReg, isLong);
            default -> {
                registers.free(rightReg);
                registers.free(leftReg);
                throw new AssemblyException(
                        DiagnosticCode.GEN_UNSUPPORTED_OPERATION,
                        "Unsupported binary operator: " + op,
                        locationOf(node));
            }
        }
        registers.free(rightReg);
        return new ExprResult(leftReg, promoted);
    }

    private ExprResult emitLogical(SemanticNode node, String op) {
        ExprResult left = generateExpression(node.child(0));
        String resultReg = left.register();
        String shortCircuitLabel = emitter.newLabel("logical_short");
        String doneLabel = emitter.newLabel("logical_done");
        emitter.emit("test", RegisterAllocator.reg32(resultReg), RegisterAllocator.reg32(resultReg));
        emitter.emit("j" + ("&&".equals(op) ? "z" : "nz"), shortCircuitLabel);

        ExprResult right = generateExpression(node.child(1));
        emitter.emit("test", RegisterAllocator.reg32(right.register()), RegisterAllocator.reg32(right.register()));
        emitter.emit("setne", RegisterAllocator.reg8(resultReg));
        emitter.emit("movzx", RegisterAllocator.reg32(resultReg), RegisterAllocator.reg8(resultReg));
        registers.free(right.register());
        emitter.emit("jmp", doneLabel);

        emitter.label(shortCircuitLabel);
        emitter.emit("mov", RegisterAllocator.reg32(resultReg), "&&".equals(op) ? "0" : "1");
        emitter.label(doneLabel);
        return new ExprResult(resultReg, IntegerType.INT);
    }

    private ExprResult emitComparison(SemanticNode node, String op) {
        ExprResult left = generateExpression(node.child(0));
        ExprResult right = generateExpression(node.child(1));
        NumericType promoted = NumericTypePromotion.binary(left.type(), right.type());
        String resultReg;
        if (promoted instanceof FloatingPointType fpType) {
            left = convertValue(left, fpType);
            right = convertValue(right, fpType);
            resultReg = registers.allocate();
            emitter.emit(fpType == FloatingPointType.FLOAT ? "ucomiss" : "ucomisd",
                    left.register(), right.register());
            xmmRegisters.free(right.register());
            xmmRegisters.free(left.register());
        } else {
            left = convertValue(left, promoted);
            right = convertValue(right, promoted);
            resultReg = left.register();
            emitter.emit("cmp", RegisterAllocator.forType(resultReg, (IntegerType) promoted),
                    RegisterAllocator.forType(right.register(), (IntegerType) promoted));
            registers.free(right.register());
        }

        String trueLabel = emitter.newLabel("compare_true");
        String falseLabel = emitter.newLabel("compare_false");
        String doneLabel = emitter.newLabel("compare_done");
        emitComparisonBranches(op, promoted instanceof FloatingPointType, trueLabel, falseLabel);
        emitter.emit("jmp", falseLabel);
        emitter.label(trueLabel);
        emitter.emit("mov", RegisterAllocator.reg32(resultReg), "1");
        emitter.emit("jmp", doneLabel);
        emitter.label(falseLabel);
        emitter.emit("mov", RegisterAllocator.reg32(resultReg), "0");
        emitter.label(doneLabel);
        return new ExprResult(resultReg, IntegerType.INT);
    }

    private void emitComparisonBranches(
            String op, boolean floatingPoint, String trueLabel, String falseLabel) {
        if (floatingPoint) {
            switch (op) {
                case "==" -> {
                    emitter.emit("jp", falseLabel);
                    emitter.emit("je", trueLabel);
                }
                case "!=" -> {
                    emitter.emit("jp", trueLabel);
                    emitter.emit("jne", trueLabel);
                }
                case "<" -> {
                    emitter.emit("jp", falseLabel);
                    emitter.emit("jb", trueLabel);
                }
                case "<=" -> {
                    emitter.emit("jp", falseLabel);
                    emitter.emit("jbe", trueLabel);
                }
                case ">" -> emitter.emit("ja", trueLabel);
                case ">=" -> {
                    emitter.emit("jp", falseLabel);
                    emitter.emit("jae", trueLabel);
                }
                default -> throw new AssemblyException(
                        DiagnosticCode.GEN_UNSUPPORTED_OPERATION,
                        "Unsupported comparison operator: " + op,
                        null);
            }
            return;
        }
        String jump = switch (op) {
            case "==" -> "je";
            case "!=" -> "jne";
            case "<" -> "jl";
            case "<=" -> "jle";
            case ">" -> "jg";
            case ">=" -> "jge";
            default -> throw new AssemblyException(
                    DiagnosticCode.GEN_UNSUPPORTED_OPERATION,
                    "Unsupported comparison operator: " + op,
                    null);
        };
        emitter.emit(jump, trueLabel);
    }

    private static boolean isComparisonOperator(String op) {
        return "==".equals(op) || "!=".equals(op) || "<".equals(op)
                || "<=".equals(op) || ">".equals(op) || ">=".equals(op);
    }

    private ExprResult emitCast(SemanticNode node) {
        ExprResult inner = generateExpression(node.child(0));
        NumericType target = requireNumericType(node.typeName(), node);
        return convertValue(inner, target);
    }

    private ExprResult convertValue(ExprResult source, NumericType target) {
        if (source.type() == target) {
            return source;
        }
        if (source.type() instanceof IntegerType fromInt && target instanceof IntegerType toInt) {
            String reg = source.register();
            switch (toInt) {
                case LONG -> {
                    if (fromInt != IntegerType.LONG) {
                        emitter.emit("movsxd", RegisterAllocator.reg64(reg), RegisterAllocator.reg32(reg));
                    }
                }
                case INT -> {
                    if (fromInt == IntegerType.LONG) {
                        emitter.emit("mov", RegisterAllocator.reg32(reg), RegisterAllocator.reg32(reg));
                    }
                }
                case BYTE -> emitter.emit("movsx", RegisterAllocator.reg32(reg), RegisterAllocator.reg8(reg));
                case SHORT -> emitter.emit("movsx", RegisterAllocator.reg32(reg), RegisterAllocator.reg16(reg));
                case CHAR -> emitter.emit("movzx", RegisterAllocator.reg32(reg), RegisterAllocator.reg16(reg));
            }
            return new ExprResult(reg, toInt);
        }
        if (source.type() instanceof IntegerType fromInt && target instanceof FloatingPointType toFloat) {
            String xmm = xmmRegisters.allocate();
            floating.integralToFloating(xmm, toFloat, source.register(), fromInt);
            registers.free(source.register());
            return new ExprResult(xmm, toFloat);
        }
        if (source.type() instanceof FloatingPointType fromFloat && target instanceof FloatingPointType toFloat) {
            floating.floatingToFloating(source.register(), fromFloat, toFloat);
            return new ExprResult(source.register(), toFloat);
        }
        FloatingPointType fromFloat = (FloatingPointType) source.type();
        IntegerType toInt = (IntegerType) target;
        String gp = registers.allocate();
        floating.floatingToIntegral(gp, toInt, source.register(), fromFloat);
        xmmRegisters.free(source.register());
        return new ExprResult(gp, toInt);
    }

    private void freeResult(ExprResult result) {
        if (result.type().isFloatingPoint()) {
            xmmRegisters.free(result.register());
        } else {
            registers.free(result.register());
        }
    }

    private NumericType resolveType(SemanticNode node) {
        if (typedAst != null && node.sourceNode() != null) {
            Optional<TypeDescriptor> annotated = typedAst.typeOf(node.sourceNode());
            if (annotated.isPresent() && annotated.get() instanceof NumericType numericType) {
                return numericType;
            }
        }
        return switch (node.kind()) {
            case BOOLEAN_LITERAL -> IntegerType.INT;
            case INTEGER_LITERAL -> rangeValidator.parseJavaIntegerLiteral(node.literal()).type();
            case CHARACTER_LITERAL -> IntegerType.CHAR;
            case FLOATING_LITERAL -> floatingLiteralParser.parse(node.literal()).type();
            case IDENTIFIER -> memory.lookupDescriptor(node.name()) == BooleanType.BOOLEAN
                    ? IntegerType.INT : memory.lookupType(node.name());
            case UNARY_EXPRESSION -> NumericTypePromotion.unary(resolveType(node.child(0)));
            case BINARY_EXPRESSION -> {
                String op = node.operator();
                if ("<<".equals(op) || ">>".equals(op) || ">>>".equals(op)) {
                    yield IntegerPromotion.shift((IntegerType) resolveType(node.child(0)));
                }
                yield NumericTypePromotion.binary(resolveType(node.child(0)), resolveType(node.child(1)));
            }
            case CAST_EXPRESSION, VARIABLE_DECLARATION -> requireNumericType(node.typeName(), node);
            default -> throw new AssemblyException("Cannot resolve type for node: " + node.kind());
        };
    }

    private Optional<BigInteger> constantFromTypedAst(SemanticNode node) {
        if (typedAst == null || node.sourceNode() == null) {
            return Optional.empty();
        }
        return typedAst.constantOf(node.sourceNode());
    }

    private Optional<Double> floatingConstantFromTypedAst(SemanticNode node) {
        if (typedAst == null || node.sourceNode() == null) {
            return Optional.empty();
        }
        return typedAst.floatingConstantOf(node.sourceNode());
    }

    private NumericType requireNumericType(String typeName, SemanticNode node) {
        return NumericTypePromotion.resolve(typeName).orElseThrow(() -> new AssemblyException(
                DiagnosticCode.GEN_UNSUPPORTED_OPERATION,
                "Unsupported type for x86 codegen: " + typeName,
                locationOf(node)));
    }

    private TypeDescriptor requireStorageType(String typeName, SemanticNode node) {
        if (BooleanType.BOOLEAN.typeName().equals(typeName)) {
            return BooleanType.BOOLEAN;
        }
        return requireNumericType(typeName, node);
    }

    private static SourceLocation locationOf(SemanticNode node) {
        return node.sourceNode() == null ? null : node.sourceNode().location().orElse(null);
    }
}
