package rkcc.compiler.codegen;

import java.math.BigInteger;
import java.util.List;
import java.util.Optional;
import rkcc.compiler.diagnostics.DiagnosticCode;
import rkcc.compiler.diagnostics.SourceLocation;
import rkcc.compiler.semantic.OptimizationLevel;
import rkcc.compiler.semantic.SemanticNode;
import rkcc.compiler.semantic.TypedAst;
import rkcc.compiler.types.FloatingPointLiteralParser;
import rkcc.compiler.types.FloatingPointType;
import rkcc.compiler.types.IntegerPromotion;
import rkcc.compiler.types.IntegerType;
import rkcc.compiler.types.NumericType;
import rkcc.compiler.types.NumericTypePromotion;
import rkcc.compiler.types.RangeValidator;
import rkcc.compiler.types.TypeDescriptor;

/** Lowers SemanticNode statements and expressions into x86-64 NASM instructions (GP + SSE/SSE2). */
public class InstructionGenerator {
    private record ExprResult(String register, NumericType type) { }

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
    private final OptimizationLevel optimizationLevel;

    public InstructionGenerator(
            AssemblyEmitter emitter,
            RegisterAllocator registers,
            MemoryAllocator memory,
            TypedAst typedAst) {
        this(emitter, registers, new XmmRegisterAllocator(), memory, typedAst, OptimizationLevel.NONE);
    }

    public InstructionGenerator(
            AssemblyEmitter emitter,
            RegisterAllocator registers,
            XmmRegisterAllocator xmmRegisters,
            MemoryAllocator memory,
            TypedAst typedAst) {
        this(emitter, registers, xmmRegisters, memory, typedAst, OptimizationLevel.NONE);
    }

    public InstructionGenerator(
            AssemblyEmitter emitter,
            RegisterAllocator registers,
            XmmRegisterAllocator xmmRegisters,
            MemoryAllocator memory,
            TypedAst typedAst,
            OptimizationLevel optimizationLevel) {
        this.emitter = emitter;
        this.registers = registers;
        this.xmmRegisters = xmmRegisters;
        this.memory = memory;
        this.typedAst = typedAst;
        this.optimizationLevel = optimizationLevel == null ? OptimizationLevel.NONE : optimizationLevel;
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
            case VARIABLE_DECLARATION -> {
                NumericType targetType = requireNumericType(node.typeName(), node);
                memory.declare(node.name(), targetType);
                if (!node.children().isEmpty()) {
                    SemanticNode init = node.child(0);
                    emitter.comment(targetType.typeName() + " " + node.name());
                    ExprResult rhs = generateExpression(init);
                    store(node.name(), targetType, rhs);
                }
            }
            case ASSIGNMENT -> {
                NumericType targetType = memory.lookupType(node.name());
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

    private void store(String varName, NumericType targetType, ExprResult rhs) {
        ExprResult converted = convertValue(rhs, targetType);
        if (targetType instanceof IntegerType targetInt) {
            emitter.emit("mov", memory.operand(varName), RegisterAllocator.forType(converted.register(), targetInt));
            registers.free(converted.register());
        } else {
            floating.storeVariable(memory.operand(varName), (FloatingPointType) targetType, converted.register());
            xmmRegisters.free(converted.register());
        }
    }

    private ExprResult generateExpression(SemanticNode node) {
        return switch (node.kind()) {
            case INTEGER_LITERAL -> emitIntegerLiteral(node);
            case CHARACTER_LITERAL -> emitCharLiteral(node);
            case FLOATING_LITERAL -> emitFloatingLiteral(node);
            case IDENTIFIER -> emitLoad(node.name());
            case UNARY_EXPRESSION -> emitUnary(node);
            case BINARY_EXPRESSION -> emitBinary(node);
            case CAST_EXPRESSION -> emitCast(node);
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
        NumericType type = memory.lookupType(name);
        String memOp = memory.operand(name);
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

    private ExprResult emitUnary(SemanticNode node) {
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
        SemanticNode leftNode = node.child(0);
        SemanticNode rightNode = node.child(1);
        String op = node.operator();

        if (optimizationLevel.isEnabled()) {
            ExprResult optimized = tryEmitBinaryWithConstantRhs(op, leftNode, rightNode, node);
            if (optimized != null) {
                return optimized;
            }
        }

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
                    if (fromInt == IntegerType.CHAR && optimizationLevel.isEnabled()) {
                        // char is unsigned 16-bit loaded via movzx reg32, so upper 48 bits are already zero.
                    } else if (fromInt != IntegerType.LONG) {
                        emitter.emit("movsxd", RegisterAllocator.reg64(reg), RegisterAllocator.reg32(reg));
                    }
                }
                case INT -> {
                    if (fromInt == IntegerType.LONG && !optimizationLevel.isEnabled()) {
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
            case INTEGER_LITERAL -> rangeValidator.parseJavaIntegerLiteral(node.literal()).type();
            case CHARACTER_LITERAL -> IntegerType.CHAR;
            case FLOATING_LITERAL -> floatingLiteralParser.parse(node.literal()).type();
            case IDENTIFIER -> memory.lookupType(node.name());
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

    private ExprResult tryEmitBinaryWithConstantRhs(
            String op, SemanticNode leftNode, SemanticNode rightNode, SemanticNode binaryNode) {
        Optional<BigInteger> rightConstOpt = tryExtractIntegralConstant(rightNode);
        if (rightConstOpt.isEmpty()) {
            return null;
        }
        NumericType leftType = resolveType(leftNode);
        NumericType rightType = resolveType(rightNode);
        if (!leftType.isIntegral() || !rightType.isIntegral()) {
            return null;
        }
        BigInteger rightConst = rightConstOpt.get();

        if ("<<".equals(op) || ">>".equals(op) || ">>>".equals(op)) {
            ExprResult left = generateExpression(leftNode);
            IntegerType shiftType = IntegerPromotion.shift((IntegerType) left.type());
            left = convertValue(left, shiftType);
            boolean isLong = shiftType == IntegerType.LONG;
            int dist = rightConst.intValue() & (isLong ? 63 : 31);
            if (dist != 0) {
                String mnemonic = switch (op) {
                    case "<<" -> "shl";
                    case ">>" -> "sar";
                    case ">>>" -> "shr";
                    default -> throw new IllegalStateException("Unexpected shift: " + op);
                };
                String targetReg = isLong
                        ? RegisterAllocator.reg64(left.register())
                        : RegisterAllocator.reg32(left.register());
                emitter.emit(mnemonic, targetReg, Integer.toString(dist));
            }
            return left;
        }

        NumericType promoted = NumericTypePromotion.binary(leftType, rightType);
        boolean isLong = promoted == IntegerType.LONG;
        long immVal = isLong ? rightConst.longValue() : rightConst.intValue();

        if ("/".equals(op) || "%".equals(op)) {
            if (immVal == 0) {
                return null;
            }
            ExprResult left = generateExpression(leftNode);
            left = convertValue(left, promoted);
            boolean isRem = "%".equals(op);
            if (immVal == 1) {
                if (isRem) {
                    emitter.emit("xor", RegisterAllocator.reg32(left.register()),
                            RegisterAllocator.reg32(left.register()));
                }
                return left;
            }
            if (immVal == -1) {
                if (isRem) {
                    emitter.emit("xor", RegisterAllocator.reg32(left.register()),
                            RegisterAllocator.reg32(left.register()));
                } else {
                    String regOp = isLong
                            ? RegisterAllocator.reg64(left.register())
                            : RegisterAllocator.reg32(left.register());
                    emitter.emit("neg", regOp);
                }
                return left;
            }
            if (isLong) {
                emitter.emit("mov", "rcx", "0x" + Long.toHexString(immVal));
                emitter.emit("mov", "rax", RegisterAllocator.reg64(left.register()));
                emitter.emit("cqo");
                emitter.emit("idiv", "rcx");
                emitter.emit("mov", RegisterAllocator.reg64(left.register()), isRem ? "rdx" : "rax");
            } else {
                emitter.emit("mov", "ecx", Long.toString(immVal));
                emitter.emit("mov", "eax", RegisterAllocator.reg32(left.register()));
                emitter.emit("cdq");
                emitter.emit("idiv", "ecx");
                emitter.emit("mov", RegisterAllocator.reg32(left.register()), isRem ? "edx" : "eax");
            }
            return left;
        }

        if (immVal < Integer.MIN_VALUE || immVal > Integer.MAX_VALUE) {
            return null;
        }
        ExprResult left = generateExpression(leftNode);
        left = convertValue(left, promoted);
        String leftOp = isLong ? RegisterAllocator.reg64(left.register()) : RegisterAllocator.reg32(left.register());
        String immStr = Long.toString(immVal);

        switch (op) {
            case "+" -> {
                if (immVal != 0) emitter.emit("add", leftOp, immStr);
            }
            case "-" -> {
                if (immVal != 0) emitter.emit("sub", leftOp, immStr);
            }
            case "*" -> {
                if (immVal == 0) {
                    emitter.emit("xor", RegisterAllocator.reg32(left.register()),
                            RegisterAllocator.reg32(left.register()));
                } else if (immVal == -1) {
                    emitter.emit("neg", leftOp);
                } else if (immVal != 1) {
                    emitter.emit("imul", leftOp + ", " + leftOp, immStr);
                }
            }
            case "&" -> {
                if (immVal == 0) {
                    emitter.emit("xor", RegisterAllocator.reg32(left.register()),
                            RegisterAllocator.reg32(left.register()));
                } else if (immVal != -1) {
                    emitter.emit("and", leftOp, immStr);
                }
            }
            case "|" -> {
                if (immVal == -1) {
                    emitter.emit("mov", leftOp, "-1");
                } else if (immVal != 0) {
                    emitter.emit("or", leftOp, immStr);
                }
            }
            case "^" -> {
                if (immVal != 0) emitter.emit("xor", leftOp, immStr);
            }
            default -> {
                freeResult(left);
                throw new AssemblyException(
                        DiagnosticCode.GEN_UNSUPPORTED_OPERATION,
                        "Unsupported binary operator: " + op,
                        locationOf(binaryNode));
            }
        }
        return left;
    }

    private Optional<BigInteger> tryExtractIntegralConstant(SemanticNode node) {
        Optional<BigInteger> fromTyped = constantFromTypedAst(node);
        if (fromTyped.isPresent()) {
            return fromTyped;
        }
        if (node.kind() == SemanticNode.Kind.INTEGER_LITERAL) {
            return Optional.of(rangeValidator.parseJavaIntegerLiteral(node.literal()).value());
        }
        if (node.kind() == SemanticNode.Kind.CHARACTER_LITERAL) {
            return Optional.of(BigInteger.valueOf(rangeValidator.parseJavaCharacterLiteral(node.literal())));
        }
        return Optional.empty();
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

    private static SourceLocation locationOf(SemanticNode node) {
        return node.sourceNode() == null ? null : node.sourceNode().location().orElse(null);
    }
}
