package rkcc.compiler.semantic;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import rkcc.compiler.ast.AstNode;
import rkcc.compiler.diagnostics.SourceLocation;
import rkcc.compiler.types.FloatingPointLiteralParser;
import rkcc.compiler.types.FloatingPointType;
import rkcc.compiler.types.IntegerPromotion;
import rkcc.compiler.types.IntegerType;
import rkcc.compiler.types.NumericConversion;
import rkcc.compiler.types.NumericType;
import rkcc.compiler.types.NumericTypePromotion;
import rkcc.compiler.types.RangeValidator;
import rkcc.compiler.types.TypeConverter;
import rkcc.compiler.types.TypeDescriptor;

/**
 * IR-level optimizer operating on {@link SemanticNode} and {@link TypedAst} before x86-64 code
 * generation ({@code -O1}).
 *
 * <p>Performs constant folding materialization, intra-block constant propagation, algebraic
 * simplification, strength reduction, and dead code / dead store elimination while preserving
 * Java two's-complement wrap-around, runtime division-by-zero traps, and IEEE 754 semantics.</p>
 */
public final class SemanticAstOptimizer {

    /**
     * Optimized semantic IR and overlaid {@link TypedAst} annotations consumed by code generation.
     */
    public record OptimizedProgram(SemanticNode program, TypedAst typedAst) {
        public OptimizedProgram {
            Objects.requireNonNull(program, "program must not be null");
            Objects.requireNonNull(typedAst, "typedAst must not be null");
        }
    }

    private final RangeValidator rangeValidator = new RangeValidator();
    private final FloatingPointLiteralParser floatParser = new FloatingPointLiteralParser();
    private final TypeConverter converter = new TypeConverter();

    public OptimizedProgram optimize(SemanticNode root) {
        return optimize(root, new TypedAst(Map.of()));
    }

    public OptimizedProgram optimize(SemanticNode root, TypedAst baseTypedAst) {
        Objects.requireNonNull(root, "root must not be null");
        TypedAst safeBase = baseTypedAst == null ? new TypedAst(Map.of()) : baseTypedAst;
        Context ctx = new Context(safeBase);

        SemanticNode folded = optimizeStatement(root, ctx, true);
        SemanticNode cleaned = eliminateDeadCode(folded, ctx);

        TypedAst effectiveTypedAst = safeBase.withOverrides(
                ctx.extraTypes, ctx.extraConstants, ctx.extraFloatingConstants);
        return new OptimizedProgram(cleaned, effectiveTypedAst);
    }

    private SemanticNode optimizeStatement(SemanticNode node, Context ctx, boolean isRootLevel) {
        return switch (node.kind()) {
            case PROGRAM -> {
                List<SemanticNode> children = new ArrayList<>(node.children().size());
                for (SemanticNode child : node.children()) {
                    children.add(optimizeStatement(child, ctx, true));
                }
                yield new SemanticNode(
                        node.sourceNode(), SemanticNode.Kind.PROGRAM, null, null, null, null, false, children);
            }
            case BLOCK -> {
                ctx.enterScope();
                try {
                    List<SemanticNode> children = new ArrayList<>(node.children().size());
                    for (SemanticNode child : node.children()) {
                        children.add(optimizeStatement(child, ctx, false));
                    }
                    yield new SemanticNode(
                            node.sourceNode(), SemanticNode.Kind.BLOCK, null, null, null, null, false, children);
                } finally {
                    ctx.exitScope();
                }
            }
            case VARIABLE_DECLARATION -> optimizeDeclaration(node, ctx, isRootLevel);
            case ASSIGNMENT -> optimizeAssignment(node, ctx);
            case EXPRESSION_STATEMENT -> SemanticNode.node(
                    node.sourceNode(),
                    SemanticNode.Kind.EXPRESSION_STATEMENT,
                    optimizeExpression(node.child(0), ctx));
            default -> optimizeExpression(node, ctx);
        };
    }

    private SemanticNode optimizeDeclaration(SemanticNode node, Context ctx, boolean isRootLevel) {
        NumericType declaredType = resolveDeclaredType(node);
        SemanticNode optimizedInit = node.children().isEmpty()
                ? null
                : optimizeExpression(node.child(0), ctx);

        ConstantVal constVal = optimizedInit == null
                ? ConstantVal.none()
                : convertConstant(extractConstant(optimizedInit, ctx), declaredType);
        ctx.declare(node.name(), declaredType, constVal, isRootLevel);

        return SemanticNode.declaration(
                node.sourceNode(), node.name(), node.typeName(), node.isFinal(), optimizedInit);
    }

    private SemanticNode optimizeAssignment(SemanticNode node, Context ctx) {
        SemanticNode optimizedRhs = optimizeExpression(node.child(0), ctx);
        VarState binding = ctx.lookup(node.name());
        if (binding != null) {
            ConstantVal constVal = convertConstant(extractConstant(optimizedRhs, ctx), binding.type);
            binding.value = constVal;
        }
        return SemanticNode.assignment(node.sourceNode(), node.name(), optimizedRhs);
    }

    private SemanticNode optimizeExpression(SemanticNode node, Context ctx) {
        if (node.kind() == SemanticNode.Kind.INTEGER_LITERAL
                || node.kind() == SemanticNode.Kind.CHARACTER_LITERAL
                || node.kind() == SemanticNode.Kind.FLOATING_LITERAL) {
            return node;
        }

        // Check if SemanticAnalyzer already folded this node in base TypedAst
        ConstantVal preFolded = fromBaseTypedAst(node, ctx);
        if (preFolded.isPresent()) {
            return materializeConstant(node, preFolded, ctx);
        }

        return switch (node.kind()) {
            case IDENTIFIER -> optimizeIdentifier(node, ctx);
            case UNARY_EXPRESSION -> optimizeUnary(node, ctx);
            case BINARY_EXPRESSION -> optimizeBinary(node, ctx);
            case CAST_EXPRESSION -> optimizeCast(node, ctx);
            default -> node;
        };
    }

    private SemanticNode optimizeIdentifier(SemanticNode node, Context ctx) {
        VarState binding = ctx.lookup(node.name());
        if (binding != null && binding.value.isPresent()) {
            return materializeConstant(node, binding.value, ctx);
        }
        return node;
    }

    private SemanticNode optimizeUnary(SemanticNode node, Context ctx) {
        String op = node.operator();
        // JLS special case: -2147483648 or -9223372036854775808L
        if ("-".equals(op) && node.child(0).kind() == SemanticNode.Kind.INTEGER_LITERAL) {
            String raw = node.child(0).literal();
            if (rangeValidator.isMinIntDecimalLiteral(raw)) {
                return materializeConstant(
                        node, ConstantVal.integral(IntegerType.INT, BigInteger.valueOf(Integer.MIN_VALUE)), ctx);
            }
            if (rangeValidator.isMinLongDecimalLiteral(raw)) {
                return materializeConstant(
                        node, ConstantVal.integral(IntegerType.LONG, BigInteger.valueOf(Long.MIN_VALUE)), ctx);
            }
        }

        SemanticNode operand = optimizeExpression(node.child(0), ctx);
        NumericType opType = resolveType(operand, ctx);
        NumericType resultType = NumericTypePromotion.unary(opType);

        ConstantVal operandConst = extractConstant(operand, ctx);
        if (operandConst.isPresent()) {
            ConstantVal folded = evalUnaryConstant(op, operandConst, resultType);
            if (folded.isPresent()) {
                return materializeConstant(node, folded, ctx);
            }
        }

        // Algebraic simplifications on unary expressions
        if ("+".equals(op)) {
            return promoteIfNeeded(operand, opType, resultType, node, ctx);
        }
        if (operand.kind() == SemanticNode.Kind.UNARY_EXPRESSION && op.equals(operand.operator())) {
            // --x -> x, ~~x -> x (with unary promotion preserved)
            if ("-".equals(op) || "~".equals(op)) {
                SemanticNode inner = operand.child(0);
                NumericType innerType = resolveType(inner, ctx);
                return promoteIfNeeded(inner, innerType, resultType, node, ctx);
            }
        }

        return recordType(
                SemanticNode.unary(syntheticSource(node), op, operand),
                resultType,
                ctx);
    }

    private SemanticNode optimizeBinary(SemanticNode node, Context ctx) {
        String op = node.operator();
        SemanticNode left = optimizeExpression(node.child(0), ctx);
        SemanticNode right = optimizeExpression(node.child(1), ctx);

        NumericType leftType = resolveType(left, ctx);
        NumericType rightType = resolveType(right, ctx);
        boolean isShift = "<<".equals(op) || ">>".equals(op) || ">>>".equals(op);
        NumericType resultType = isShift
                ? IntegerPromotion.shift((IntegerType) leftType)
                : NumericTypePromotion.binary(leftType, rightType);

        ConstantVal leftConst = extractConstant(left, ctx);
        ConstantVal rightConst = extractConstant(right, ctx);

        // Constant folding
        if (leftConst.isPresent() && rightConst.isPresent()) {
            ConstantVal folded = evalBinaryConstant(op, leftConst, rightConst, resultType);
            if (folded.isPresent()) {
                return materializeConstant(node, folded, ctx);
            }
        }

        if (resultType instanceof FloatingPointType fpType) {
            SemanticNode simplifiedFp = simplifyFloatingBinary(
                    node, op, left, leftType, leftConst, right, rightType, rightConst, fpType, ctx);
            if (simplifiedFp != null) {
                return simplifiedFp;
            }
            return recordType(
                    SemanticNode.binary(syntheticSource(node), op, left, right),
                    fpType,
                    ctx);
        }

        IntegerType intResult = (IntegerType) resultType;
        SemanticNode simplifiedInt = simplifyIntegralBinary(
                node, op, left, leftType, leftConst, right, rightType, rightConst, intResult, ctx);
        if (simplifiedInt != null) {
            return simplifiedInt;
        }
        return recordType(
                SemanticNode.binary(syntheticSource(node), op, left, right),
                intResult,
                ctx);
    }

    private SemanticNode simplifyIntegralBinary(
            SemanticNode orig,
            String op,
            SemanticNode left,
            NumericType leftType,
            ConstantVal leftConst,
            SemanticNode right,
            NumericType rightType,
            ConstantVal rightConst,
            IntegerType resultType,
            Context ctx) {

        BigInteger lVal = leftConst.intVal;
        BigInteger rVal = rightConst.intVal;

        if ("<<".equals(op) || ">>".equals(op) || ">>>".equals(op)) {
            if (rVal != null) {
                int mask = resultType == IntegerType.LONG ? 63 : 31;
                int dist = rVal.intValue() & mask;
                if (dist == 0) {
                    return promoteIfNeeded(left, leftType, resultType, orig, ctx);
                }
                if (rVal.intValue() != dist || !IntegerType.INT.equals(rightType)) {
                    SemanticNode maskedRight = materializeConstant(
                            right, ConstantVal.integral(IntegerType.INT, BigInteger.valueOf(dist)), ctx);
                    return recordType(
                            SemanticNode.binary(syntheticSource(orig), op, left, maskedRight),
                            resultType,
                            ctx);
                }
            }
            if (BigInteger.ZERO.equals(lVal) && !canTrap(right, ctx)) {
                return materializeConstant(orig, ConstantVal.integral(resultType, BigInteger.ZERO), ctx);
            }
            return null;
        }

        switch (op) {
            case "+" -> {
                if (BigInteger.ZERO.equals(rVal)) {
                    return promoteIfNeeded(left, leftType, resultType, orig, ctx);
                }
                if (BigInteger.ZERO.equals(lVal)) {
                    return promoteIfNeeded(right, rightType, resultType, orig, ctx);
                }
            }
            case "-" -> {
                if (BigInteger.ZERO.equals(rVal)) {
                    return promoteIfNeeded(left, leftType, resultType, orig, ctx);
                }
                if (BigInteger.ZERO.equals(lVal)) {
                    return recordType(
                            SemanticNode.unary(
                                    syntheticSource(orig),
                                    "-",
                                    promoteIfNeeded(right, rightType, resultType, orig, ctx)),
                            resultType,
                            ctx);
                }
                if (samePureExpression(left, right, ctx)) {
                    return materializeConstant(orig, ConstantVal.integral(resultType, BigInteger.ZERO), ctx);
                }
            }
            case "*" -> {
                if (BigInteger.ZERO.equals(rVal) && !canTrap(left, ctx)) {
                    return materializeConstant(orig, ConstantVal.integral(resultType, BigInteger.ZERO), ctx);
                }
                if (BigInteger.ZERO.equals(lVal) && !canTrap(right, ctx)) {
                    return materializeConstant(orig, ConstantVal.integral(resultType, BigInteger.ZERO), ctx);
                }
                if (BigInteger.ONE.equals(rVal)) {
                    return promoteIfNeeded(left, leftType, resultType, orig, ctx);
                }
                if (BigInteger.ONE.equals(lVal)) {
                    return promoteIfNeeded(right, rightType, resultType, orig, ctx);
                }
                if (BigInteger.valueOf(-1).equals(rVal)) {
                    return recordType(
                            SemanticNode.unary(
                                    syntheticSource(orig),
                                    "-",
                                    promoteIfNeeded(left, leftType, resultType, orig, ctx)),
                            resultType,
                            ctx);
                }
                if (BigInteger.valueOf(-1).equals(lVal)) {
                    return recordType(
                            SemanticNode.unary(
                                    syntheticSource(orig),
                                    "-",
                                    promoteIfNeeded(right, rightType, resultType, orig, ctx)),
                            resultType,
                            ctx);
                }
                // Strength reduction: x * 2^k -> x << k
                if (rVal != null && rVal.signum() > 0 && rVal.bitCount() == 1) {
                    int shift = rVal.getLowestSetBit();
                    SemanticNode promotedLeft = promoteIfNeeded(left, leftType, resultType, orig, ctx);
                    SemanticNode shiftConst = materializeConstant(
                            right, ConstantVal.integral(IntegerType.INT, BigInteger.valueOf(shift)), ctx);
                    return recordType(
                            SemanticNode.binary(syntheticSource(orig), "<<", promotedLeft, shiftConst),
                            resultType,
                            ctx);
                }
                if (lVal != null && lVal.signum() > 0 && lVal.bitCount() == 1) {
                    int shift = lVal.getLowestSetBit();
                    SemanticNode promotedRight = promoteIfNeeded(right, rightType, resultType, orig, ctx);
                    SemanticNode shiftConst = materializeConstant(
                            left, ConstantVal.integral(IntegerType.INT, BigInteger.valueOf(shift)), ctx);
                    return recordType(
                            SemanticNode.binary(syntheticSource(orig), "<<", promotedRight, shiftConst),
                            resultType,
                            ctx);
                }
            }
            case "/" -> {
                if (BigInteger.ONE.equals(rVal)) {
                    return promoteIfNeeded(left, leftType, resultType, orig, ctx);
                }
                if (BigInteger.valueOf(-1).equals(rVal)) {
                    return recordType(
                            SemanticNode.unary(
                                    syntheticSource(orig),
                                    "-",
                                    promoteIfNeeded(left, leftType, resultType, orig, ctx)),
                            resultType,
                            ctx);
                }
                if (BigInteger.ZERO.equals(lVal) && rVal != null && rVal.signum() != 0) {
                    return materializeConstant(orig, ConstantVal.integral(resultType, BigInteger.ZERO), ctx);
                }
            }
            case "%" -> {
                if ((BigInteger.ONE.equals(rVal) || BigInteger.valueOf(-1).equals(rVal)) && !canTrap(left, ctx)) {
                    return materializeConstant(orig, ConstantVal.integral(resultType, BigInteger.ZERO), ctx);
                }
                if (BigInteger.ZERO.equals(lVal) && rVal != null && rVal.signum() != 0) {
                    return materializeConstant(orig, ConstantVal.integral(resultType, BigInteger.ZERO), ctx);
                }
            }
            case "&" -> {
                if (BigInteger.ZERO.equals(rVal) && !canTrap(left, ctx)) {
                    return materializeConstant(orig, ConstantVal.integral(resultType, BigInteger.ZERO), ctx);
                }
                if (BigInteger.ZERO.equals(lVal) && !canTrap(right, ctx)) {
                    return materializeConstant(orig, ConstantVal.integral(resultType, BigInteger.ZERO), ctx);
                }
                if (BigInteger.valueOf(-1).equals(rVal)) {
                    return promoteIfNeeded(left, leftType, resultType, orig, ctx);
                }
                if (BigInteger.valueOf(-1).equals(lVal)) {
                    return promoteIfNeeded(right, rightType, resultType, orig, ctx);
                }
                if (samePureExpression(left, right, ctx)) {
                    return promoteIfNeeded(left, leftType, resultType, orig, ctx);
                }
            }
            case "|" -> {
                if (BigInteger.ZERO.equals(rVal)) {
                    return promoteIfNeeded(left, leftType, resultType, orig, ctx);
                }
                if (BigInteger.ZERO.equals(lVal)) {
                    return promoteIfNeeded(right, rightType, resultType, orig, ctx);
                }
                if (BigInteger.valueOf(-1).equals(rVal) && !canTrap(left, ctx)) {
                    return materializeConstant(orig, ConstantVal.integral(resultType, BigInteger.valueOf(-1)), ctx);
                }
                if (BigInteger.valueOf(-1).equals(lVal) && !canTrap(right, ctx)) {
                    return materializeConstant(orig, ConstantVal.integral(resultType, BigInteger.valueOf(-1)), ctx);
                }
                if (samePureExpression(left, right, ctx)) {
                    return promoteIfNeeded(left, leftType, resultType, orig, ctx);
                }
            }
            case "^" -> {
                if (BigInteger.ZERO.equals(rVal)) {
                    return promoteIfNeeded(left, leftType, resultType, orig, ctx);
                }
                if (BigInteger.ZERO.equals(lVal)) {
                    return promoteIfNeeded(right, rightType, resultType, orig, ctx);
                }
                if (samePureExpression(left, right, ctx)) {
                    return materializeConstant(orig, ConstantVal.integral(resultType, BigInteger.ZERO), ctx);
                }
            }
            default -> { }
        }
        return null;
    }

    private SemanticNode simplifyFloatingBinary(
            SemanticNode orig,
            String op,
            SemanticNode left,
            NumericType leftType,
            ConstantVal leftConst,
            SemanticNode right,
            NumericType rightType,
            ConstantVal rightConst,
            FloatingPointType resultType,
            Context ctx) {
        Double lVal = leftConst.fpVal;
        Double rVal = rightConst.fpVal;
        switch (op) {
            case "*" -> {
                if (isExactOne(rVal)) {
                    return promoteIfNeeded(left, leftType, resultType, orig, ctx);
                }
                if (isExactOne(lVal)) {
                    return promoteIfNeeded(right, rightType, resultType, orig, ctx);
                }
                if (isExactNegOne(rVal)) {
                    return recordType(
                            SemanticNode.unary(
                                    syntheticSource(orig),
                                    "-",
                                    promoteIfNeeded(left, leftType, resultType, orig, ctx)),
                            resultType,
                            ctx);
                }
                if (isExactNegOne(lVal)) {
                    return recordType(
                            SemanticNode.unary(
                                    syntheticSource(orig),
                                    "-",
                                    promoteIfNeeded(right, rightType, resultType, orig, ctx)),
                            resultType,
                            ctx);
                }
            }
            case "/" -> {
                if (isExactOne(rVal)) {
                    return promoteIfNeeded(left, leftType, resultType, orig, ctx);
                }
                if (isExactNegOne(rVal)) {
                    return recordType(
                            SemanticNode.unary(
                                    syntheticSource(orig),
                                    "-",
                                    promoteIfNeeded(left, leftType, resultType, orig, ctx)),
                            resultType,
                            ctx);
                }
            }
            default -> { }
        }
        return null;
    }

    private SemanticNode optimizeCast(SemanticNode node, Context ctx) {
        NumericType target = NumericTypePromotion.resolve(node.typeName())
                .orElseThrow(() -> new IllegalStateException("Unsupported cast type: " + node.typeName()));
        SemanticNode operand = optimizeExpression(node.child(0), ctx);
        NumericType operandType = resolveType(operand, ctx);

        ConstantVal operandConst = extractConstant(operand, ctx);
        if (operandConst.isPresent()) {
            ConstantVal converted = convertConstant(operandConst, target);
            if (converted.isPresent()) {
                return materializeConstant(node, converted, ctx);
            }
        }

        if (operandType.equals(target)) {
            return operand;
        }
        return recordType(
                SemanticNode.cast(syntheticSource(node), node.typeName(), operand),
                target,
                ctx);
    }

    private SemanticNode promoteIfNeeded(
            SemanticNode expr,
            NumericType exprType,
            NumericType targetType,
            SemanticNode origin,
            Context ctx) {
        if (exprType.equals(targetType)) {
            return expr;
        }
        return recordType(
                SemanticNode.cast(syntheticSource(origin), targetType.typeName(), expr),
                targetType,
                ctx);
    }

    // -------------------------------------------------------------------------
    // Dead Code & Dead Store Elimination
    // -------------------------------------------------------------------------

    private SemanticNode eliminateDeadCode(SemanticNode node, Context ctx) {
        if (node.kind() != SemanticNode.Kind.PROGRAM) {
            return node;
        }
        Set<String> liveAtExit = new HashSet<>();
        for (SemanticNode child : node.children()) {
            if (child.kind() == SemanticNode.Kind.VARIABLE_DECLARATION) {
                liveAtExit.add(child.name());
            }
        }
        List<SemanticNode> kept = eliminateInStatementList(node.children(), liveAtExit, true, ctx);
        return new SemanticNode(
                node.sourceNode(), SemanticNode.Kind.PROGRAM, null, null, null, null, false, kept);
    }

    private List<SemanticNode> eliminateInStatementList(
            List<SemanticNode> statements,
            Set<String> liveVars,
            boolean isRootScope,
            Context ctx) {
        List<SemanticNode> reversedKept = new ArrayList<>(statements.size());
        for (int i = statements.size() - 1; i >= 0; i--) {
            SemanticNode stmt = statements.get(i);
            switch (stmt.kind()) {
                case EXPRESSION_STATEMENT -> {
                    SemanticNode expr = stmt.child(0);
                    if (canTrap(expr, ctx)) {
                        reversedKept.add(stmt);
                        collectReads(expr, liveVars);
                    }
                }
                case ASSIGNMENT -> {
                    String name = stmt.name();
                    SemanticNode rhs = stmt.child(0);
                    boolean isLive = liveVars.contains(name);
                    if (!isLive && !canTrap(rhs, ctx)) {
                        // Dead store: drop completely
                        continue;
                    }
                    reversedKept.add(stmt);
                    if (isLive) {
                        liveVars.remove(name);
                    }
                    collectReads(rhs, liveVars);
                }
                case VARIABLE_DECLARATION -> {
                    String name = stmt.name();
                    SemanticNode init = stmt.children().isEmpty() ? null : stmt.child(0);
                    boolean isLive = liveVars.contains(name);
                    if (isRootScope) {
                        // Root variables must remain declared for exit printing, but a dead
                        // non-trapping initializer store can be dropped.
                        if (!isLive && init != null && !canTrap(init, ctx)) {
                            reversedKept.add(SemanticNode.declaration(
                                    stmt.sourceNode(), name, stmt.typeName(), stmt.isFinal(), null));
                        } else {
                            reversedKept.add(stmt);
                            if (isLive) {
                                liveVars.remove(name);
                            }
                            if (init != null) {
                                collectReads(init, liveVars);
                            }
                        }
                    } else {
                        // Block-local variables are not printed at exit; drop if dead and pure.
                        if (!isLive) {
                            if (init != null && canTrap(init, ctx)) {
                                reversedKept.add(SemanticNode.node(
                                        stmt.sourceNode(), SemanticNode.Kind.EXPRESSION_STATEMENT, init));
                                collectReads(init, liveVars);
                            }
                        } else {
                            reversedKept.add(stmt);
                            liveVars.remove(name);
                            if (init != null) {
                                collectReads(init, liveVars);
                            }
                        }
                    }
                }
                case BLOCK -> {
                    // JLS 6.4 forbids shadowing, so local declarations inside BLOCK cannot
                    // refer to outer liveVars.
                    List<SemanticNode> cleanedBlock = eliminateInStatementList(
                            stmt.children(), liveVars, false, ctx);
                    if (!cleanedBlock.isEmpty()) {
                        reversedKept.add(new SemanticNode(
                                stmt.sourceNode(),
                                SemanticNode.Kind.BLOCK,
                                null,
                                null,
                                null,
                                null,
                                false,
                                cleanedBlock));
                    }
                }
                default -> {
                    reversedKept.add(stmt);
                    collectReads(stmt, liveVars);
                }
            }
        }
        Collections.reverse(reversedKept);
        return reversedKept;
    }

    private void collectReads(SemanticNode expr, Set<String> reads) {
        if (expr.kind() == SemanticNode.Kind.IDENTIFIER) {
            reads.add(expr.name());
            return;
        }
        for (SemanticNode child : expr.children()) {
            collectReads(child, reads);
        }
    }

    // -------------------------------------------------------------------------
    // Constant Evaluation & Helpers
    // -------------------------------------------------------------------------

    private ConstantVal evalUnaryConstant(String op, ConstantVal operand, NumericType resultType) {
        if (resultType instanceof FloatingPointType fp) {
            double v = operand.asDouble();
            double res = switch (op) {
                case "+" -> fp == FloatingPointType.FLOAT ? (double) (+(float) v) : v;
                case "-" -> fp == FloatingPointType.FLOAT ? (double) (-(float) v) : -v;
                default -> throw new IllegalStateException("Unexpected fp unary op: " + op);
            };
            return ConstantVal.floating(fp, res);
        }
        IntegerType intType = (IntegerType) resultType;
        BigInteger val = operand.intVal;
        BigInteger res = switch (op) {
            case "+" -> val;
            case "-" -> val.negate();
            case "~" -> val.not();
            default -> throw new IllegalStateException("Unexpected unary op: " + op);
        };
        return ConstantVal.integral(intType, converter.explicitCast(res, intType));
    }

    private ConstantVal evalBinaryConstant(
            String op, ConstantVal left, ConstantVal right, NumericType resultType) {
        if (resultType instanceof FloatingPointType fp) {
            if (fp == FloatingPointType.FLOAT) {
                float l = left.asFloat();
                float r = right.asFloat();
                float res = switch (op) {
                    case "+" -> l + r;
                    case "-" -> l - r;
                    case "*" -> l * r;
                    case "/" -> l / r;
                    case "%" -> l % r;
                    default -> throw new IllegalStateException("Unexpected float op: " + op);
                };
                return ConstantVal.floating(fp, (double) res);
            }
            double l = left.asDouble();
            double r = right.asDouble();
            double res = switch (op) {
                case "+" -> l + r;
                case "-" -> l - r;
                case "*" -> l * r;
                case "/" -> l / r;
                case "%" -> l % r;
                default -> throw new IllegalStateException("Unexpected double op: " + op);
            };
            return ConstantVal.floating(fp, res);
        }

        IntegerType intType = (IntegerType) resultType;
        BigInteger l = left.intVal;
        BigInteger r = right.intVal;
        if (("/".equals(op) || "%".equals(op)) && BigInteger.ZERO.equals(r)) {
            return ConstantVal.none();
        }
        BigInteger res = switch (op) {
            case "+" -> l.add(r);
            case "-" -> l.subtract(r);
            case "*" -> l.multiply(r);
            case "/" -> {
                if (intType == IntegerType.INT) {
                    yield BigInteger.valueOf(l.intValue() / r.intValue());
                }
                yield BigInteger.valueOf(l.longValue() / r.longValue());
            }
            case "%" -> {
                if (intType == IntegerType.INT) {
                    yield BigInteger.valueOf(l.intValue() % r.intValue());
                }
                yield BigInteger.valueOf(l.longValue() % r.longValue());
            }
            case "&" -> l.and(r);
            case "|" -> l.or(r);
            case "^" -> l.xor(r);
            case "<<" -> l.shiftLeft(shiftDist(r, intType));
            case ">>" -> l.shiftRight(shiftDist(r, intType));
            case ">>>" -> {
                BigInteger unsigned = l.mod(BigInteger.ONE.shiftLeft(intType.bitWidth()));
                yield unsigned.shiftRight(shiftDist(r, intType));
            }
            default -> throw new IllegalStateException("Unexpected int op: " + op);
        };
        return ConstantVal.integral(intType, converter.explicitCast(res, intType));
    }

    private ConstantVal convertConstant(ConstantVal val, NumericType target) {
        if (!val.isPresent()) {
            return ConstantVal.none();
        }
        if (target instanceof FloatingPointType fpTarget) {
            double converted = val.type.isFloatingPoint()
                    ? NumericConversion.castFloatingToFloating(val.asDouble(), fpTarget)
                    : NumericConversion.castIntegralToFloating(val.intVal, fpTarget);
            return ConstantVal.floating(fpTarget, converted);
        }
        IntegerType intTarget = (IntegerType) target;
        BigInteger converted = val.type.isFloatingPoint()
                ? NumericConversion.castFloatingToIntegral(val.asDouble(), intTarget)
                : converter.explicitCast(val.intVal, intTarget);
        return ConstantVal.integral(intTarget, converted);
    }

    private ConstantVal fromBaseTypedAst(SemanticNode node, Context ctx) {
        if (node.sourceNode() == null) {
            return ConstantVal.none();
        }
        Optional<TypeDescriptor> typeOpt = ctx.baseTypedAst.typeOf(node.sourceNode());
        if (typeOpt.isEmpty() || !(typeOpt.get() instanceof NumericType numType)) {
            return ConstantVal.none();
        }
        if (numType.isIntegral()) {
            return ctx.baseTypedAst.constantOf(node.sourceNode())
                    .map(v -> ConstantVal.integral((IntegerType) numType, v))
                    .orElse(ConstantVal.none());
        }
        return ctx.baseTypedAst.floatingConstantOf(node.sourceNode())
                .map(v -> ConstantVal.floating((FloatingPointType) numType, v))
                .orElse(ConstantVal.none());
    }

    private ConstantVal extractConstant(SemanticNode node, Context ctx) {
        if (node.sourceNode() != null) {
            TypeDescriptor recordedType = ctx.extraTypes.get(node.sourceNode());
            if (recordedType instanceof IntegerType intType) {
                BigInteger c = ctx.extraConstants.get(node.sourceNode());
                if (c != null) {
                    return ConstantVal.integral(intType, c);
                }
            } else if (recordedType instanceof FloatingPointType fpType) {
                Double d = ctx.extraFloatingConstants.get(node.sourceNode());
                if (d != null) {
                    return ConstantVal.floating(fpType, d);
                }
            }
            ConstantVal base = fromBaseTypedAst(node, ctx);
            if (base.isPresent()) {
                return base;
            }
        }
        return switch (node.kind()) {
            case INTEGER_LITERAL -> {
                RangeValidator.ParsedIntegerLiteral parsed =
                        rangeValidator.parseJavaIntegerLiteral(node.literal());
                yield ConstantVal.integral(parsed.type(), parsed.value());
            }
            case CHARACTER_LITERAL -> ConstantVal.integral(
                    IntegerType.CHAR,
                    BigInteger.valueOf(rangeValidator.parseJavaCharacterLiteral(node.literal())));
            case FLOATING_LITERAL -> {
                FloatingPointLiteralParser.ParsedFloatingLiteral parsed = floatParser.parse(node.literal());
                double val = parsed.type() == FloatingPointType.FLOAT ? parsed.floatValue() : parsed.doubleValue();
                yield ConstantVal.floating(parsed.type(), val);
            }
            default -> ConstantVal.none();
        };
    }

    private SemanticNode materializeConstant(SemanticNode origin, ConstantVal val, Context ctx) {
        AstNode marker = syntheticSource(origin);
        if (val.type instanceof FloatingPointType fpType) {
            ctx.extraTypes.put(marker, fpType);
            ctx.extraFloatingConstants.put(marker, val.fpVal);
            String lexeme = fpType == FloatingPointType.FLOAT
                    ? Float.toString(val.asFloat()) + "f"
                    : Double.toString(val.fpVal);
            return SemanticNode.floatingLiteral(marker, lexeme);
        }
        IntegerType intType = (IntegerType) val.type;
        ctx.extraTypes.put(marker, intType);
        ctx.extraConstants.put(marker, val.intVal);
        if (intType == IntegerType.CHAR) {
            return SemanticNode.characterLiteral(marker, "'" + (char) val.intVal.intValue() + "'");
        }
        String lexeme = intType == IntegerType.LONG
                ? val.intVal.toString() + "L"
                : val.intVal.toString();
        return SemanticNode.integerLiteral(marker, lexeme);
    }

    private NumericType resolveType(SemanticNode node, Context ctx) {
        if (node.sourceNode() != null) {
            TypeDescriptor extra = ctx.extraTypes.get(node.sourceNode());
            if (extra instanceof NumericType numType) {
                return numType;
            }
            Optional<TypeDescriptor> base = ctx.baseTypedAst.typeOf(node.sourceNode());
            if (base.isPresent() && base.get() instanceof NumericType numType) {
                return numType;
            }
        }
        return switch (node.kind()) {
            case INTEGER_LITERAL -> rangeValidator.parseJavaIntegerLiteral(node.literal()).type();
            case CHARACTER_LITERAL -> IntegerType.CHAR;
            case FLOATING_LITERAL -> floatParser.parse(node.literal()).type();
            case IDENTIFIER -> {
                VarState state = ctx.lookup(node.name());
                if (state == null) {
                    throw new IllegalStateException("Undeclared variable during optimization: " + node.name());
                }
                yield state.type;
            }
            case UNARY_EXPRESSION -> NumericTypePromotion.unary(resolveType(node.child(0), ctx));
            case BINARY_EXPRESSION -> {
                String op = node.operator();
                if ("<<".equals(op) || ">>".equals(op) || ">>>".equals(op)) {
                    yield IntegerPromotion.shift((IntegerType) resolveType(node.child(0), ctx));
                }
                yield NumericTypePromotion.binary(resolveType(node.child(0), ctx), resolveType(node.child(1), ctx));
            }
            case CAST_EXPRESSION, VARIABLE_DECLARATION -> resolveDeclaredType(node);
            default -> throw new IllegalStateException("Cannot resolve type for node: " + node.kind());
        };
    }

    private static NumericType resolveDeclaredType(SemanticNode node) {
        return NumericTypePromotion.resolve(node.typeName())
                .orElseThrow(() -> new IllegalStateException("Unsupported type: " + node.typeName()));
    }

    private SemanticNode recordType(SemanticNode node, NumericType type, Context ctx) {
        if (node.sourceNode() != null) {
            ctx.extraTypes.put(node.sourceNode(), type);
        }
        return node;
    }

    private boolean canTrap(SemanticNode expr, Context ctx) {
        if (expr.kind() == SemanticNode.Kind.BINARY_EXPRESSION
                && ("/".equals(expr.operator()) || "%".equals(expr.operator()))) {
            NumericType resultType = resolveType(expr, ctx);
            if (resultType.isIntegral()) {
                ConstantVal divisor = extractConstant(expr.child(1), ctx);
                if (!divisor.isPresent() || BigInteger.ZERO.equals(divisor.intVal)) {
                    return true;
                }
            }
        }
        for (SemanticNode child : expr.children()) {
            if (canTrap(child, ctx)) {
                return true;
            }
        }
        return false;
    }

    private boolean samePureExpression(SemanticNode a, SemanticNode b, Context ctx) {
        if (canTrap(a, ctx)) {
            return false;
        }
        return structurallyEqual(a, b);
    }

    private static boolean structurallyEqual(SemanticNode a, SemanticNode b) {
        if (a.kind() != b.kind()
                || !Objects.equals(a.name(), b.name())
                || !Objects.equals(a.typeName(), b.typeName())
                || !Objects.equals(a.operator(), b.operator())
                || !Objects.equals(a.literal(), b.literal())
                || a.children().size() != b.children().size()) {
            return false;
        }
        for (int i = 0; i < a.children().size(); i++) {
            if (!structurallyEqual(a.children().get(i), b.children().get(i))) {
                return false;
            }
        }
        return true;
    }

    private static int shiftDist(BigInteger dist, IntegerType type) {
        return dist.intValue() & (type == IntegerType.LONG ? 0x3f : 0x1f);
    }

    private static boolean isExactOne(Double v) {
        return v != null && !v.isNaN() && v.doubleValue() == 1.0d;
    }

    private static boolean isExactNegOne(Double v) {
        return v != null && !v.isNaN() && v.doubleValue() == -1.0d;
    }

    private static AstNode syntheticSource(SemanticNode origin) {
        Optional<SourceLocation> loc = origin.sourceNode() == null
                ? Optional.empty()
                : origin.sourceNode().location();
        return new SyntheticAstNode(origin.kind().name(), loc);
    }

    private record SyntheticAstNode(String nodeKind, Optional<SourceLocation> location) implements AstNode {
        @Override
        public Optional<TypeDescriptor> typeDescriptor() {
            return Optional.empty();
        }
    }

    private record ConstantVal(NumericType type, BigInteger intVal, Double fpVal) {
        static ConstantVal none() {
            return new ConstantVal(null, null, null);
        }

        static ConstantVal integral(IntegerType type, BigInteger val) {
            return new ConstantVal(type, val, null);
        }

        static ConstantVal floating(FloatingPointType type, Double val) {
            return new ConstantVal(type, null, val);
        }

        boolean isPresent() {
            return type != null && (intVal != null || fpVal != null);
        }

        double asDouble() {
            return fpVal != null ? fpVal : intVal.doubleValue();
        }

        float asFloat() {
            return fpVal != null ? fpVal.floatValue() : intVal.floatValue();
        }
    }

    private static final class VarState {
        final NumericType type;
        ConstantVal value;

        VarState(NumericType type, ConstantVal value) {
            this.type = type;
            this.value = value;
        }
    }

    private static final class Context {
        final TypedAst baseTypedAst;
        final IdentityHashMap<AstNode, TypeDescriptor> extraTypes = new IdentityHashMap<>();
        final IdentityHashMap<AstNode, BigInteger> extraConstants = new IdentityHashMap<>();
        final IdentityHashMap<AstNode, Double> extraFloatingConstants = new IdentityHashMap<>();
        final List<Map<String, VarState>> scopes = new ArrayList<>();

        Context(TypedAst baseTypedAst) {
            this.baseTypedAst = baseTypedAst;
            enterScope();
        }

        void enterScope() {
            scopes.add(new HashMap<>());
        }

        void exitScope() {
            scopes.remove(scopes.size() - 1);
        }

        void declare(String name, NumericType type, ConstantVal value, boolean isRootScope) {
            scopes.get(scopes.size() - 1).put(name, new VarState(type, value));
        }

        VarState lookup(String name) {
            for (int i = scopes.size() - 1; i >= 0; i--) {
                VarState v = scopes.get(i).get(name);
                if (v != null) {
                    return v;
                }
            }
            return null;
        }
    }
}
