package rkcc.compiler.ir;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import rkcc.compiler.types.FloatingPointType;
import rkcc.compiler.types.IntegerType;
import rkcc.compiler.types.NumericConversion;
import rkcc.compiler.types.NumericType;
import rkcc.compiler.types.TypeConverter;

/**
 * Post-TAC optimizer ({@code -O1}) applying composable, semantics-preserving passes over a
 * validated {@link TacProgram}:
 * <ol>
 *   <li>Constant folding, constant propagation, algebraic simplification, and strength reduction</li>
 *   <li>Copy propagation</li>
 *   <li>Common subexpression elimination (CSE)</li>
 *   <li>Safe dead-code and dead-store elimination</li>
 * </ol>
 */
public final class TacOptimizer {

    public record OptimizationReport(
            TacProgram program,
            int foldedCount,
            int propagatedCount,
            int copyEliminatedCount,
            int cseCount,
            int strengthReducedCount,
            int deadEliminatedCount) {
    }

    private final TypeConverter converter = new TypeConverter();

    public TacProgram optimize(TacProgram input) {
        return optimizeWithReport(input).program();
    }

    public OptimizationReport optimizeWithReport(TacProgram input) {
        Objects.requireNonNull(input, "input must not be null");
        Stats stats = new Stats();

        List<TacInstruction> current = new ArrayList<>(input.instructions());
        // Run two fast linear passes so copy/CSE unlocks extra constant folding & dead stores
        for (int round = 0; round < 2; round++) {
            current = foldPropagateAndStrengthen(current, stats);
            current = eliminateCopies(current, stats);
            current = eliminateCommonSubexpressions(current, stats);
            current = eliminateDeadStores(current, input.rootVariables(), stats);
        }

        TacProgram optimized = TacProgram.fromInstructions(
                input.sourceName(),
                current,
                input.temporaryCount(),
                input.declaredVariables(),
                input.rootVariables());
        return new OptimizationReport(
                optimized,
                stats.folded,
                stats.propagated,
                stats.copies,
                stats.cse,
                stats.strengthReduced,
                stats.deadEliminated);
    }

    // -------------------------------------------------------------------------
    // Pass 1: Constant Folding + Constant Propagation + Algebraic / Strength Reduction
    // -------------------------------------------------------------------------

    private List<TacInstruction> foldPropagateAndStrengthen(List<TacInstruction> insns, Stats stats) {
        List<TacInstruction> out = new ArrayList<>(insns.size());
        Map<String, TacOperand.ConstantOperand> knownConstants = new HashMap<>();

        for (TacInstruction insn : insns) {
            TacOpcode op = insn.opcode();
            if (op.isControlFlow()) {
                if (op == TacOpcode.BRANCH_IF_TRUE || op == TacOpcode.BRANCH_IF_FALSE) {
                    TacOperand cond = substituteConstant(insn.operands().get(0), knownConstants, stats);
                    out.add(new TacInstruction(
                            insn.index(), op, insn.destination(),
                            List.of(cond, insn.operands().get(1)), insn.resultType(), insn.metadata()));
                } else {
                    out.add(insn);
                }
                // Basic-block boundary resets flow-sensitive constants
                knownConstants.clear();
                continue;
            }
            if (op == TacOpcode.NOP || insn.destination().isEmpty()) {
                out.add(insn);
                continue;
            }

            TacOperand dst = insn.destination().get();
            NumericType resultType = insn.resultType().orElseThrow();
            String dstKey = dst.storageKey().orElse(null);

            if (op == TacOpcode.ASSIGN) {
                TacOperand src = substituteConstant(insn.operands().get(0), knownConstants, stats);
                if (src instanceof TacOperand.ConstantOperand c && dstKey != null) {
                    knownConstants.put(dstKey, c);
                } else if (dstKey != null) {
                    knownConstants.remove(dstKey);
                }
                out.add(TacInstruction.assign(insn.index(), dst, src, resultType, insn.metadata()));
                continue;
            }

            if (op.isUnary()) {
                TacOperand arg = substituteConstant(insn.operands().get(0), knownConstants, stats);
                if (arg instanceof TacOperand.ConstantOperand c) {
                    TacOperand.ConstantOperand folded = evalUnary(op, c, resultType);
                    if (folded != null) {
                        stats.folded++;
                        if (dstKey != null) knownConstants.put(dstKey, folded);
                        out.add(TacInstruction.assign(insn.index(), dst, folded, resultType, insn.metadata()));
                        continue;
                    }
                }
                if (op == TacOpcode.UNARY_PLUS || (op == TacOpcode.CAST && resultType.equals(arg.type().orElse(null)))) {
                    stats.strengthReduced++;
                    if (dstKey != null) knownConstants.remove(dstKey);
                    out.add(TacInstruction.assign(insn.index(), dst, arg, resultType, insn.metadata()));
                    continue;
                }
                if (dstKey != null) knownConstants.remove(dstKey);
                out.add(TacInstruction.unary(insn.index(), op, dst, arg, resultType, insn.metadata()));
                continue;
            }

            if (op.isBinary()) {
                TacOperand left = substituteConstant(insn.operands().get(0), knownConstants, stats);
                TacOperand right = substituteConstant(insn.operands().get(1), knownConstants, stats);

                if (left instanceof TacOperand.ConstantOperand lc && right instanceof TacOperand.ConstantOperand rc) {
                    TacOperand.ConstantOperand folded = evalBinary(op, lc, rc, resultType);
                    if (folded != null) {
                        stats.folded++;
                        if (dstKey != null) knownConstants.put(dstKey, folded);
                        TacMetadata clearTrap = new TacMetadata(
                                insn.metadata().sourceLocation(),
                                insn.metadata().basicBlockId(),
                                false,
                                insn.metadata().synthetic(),
                                insn.metadata().attributes());
                        out.add(TacInstruction.assign(insn.index(), dst, folded, resultType, clearTrap));
                        continue;
                    }
                }

                TacInstruction simplified = tryAlgebraicOrStrengthReduce(
                        insn, op, dst, left, right, resultType, stats);
                if (simplified != null) {
                    if (simplified.opcode() == TacOpcode.ASSIGN
                            && simplified.operands().get(0) instanceof TacOperand.ConstantOperand c
                            && dstKey != null) {
                        knownConstants.put(dstKey, c);
                    } else if (dstKey != null) {
                        knownConstants.remove(dstKey);
                    }
                    out.add(simplified);
                    continue;
                }

                if (dstKey != null) knownConstants.remove(dstKey);
                boolean mayTrap = resultType.isIntegral()
                        && (op == TacOpcode.DIV || op == TacOpcode.MOD)
                        && !(right instanceof TacOperand.ConstantOperand rc && rc.intValue().signum() != 0);
                TacMetadata meta = new TacMetadata(
                        insn.metadata().sourceLocation(),
                        insn.metadata().basicBlockId(),
                        mayTrap,
                        insn.metadata().synthetic(),
                        insn.metadata().attributes());
                out.add(TacInstruction.binary(insn.index(), op, dst, left, right, resultType, meta));
                continue;
            }

            if (dstKey != null) knownConstants.remove(dstKey);
            out.add(insn);
        }
        return out;
    }

    private TacOperand substituteConstant(
            TacOperand op, Map<String, TacOperand.ConstantOperand> knownConstants, Stats stats) {
        if (op.storageKey().isEmpty()) {
            return op;
        }
        TacOperand.ConstantOperand c = knownConstants.get(op.storageKey().get());
        if (c != null && c.numericType().equals(op.type().orElse(null))) {
            stats.propagated++;
            return c;
        }
        return op;
    }

    private TacInstruction tryAlgebraicOrStrengthReduce(
            TacInstruction orig,
            TacOpcode op,
            TacOperand dst,
            TacOperand left,
            TacOperand right,
            NumericType resultType,
            Stats stats) {
        TacMetadata pureMeta = new TacMetadata(
                orig.metadata().sourceLocation(),
                orig.metadata().basicBlockId(),
                false,
                orig.metadata().synthetic(),
                orig.metadata().attributes());

        if (resultType instanceof FloatingPointType fp) {
            if (op == TacOpcode.MUL) {
                if (isFpOne(right)) {
                    stats.strengthReduced++;
                    return TacInstruction.assign(orig.index(), dst, left, fp, pureMeta);
                }
                if (isFpOne(left)) {
                    stats.strengthReduced++;
                    return TacInstruction.assign(orig.index(), dst, right, fp, pureMeta);
                }
                if (isFpNegOne(right)) {
                    stats.strengthReduced++;
                    return TacInstruction.unary(orig.index(), TacOpcode.NEG, dst, left, fp, pureMeta);
                }
                if (isFpNegOne(left)) {
                    stats.strengthReduced++;
                    return TacInstruction.unary(orig.index(), TacOpcode.NEG, dst, right, fp, pureMeta);
                }
            } else if (op == TacOpcode.DIV) {
                if (isFpOne(right)) {
                    stats.strengthReduced++;
                    return TacInstruction.assign(orig.index(), dst, left, fp, pureMeta);
                }
                if (isFpNegOne(right)) {
                    stats.strengthReduced++;
                    return TacInstruction.unary(orig.index(), TacOpcode.NEG, dst, left, fp, pureMeta);
                }
            }
            return null;
        }

        IntegerType intType = (IntegerType) resultType;
        BigInteger lVal = left instanceof TacOperand.ConstantOperand c ? c.intValue() : null;
        BigInteger rVal = right instanceof TacOperand.ConstantOperand c ? c.intValue() : null;

        switch (op) {
            case ADD -> {
                if (BigInteger.ZERO.equals(rVal)) {
                    stats.strengthReduced++;
                    return TacInstruction.assign(orig.index(), dst, left, intType, pureMeta);
                }
                if (BigInteger.ZERO.equals(lVal)) {
                    stats.strengthReduced++;
                    return TacInstruction.assign(orig.index(), dst, right, intType, pureMeta);
                }
            }
            case SUB -> {
                if (BigInteger.ZERO.equals(rVal)) {
                    stats.strengthReduced++;
                    return TacInstruction.assign(orig.index(), dst, left, intType, pureMeta);
                }
                if (BigInteger.ZERO.equals(lVal)) {
                    stats.strengthReduced++;
                    return TacInstruction.unary(orig.index(), TacOpcode.NEG, dst, right, intType, pureMeta);
                }
                if (left.equals(right)) {
                    stats.strengthReduced++;
                    return TacInstruction.assign(
                            orig.index(), dst, TacOperand.ConstantOperand.ofIntegral(intType, BigInteger.ZERO),
                            intType, pureMeta);
                }
            }
            case MUL -> {
                if (BigInteger.ZERO.equals(rVal) || BigInteger.ZERO.equals(lVal)) {
                    stats.strengthReduced++;
                    return TacInstruction.assign(
                            orig.index(), dst, TacOperand.ConstantOperand.ofIntegral(intType, BigInteger.ZERO),
                            intType, pureMeta);
                }
                if (BigInteger.ONE.equals(rVal)) {
                    stats.strengthReduced++;
                    return TacInstruction.assign(orig.index(), dst, left, intType, pureMeta);
                }
                if (BigInteger.ONE.equals(lVal)) {
                    stats.strengthReduced++;
                    return TacInstruction.assign(orig.index(), dst, right, intType, pureMeta);
                }
                if (BigInteger.valueOf(-1).equals(rVal)) {
                    stats.strengthReduced++;
                    return TacInstruction.unary(orig.index(), TacOpcode.NEG, dst, left, intType, pureMeta);
                }
                if (BigInteger.valueOf(-1).equals(lVal)) {
                    stats.strengthReduced++;
                    return TacInstruction.unary(orig.index(), TacOpcode.NEG, dst, right, intType, pureMeta);
                }
                if (rVal != null && rVal.signum() > 0 && rVal.bitCount() == 1) {
                    int shift = rVal.getLowestSetBit();
                    stats.strengthReduced++;
                    return TacInstruction.binary(
                            orig.index(), TacOpcode.SHL, dst, left,
                            TacOperand.ConstantOperand.ofIntegral(IntegerType.INT, BigInteger.valueOf(shift)),
                            intType, pureMeta);
                }
                if (lVal != null && lVal.signum() > 0 && lVal.bitCount() == 1) {
                    int shift = lVal.getLowestSetBit();
                    stats.strengthReduced++;
                    return TacInstruction.binary(
                            orig.index(), TacOpcode.SHL, dst, right,
                            TacOperand.ConstantOperand.ofIntegral(IntegerType.INT, BigInteger.valueOf(shift)),
                            intType, pureMeta);
                }
            }
            case DIV -> {
                if (BigInteger.ONE.equals(rVal)) {
                    stats.strengthReduced++;
                    return TacInstruction.assign(orig.index(), dst, left, intType, pureMeta);
                }
                if (BigInteger.valueOf(-1).equals(rVal)) {
                    stats.strengthReduced++;
                    return TacInstruction.unary(orig.index(), TacOpcode.NEG, dst, left, intType, pureMeta);
                }
                if (BigInteger.ZERO.equals(lVal) && rVal != null && rVal.signum() != 0) {
                    stats.strengthReduced++;
                    return TacInstruction.assign(
                            orig.index(), dst, TacOperand.ConstantOperand.ofIntegral(intType, BigInteger.ZERO),
                            intType, pureMeta);
                }
            }
            case MOD -> {
                if (BigInteger.ONE.equals(rVal) || BigInteger.valueOf(-1).equals(rVal)) {
                    stats.strengthReduced++;
                    return TacInstruction.assign(
                            orig.index(), dst, TacOperand.ConstantOperand.ofIntegral(intType, BigInteger.ZERO),
                            intType, pureMeta);
                }
                if (BigInteger.ZERO.equals(lVal) && rVal != null && rVal.signum() != 0) {
                    stats.strengthReduced++;
                    return TacInstruction.assign(
                            orig.index(), dst, TacOperand.ConstantOperand.ofIntegral(intType, BigInteger.ZERO),
                            intType, pureMeta);
                }
            }
            case BIT_AND -> {
                if (BigInteger.ZERO.equals(rVal) || BigInteger.ZERO.equals(lVal)) {
                    stats.strengthReduced++;
                    return TacInstruction.assign(
                            orig.index(), dst, TacOperand.ConstantOperand.ofIntegral(intType, BigInteger.ZERO),
                            intType, pureMeta);
                }
                if (BigInteger.valueOf(-1).equals(rVal)) {
                    stats.strengthReduced++;
                    return TacInstruction.assign(orig.index(), dst, left, intType, pureMeta);
                }
                if (BigInteger.valueOf(-1).equals(lVal)) {
                    stats.strengthReduced++;
                    return TacInstruction.assign(orig.index(), dst, right, intType, pureMeta);
                }
                if (left.equals(right)) {
                    stats.strengthReduced++;
                    return TacInstruction.assign(orig.index(), dst, left, intType, pureMeta);
                }
            }
            case BIT_OR -> {
                if (BigInteger.ZERO.equals(rVal)) {
                    stats.strengthReduced++;
                    return TacInstruction.assign(orig.index(), dst, left, intType, pureMeta);
                }
                if (BigInteger.ZERO.equals(lVal)) {
                    stats.strengthReduced++;
                    return TacInstruction.assign(orig.index(), dst, right, intType, pureMeta);
                }
                if (BigInteger.valueOf(-1).equals(rVal) || BigInteger.valueOf(-1).equals(lVal)) {
                    stats.strengthReduced++;
                    return TacInstruction.assign(
                            orig.index(), dst, TacOperand.ConstantOperand.ofIntegral(intType, BigInteger.valueOf(-1)),
                            intType, pureMeta);
                }
                if (left.equals(right)) {
                    stats.strengthReduced++;
                    return TacInstruction.assign(orig.index(), dst, left, intType, pureMeta);
                }
            }
            case BIT_XOR -> {
                if (BigInteger.ZERO.equals(rVal)) {
                    stats.strengthReduced++;
                    return TacInstruction.assign(orig.index(), dst, left, intType, pureMeta);
                }
                if (BigInteger.ZERO.equals(lVal)) {
                    stats.strengthReduced++;
                    return TacInstruction.assign(orig.index(), dst, right, intType, pureMeta);
                }
                if (left.equals(right)) {
                    stats.strengthReduced++;
                    return TacInstruction.assign(
                            orig.index(), dst, TacOperand.ConstantOperand.ofIntegral(intType, BigInteger.ZERO),
                            intType, pureMeta);
                }
            }
            case SHL, SHR, USHR -> {
                if (rVal != null) {
                    int mask = intType == IntegerType.LONG ? 63 : 31;
                    int dist = rVal.intValue() & mask;
                    if (dist == 0) {
                        stats.strengthReduced++;
                        return TacInstruction.assign(orig.index(), dst, left, intType, pureMeta);
                    }
                    if (rVal.intValue() != dist) {
                        stats.strengthReduced++;
                        return TacInstruction.binary(
                                orig.index(), op, dst, left,
                                TacOperand.ConstantOperand.ofIntegral(IntegerType.INT, BigInteger.valueOf(dist)),
                                intType, pureMeta);
                    }
                }
                if (BigInteger.ZERO.equals(lVal)) {
                    stats.strengthReduced++;
                    return TacInstruction.assign(
                            orig.index(), dst, TacOperand.ConstantOperand.ofIntegral(intType, BigInteger.ZERO),
                            intType, pureMeta);
                }
            }
            default -> { }
        }
        return null;
    }

    // -------------------------------------------------------------------------
    // Pass 2: Copy Propagation
    // -------------------------------------------------------------------------

    private List<TacInstruction> eliminateCopies(List<TacInstruction> insns, Stats stats) {
        List<TacInstruction> out = new ArrayList<>(insns.size());
        Map<String, TacOperand> copyOf = new HashMap<>();
        Map<String, Set<String>> reverseDependents = new HashMap<>();

        for (TacInstruction insn : insns) {
            if (insn.opcode().isControlFlow()) {
                copyOf.clear();
                reverseDependents.clear();
                out.add(insn);
                continue;
            }
            if (insn.opcode() == TacOpcode.NOP || insn.destination().isEmpty()) {
                out.add(insn);
                continue;
            }

            List<TacOperand> rewrittenOps = new ArrayList<>(insn.operands().size());
            for (TacOperand op : insn.operands()) {
                String key = op.storageKey().orElse(null);
                if (key != null && copyOf.containsKey(key)) {
                    TacOperand target = copyOf.get(key);
                    if (target.type().equals(op.type())) {
                        stats.copies++;
                        rewrittenOps.add(target);
                        continue;
                    }
                }
                rewrittenOps.add(op);
            }

            TacOperand dst = insn.destination().get();
            String dstKey = dst.storageKey().orElse(null);
            if (dstKey != null) {
                invalidateCopiesReferencing(dstKey, copyOf, reverseDependents);
            }

            if (insn.opcode() == TacOpcode.ASSIGN) {
                TacOperand src = rewrittenOps.get(0);
                if (dst.equals(src)) {
                    stats.deadEliminated++;
                    continue;
                }
                if (dstKey != null && (src instanceof TacOperand.TempOperand || src instanceof TacOperand.VariableOperand)) {
                    copyOf.put(dstKey, src);
                    src.storageKey().ifPresent(srcKey ->
                            reverseDependents.computeIfAbsent(srcKey, k -> new HashSet<>()).add(dstKey));
                }
            }

            out.add(new TacInstruction(
                    insn.index(), insn.opcode(), insn.destination(), rewrittenOps, insn.resultType(), insn.metadata()));
        }
        return out;
    }

    private static void invalidateCopiesReferencing(
            String key,
            Map<String, TacOperand> copyOf,
            Map<String, Set<String>> reverseDependents) {
        copyOf.remove(key);
        Set<String> deps = reverseDependents.remove(key);
        if (deps != null) {
            for (String dep : deps) {
                copyOf.remove(dep);
            }
        }
    }

    // -------------------------------------------------------------------------
    // Pass 3: Common Subexpression Elimination (CSE)
    // -------------------------------------------------------------------------

    private List<TacInstruction> eliminateCommonSubexpressions(List<TacInstruction> insns, Stats stats) {
        List<TacInstruction> out = new ArrayList<>(insns.size());
        Map<ExprKey, TacOperand> availableExprs = new HashMap<>();
        Map<String, Set<ExprKey>> keysByOperand = new HashMap<>();

        for (TacInstruction insn : insns) {
            TacOpcode op = insn.opcode();
            if (op.isControlFlow()) {
                availableExprs.clear();
                keysByOperand.clear();
                out.add(insn);
                continue;
            }
            if (op == TacOpcode.NOP || insn.destination().isEmpty()) {
                out.add(insn);
                continue;
            }

            TacOperand dst = insn.destination().get();
            NumericType resultType = insn.resultType().orElseThrow();
            String dstKey = dst.storageKey().orElse(null);

            if ((op.isBinary() || op.isUnary()) && !insn.metadata().mayTrap()) {
                ExprKey key = buildExprKey(op, insn.operands(), resultType);
                TacOperand existing = availableExprs.get(key);
                if (existing != null && !existing.equals(dst)) {
                    stats.cse++;
                    if (dstKey != null) {
                        invalidateExprsFor(dstKey, availableExprs, keysByOperand);
                    }
                    out.add(TacInstruction.assign(insn.index(), dst, existing, resultType, insn.metadata()));
                    if (dst instanceof TacOperand.TempOperand) {
                        // Record temp alias? Skip re-registering duplicate key so earlier definition stays canonical
                    }
                    continue;
                }
                if (dstKey != null) {
                    invalidateExprsFor(dstKey, availableExprs, keysByOperand);
                }
                boolean dstOverwritesInput = dstKey != null && insn.operands().stream()
                        .anyMatch(o -> dstKey.equals(o.storageKey().orElse(null)));
                if (!dstOverwritesInput) {
                    availableExprs.put(key, dst);
                    for (TacOperand operand : insn.operands()) {
                        operand.storageKey().ifPresent(k ->
                                keysByOperand.computeIfAbsent(k, x -> new HashSet<>()).add(key));
                    }
                }
                out.add(insn);
                continue;
            }

            if (dstKey != null) {
                invalidateExprsFor(dstKey, availableExprs, keysByOperand);
            }
            out.add(insn);
        }
        return out;
    }

    private static ExprKey buildExprKey(TacOpcode op, List<TacOperand> operands, NumericType resultType) {
        if (op.isCommutative() && operands.size() == 2) {
            TacOperand a = operands.get(0);
            TacOperand b = operands.get(1);
            if (a.format().compareTo(b.format()) > 0) {
                return new ExprKey(op, b, a, resultType);
            }
            return new ExprKey(op, a, b, resultType);
        }
        return new ExprKey(op, operands.get(0), operands.size() > 1 ? operands.get(1) : null, resultType);
    }

    private static void invalidateExprsFor(
            String operandKey,
            Map<ExprKey, TacOperand> availableExprs,
            Map<String, Set<ExprKey>> keysByOperand) {
        Set<ExprKey> affected = keysByOperand.remove(operandKey);
        if (affected != null) {
            for (ExprKey k : affected) {
                availableExprs.remove(k);
            }
        }
    }

    // -------------------------------------------------------------------------
    // Pass 4: Dead Code & Dead Store Elimination
    // -------------------------------------------------------------------------

    private List<TacInstruction> eliminateDeadStores(
            List<TacInstruction> insns, List<String> rootVariables, Stats stats) {
        Set<String> liveKeys = new HashSet<>();
        for (String rootVar : rootVariables) {
            liveKeys.add("var:" + rootVar);
        }
        // If there are jumps/labels, keep all variables conservative around control flow
        boolean hasControlFlow = insns.stream().anyMatch(i -> i.opcode().isControlFlow());

        List<TacInstruction> keptReversed = new ArrayList<>(insns.size());
        for (int i = insns.size() - 1; i >= 0; i--) {
            TacInstruction insn = insns.get(i);
            TacOpcode op = insn.opcode();
            if (op.isControlFlow()) {
                if (hasControlFlow) {
                    for (String rootVar : rootVariables) {
                        liveKeys.add("var:" + rootVar);
                    }
                }
                for (TacOperand operand : insn.operands()) {
                    operand.storageKey().ifPresent(liveKeys::add);
                }
                keptReversed.add(insn);
                continue;
            }
            if (op == TacOpcode.NOP) {
                stats.deadEliminated++;
                continue;
            }
            if (insn.destination().isPresent()) {
                String dstKey = insn.destination().get().storageKey().orElse(null);
                boolean isLive = dstKey == null || liveKeys.contains(dstKey);
                if (!isLive && !insn.metadata().mayTrap()) {
                    stats.deadEliminated++;
                    continue;
                }
                if (dstKey != null) {
                    liveKeys.remove(dstKey);
                }
            }
            for (TacOperand operand : insn.operands()) {
                operand.storageKey().ifPresent(liveKeys::add);
            }
            keptReversed.add(insn);
        }
        Collections.reverse(keptReversed);
        return keptReversed;
    }

    // -------------------------------------------------------------------------
    // Constant Evaluation Helpers
    // -------------------------------------------------------------------------

    private TacOperand.ConstantOperand evalUnary(
            TacOpcode op, TacOperand.ConstantOperand c, NumericType resultType) {
        if (resultType instanceof FloatingPointType fp) {
            double val = c.asDouble();
            double res = switch (op) {
                case UNARY_PLUS -> fp == FloatingPointType.FLOAT ? (double) (+(float) val) : val;
                case NEG -> fp == FloatingPointType.FLOAT ? (double) (-(float) val) : -val;
                case CAST -> NumericConversion.castFloatingToFloating(val, fp);
                default -> throw new IllegalStateException("Unexpected unary fp opcode: " + op);
            };
            return TacOperand.ConstantOperand.ofFloating(fp, res);
        }
        IntegerType intTarget = (IntegerType) resultType;
        if (op == TacOpcode.CAST && c.numericType().isFloatingPoint()) {
            return TacOperand.ConstantOperand.ofIntegral(
                    intTarget, NumericConversion.castFloatingToIntegral(c.asDouble(), intTarget));
        }
        BigInteger v = c.intValue();
        BigInteger res = switch (op) {
            case UNARY_PLUS, CAST -> v;
            case NEG -> v.negate();
            case BIT_NOT -> v.not();
            default -> throw new IllegalStateException("Unexpected unary int opcode: " + op);
        };
        return TacOperand.ConstantOperand.ofIntegral(intTarget, converter.explicitCast(res, intTarget));
    }

    private TacOperand.ConstantOperand evalBinary(
            TacOpcode op,
            TacOperand.ConstantOperand left,
            TacOperand.ConstantOperand right,
            NumericType resultType) {
        if (resultType instanceof FloatingPointType fp) {
            if (fp == FloatingPointType.FLOAT) {
                float l = left.asFloat();
                float r = right.asFloat();
                float res = switch (op) {
                    case ADD -> l + r;
                    case SUB -> l - r;
                    case MUL -> l * r;
                    case DIV -> l / r;
                    case MOD -> l % r;
                    default -> throw new IllegalStateException("Unexpected float op: " + op);
                };
                return TacOperand.ConstantOperand.ofFloating(fp, res);
            }
            double l = left.asDouble();
            double r = right.asDouble();
            double res = switch (op) {
                case ADD -> l + r;
                case SUB -> l - r;
                case MUL -> l * r;
                case DIV -> l / r;
                case MOD -> l % r;
                default -> throw new IllegalStateException("Unexpected double op: " + op);
            };
            return TacOperand.ConstantOperand.ofFloating(fp, res);
        }

        IntegerType intType = (IntegerType) resultType;
        BigInteger l = left.intValue();
        BigInteger r = right.intValue();
        if ((op == TacOpcode.DIV || op == TacOpcode.MOD) && BigInteger.ZERO.equals(r)) {
            return null;
        }
        BigInteger res = switch (op) {
            case ADD -> l.add(r);
            case SUB -> l.subtract(r);
            case MUL -> l.multiply(r);
            case DIV -> intType == IntegerType.INT
                    ? BigInteger.valueOf(l.intValue() / r.intValue())
                    : BigInteger.valueOf(l.longValue() / r.longValue());
            case MOD -> intType == IntegerType.INT
                    ? BigInteger.valueOf(l.intValue() % r.intValue())
                    : BigInteger.valueOf(l.longValue() % r.longValue());
            case BIT_AND -> l.and(r);
            case BIT_OR -> l.or(r);
            case BIT_XOR -> l.xor(r);
            case SHL -> l.shiftLeft(shiftDist(r, intType));
            case SHR -> l.shiftRight(shiftDist(r, intType));
            case USHR -> {
                BigInteger unsigned = l.mod(BigInteger.ONE.shiftLeft(intType.bitWidth()));
                yield unsigned.shiftRight(shiftDist(r, intType));
            }
            default -> throw new IllegalStateException("Unexpected int op: " + op);
        };
        return TacOperand.ConstantOperand.ofIntegral(intType, converter.explicitCast(res, intType));
    }

    private static int shiftDist(BigInteger dist, IntegerType type) {
        return dist.intValue() & (type == IntegerType.LONG ? 0x3f : 0x1f);
    }

    private static boolean isFpOne(TacOperand op) {
        return op instanceof TacOperand.ConstantOperand c
                && c.numericType().isFloatingPoint()
                && !Double.isNaN(c.floatValue())
                && c.floatValue() == 1.0d;
    }

    private static boolean isFpNegOne(TacOperand op) {
        return op instanceof TacOperand.ConstantOperand c
                && c.numericType().isFloatingPoint()
                && !Double.isNaN(c.floatValue())
                && c.floatValue() == -1.0d;
    }

    private record ExprKey(TacOpcode op, TacOperand left, TacOperand right, NumericType resultType) { }

    private static final class Stats {
        int folded;
        int propagated;
        int copies;
        int cse;
        int strengthReduced;
        int deadEliminated;
    }
}
