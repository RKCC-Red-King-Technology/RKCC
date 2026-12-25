package rkcc.compiler.ir;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import rkcc.compiler.diagnostics.SourceLocation;
import rkcc.compiler.semantic.SemanticAnalysisResult;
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

/**
 * Lowers a semantically validated {@link SemanticNode} tree into an unoptimized, strongly typed
 * {@link TacProgram}.
 *
 * <p>Preserves source evaluation order, JLS numeric promotions, explicit casts, overflow wrap-around,
 * IEEE 754 floating-point semantics, and runtime division-by-zero traps without applying optimization
 * transformations.</p>
 */
public final class AstToTacGenerator {

    private final RangeValidator rangeValidator = new RangeValidator();
    private final FloatingPointLiteralParser floatParser = new FloatingPointLiteralParser();

    public TacProgram generate(SemanticNode program, SemanticAnalysisResult analysis) {
        return generate(program, analysis == null ? null : analysis.typedAst(), "<memory>");
    }

    public TacProgram generate(
            SemanticNode program, SemanticAnalysisResult analysis, String sourceName) {
        return generate(program, analysis == null ? null : analysis.typedAst(), sourceName);
    }

    public TacProgram generate(SemanticNode program, TypedAst typedAst, String sourceName) {
        Objects.requireNonNull(program, "program must not be null");
        Session session = new Session(typedAst);
        lowerProgramOrStatement(program, session);
        return TacProgram.fromInstructions(
                sourceName,
                session.instructions,
                session.tempCounter,
                new ArrayList<>(session.declaredVariables),
                new ArrayList<>(session.rootVariables));
    }

    private void lowerProgramOrStatement(SemanticNode root, Session session) {
        if (root.kind() == SemanticNode.Kind.PROGRAM) {
            for (SemanticNode stmt : root.children()) {
                lowerStatement(stmt, session, true);
            }
            return;
        }
        lowerStatement(root, session, true);
    }

    private void lowerStatement(SemanticNode node, Session session, boolean isRootScope) {
        switch (node.kind()) {
            case PROGRAM -> {
                for (SemanticNode child : node.children()) {
                    lowerStatement(child, session, isRootScope);
                }
            }
            case BLOCK -> {
                session.enterScope();
                try {
                    for (SemanticNode child : node.children()) {
                        lowerStatement(child, session, false);
                    }
                } finally {
                    session.exitScope();
                }
            }
            case VARIABLE_DECLARATION -> lowerDeclaration(node, session, isRootScope);
            case ASSIGNMENT -> lowerAssignment(node, session);
            case EXPRESSION_STATEMENT -> lowerExpression(node.child(0), session);
            default -> lowerExpression(node, session);
        }
    }

    private void lowerDeclaration(SemanticNode node, Session session, boolean isRootScope) {
        NumericType declaredType = resolveDeclaredType(node);
        TacOperand.VariableOperand varOp = session.declare(node.name(), declaredType, isRootScope);
        if (!node.children().isEmpty()) {
            SemanticNode initNode = node.child(0);
            TacOperand rhs = lowerExpression(initNode, session);
            TacOperand converted = convertIfNeeded(rhs, declaredType, locationOf(initNode), session);
            session.emit(TacInstruction.assign(
                    session.nextIndex(),
                    varOp,
                    converted,
                    declaredType,
                    TacMetadata.of(locationOf(node), "B0", false)));
        }
    }

    private void lowerAssignment(SemanticNode node, Session session) {
        TacOperand.VariableOperand target = session.lookup(node.name());
        SemanticNode rhsNode = node.child(0);
        TacOperand rhs = lowerExpression(rhsNode, session);
        TacOperand converted = convertIfNeeded(rhs, target.numericType(), locationOf(rhsNode), session);
        session.emit(TacInstruction.assign(
                session.nextIndex(),
                target,
                converted,
                target.numericType(),
                TacMetadata.of(locationOf(node), "B0", false)));
    }

    private TacOperand lowerExpression(SemanticNode node, Session session) {
        return switch (node.kind()) {
            case INTEGER_LITERAL -> lowerIntegerLiteral(node, session);
            case CHARACTER_LITERAL -> lowerCharLiteral(node, session);
            case FLOATING_LITERAL -> lowerFloatingLiteral(node, session);
            case IDENTIFIER -> session.lookup(node.name());
            case UNARY_EXPRESSION -> lowerUnary(node, session);
            case BINARY_EXPRESSION -> lowerBinary(node, session);
            case CAST_EXPRESSION -> lowerCast(node, session);
            default -> throw new IllegalArgumentException("Unsupported expression kind for TAC: " + node.kind());
        };
    }

    private TacOperand lowerIntegerLiteral(SemanticNode node, Session session) {
        IntegerType type = (IntegerType) resolveType(node, session);
        BigInteger value = session.constantOf(node)
                .orElseGet(() -> rangeValidator.parseJavaIntegerLiteral(node.literal()).value());
        return TacOperand.ConstantOperand.ofIntegral(type, value);
    }

    private TacOperand lowerCharLiteral(SemanticNode node, Session session) {
        int code = session.constantOf(node)
                .map(BigInteger::intValue)
                .orElseGet(() -> rangeValidator.parseJavaCharacterLiteral(node.literal()));
        return TacOperand.ConstantOperand.ofIntegral(IntegerType.CHAR, BigInteger.valueOf(code));
    }

    private TacOperand lowerFloatingLiteral(SemanticNode node, Session session) {
        Optional<Double> precomputed = session.floatingConstantOf(node);
        if (precomputed.isPresent()) {
            FloatingPointType type = (FloatingPointType) resolveType(node, session);
            return TacOperand.ConstantOperand.ofFloating(type, precomputed.get());
        }
        FloatingPointLiteralParser.ParsedFloatingLiteral parsed = floatParser.parse(node.literal());
        double val = parsed.type() == FloatingPointType.FLOAT ? parsed.floatValue() : parsed.doubleValue();
        return TacOperand.ConstantOperand.ofFloating(parsed.type(), val);
    }

    private TacOperand lowerUnary(SemanticNode node, Session session) {
        String op = node.operator();
        // JLS decimal MIN_VALUE special case under unary minus
        if ("-".equals(op) && node.child(0).kind() == SemanticNode.Kind.INTEGER_LITERAL) {
            String raw = node.child(0).literal();
            if (rangeValidator.isMinIntDecimalLiteral(raw)) {
                return TacOperand.ConstantOperand.ofIntegral(IntegerType.INT, BigInteger.valueOf(Integer.MIN_VALUE));
            }
            if (rangeValidator.isMinLongDecimalLiteral(raw)) {
                return TacOperand.ConstantOperand.ofIntegral(IntegerType.LONG, BigInteger.valueOf(Long.MIN_VALUE));
            }
        }

        TacOperand operand = lowerExpression(node.child(0), session);
        NumericType opType = operand.type().orElseThrow();
        NumericType resultType = NumericTypePromotion.unary(opType);
        TacOperand promoted = convertIfNeeded(operand, resultType, locationOf(node.child(0)), session);

        TacOpcode opcode = switch (op) {
            case "+" -> TacOpcode.UNARY_PLUS;
            case "-" -> TacOpcode.NEG;
            case "~" -> TacOpcode.BIT_NOT;
            default -> throw new IllegalArgumentException("Unsupported unary operator: " + op);
        };

        TacOperand.TempOperand dst = session.newTemp(resultType);
        session.emit(TacInstruction.unary(
                session.nextIndex(),
                opcode,
                dst,
                promoted,
                resultType,
                TacMetadata.of(locationOf(node), "B0", false)));
        return dst;
    }

    private TacOperand lowerBinary(SemanticNode node, Session session) {
        String op = node.operator();
        TacOperand rawLeft = lowerExpression(node.child(0), session);
        TacOperand rawRight = lowerExpression(node.child(1), session);

        NumericType leftType = rawLeft.type().orElseThrow();
        NumericType rightType = rawRight.type().orElseThrow();
        SourceLocation loc = locationOf(node);

        if ("<<".equals(op) || ">>".equals(op) || ">>>".equals(op)) {
            IntegerType shiftResult = IntegerPromotion.shift((IntegerType) leftType);
            TacOperand promotedLeft = convertIfNeeded(rawLeft, shiftResult, locationOf(node.child(0)), session);
            IntegerType rightIntType = (IntegerType) rightType;
            NumericType shiftDistType = rightIntType == IntegerType.LONG
                    ? IntegerType.LONG
                    : IntegerType.INT;
            TacOperand promotedRight = convertIfNeeded(rawRight, shiftDistType, locationOf(node.child(1)), session);

            TacOpcode opcode = switch (op) {
                case "<<" -> TacOpcode.SHL;
                case ">>" -> TacOpcode.SHR;
                case ">>>" -> TacOpcode.USHR;
                default -> throw new IllegalStateException("Unexpected shift: " + op);
            };
            TacOperand.TempOperand dst = session.newTemp(shiftResult);
            session.emit(TacInstruction.binary(
                    session.nextIndex(),
                    opcode,
                    dst,
                    promotedLeft,
                    promotedRight,
                    shiftResult,
                    TacMetadata.of(loc, "B0", false)));
            return dst;
        }

        NumericType promotedType = NumericTypePromotion.binary(leftType, rightType);
        TacOperand left = convertIfNeeded(rawLeft, promotedType, locationOf(node.child(0)), session);
        TacOperand right = convertIfNeeded(rawRight, promotedType, locationOf(node.child(1)), session);

        TacOpcode opcode = switch (op) {
            case "+" -> TacOpcode.ADD;
            case "-" -> TacOpcode.SUB;
            case "*" -> TacOpcode.MUL;
            case "/" -> TacOpcode.DIV;
            case "%" -> TacOpcode.MOD;
            case "&" -> TacOpcode.BIT_AND;
            case "|" -> TacOpcode.BIT_OR;
            case "^" -> TacOpcode.BIT_XOR;
            default -> throw new IllegalArgumentException("Unsupported binary operator: " + op);
        };

        boolean mayTrap = promotedType.isIntegral()
                && (opcode == TacOpcode.DIV || opcode == TacOpcode.MOD)
                && !isNonZeroIntegralConstant(right);

        TacOperand.TempOperand dst = session.newTemp(promotedType);
        session.emit(TacInstruction.binary(
                session.nextIndex(),
                opcode,
                dst,
                left,
                right,
                promotedType,
                TacMetadata.of(loc, "B0", mayTrap)));
        return dst;
    }

    private TacOperand lowerCast(SemanticNode node, Session session) {
        NumericType targetType = resolveDeclaredType(node);
        TacOperand inner = lowerExpression(node.child(0), session);
        TacOperand.TempOperand dst = session.newTemp(targetType);
        session.emit(TacInstruction.unary(
                session.nextIndex(),
                TacOpcode.CAST,
                dst,
                inner,
                targetType,
                TacMetadata.of(locationOf(node), "B0", false)));
        return dst;
    }

    private TacOperand convertIfNeeded(
            TacOperand operand, NumericType targetType, SourceLocation loc, Session session) {
        NumericType current = operand.type().orElseThrow();
        if (current.equals(targetType)) {
            return operand;
        }
        TacOperand.TempOperand dst = session.newTemp(targetType);
        session.emit(TacInstruction.unary(
                session.nextIndex(),
                TacOpcode.CAST,
                dst,
                operand,
                targetType,
                TacMetadata.synthetic(loc, "B0", false)));
        return dst;
    }

    private NumericType resolveType(SemanticNode node, Session session) {
        if (session.typedAst != null && node.sourceNode() != null) {
            Optional<TypeDescriptor> annotated = session.typedAst.typeOf(node.sourceNode());
            if (annotated.isPresent() && annotated.get() instanceof NumericType num) {
                return num;
            }
        }
        return switch (node.kind()) {
            case INTEGER_LITERAL -> rangeValidator.parseJavaIntegerLiteral(node.literal()).type();
            case CHARACTER_LITERAL -> IntegerType.CHAR;
            case FLOATING_LITERAL -> floatParser.parse(node.literal()).type();
            case IDENTIFIER -> session.lookup(node.name()).numericType();
            case UNARY_EXPRESSION -> NumericTypePromotion.unary(resolveType(node.child(0), session));
            case BINARY_EXPRESSION -> {
                String op = node.operator();
                if ("<<".equals(op) || ">>".equals(op) || ">>>".equals(op)) {
                    yield IntegerPromotion.shift((IntegerType) resolveType(node.child(0), session));
                }
                yield NumericTypePromotion.binary(resolveType(node.child(0), session), resolveType(node.child(1), session));
            }
            case CAST_EXPRESSION, VARIABLE_DECLARATION -> resolveDeclaredType(node);
            default -> throw new IllegalArgumentException("Cannot resolve type for node: " + node.kind());
        };
    }

    private static NumericType resolveDeclaredType(SemanticNode node) {
        return NumericTypePromotion.resolve(node.typeName())
                .orElseThrow(() -> new IllegalArgumentException("Unsupported numeric type: " + node.typeName()));
    }

    private static boolean isNonZeroIntegralConstant(TacOperand operand) {
        return operand instanceof TacOperand.ConstantOperand c
                && c.numericType().isIntegral()
                && c.intValue().signum() != 0;
    }

    private static SourceLocation locationOf(SemanticNode node) {
        return node.sourceNode() == null ? null : node.sourceNode().location().orElse(null);
    }

    private static final class Session {
        final TypedAst typedAst;
        final List<TacInstruction> instructions = new ArrayList<>();
        final List<Map<String, TacOperand.VariableOperand>> scopes = new ArrayList<>();
        final Set<String> declaredVariables = new LinkedHashSet<>();
        final Set<String> rootVariables = new LinkedHashSet<>();
        int tempCounter = 0;
        int scopeCounter = 0;

        Session(TypedAst typedAst) {
            this.typedAst = typedAst;
            scopes.add(new HashMap<>());
        }

        void enterScope() {
            scopes.add(new HashMap<>());
            scopeCounter++;
        }

        void exitScope() {
            scopes.remove(scopes.size() - 1);
        }

        TacOperand.VariableOperand declare(String name, NumericType type, boolean isRoot) {
            String scopedId = isRoot ? name : name + "#" + scopeCounter;
            TacOperand.VariableOperand op = new TacOperand.VariableOperand(name, scopedId, type, isRoot);
            scopes.get(scopes.size() - 1).put(name, op);
            declaredVariables.add(scopedId);
            if (isRoot) {
                rootVariables.add(scopedId);
            }
            return op;
        }

        TacOperand.VariableOperand lookup(String name) {
            for (int i = scopes.size() - 1; i >= 0; i--) {
                TacOperand.VariableOperand found = scopes.get(i).get(name);
                if (found != null) {
                    return found;
                }
            }
            throw new IllegalStateException("Undefined variable during TAC lowering: " + name);
        }

        TacOperand.TempOperand newTemp(NumericType type) {
            int id = tempCounter++;
            return new TacOperand.TempOperand("t" + id, id, type);
        }

        int nextIndex() {
            return instructions.size();
        }

        void emit(TacInstruction instruction) {
            instructions.add(instruction);
        }

        Optional<BigInteger> constantOf(SemanticNode node) {
            if (typedAst == null || node.sourceNode() == null) {
                return Optional.empty();
            }
            return typedAst.constantOf(node.sourceNode());
        }

        Optional<Double> floatingConstantOf(SemanticNode node) {
            if (typedAst == null || node.sourceNode() == null) {
                return Optional.empty();
            }
            return typedAst.floatingConstantOf(node.sourceNode());
        }
    }
}
