package rkcc.compiler.ir;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import rkcc.compiler.types.NumericType;

/**
 * Immutable Three-Address Code (TAC) instruction with explicit destination, operands,
 * result type, and source/trap metadata.
 */
public record TacInstruction(
        int index,
        TacOpcode opcode,
        Optional<TacOperand> destination,
        List<TacOperand> operands,
        Optional<NumericType> resultType,
        TacMetadata metadata) {

    public TacInstruction {
        if (index < 0) {
            throw new IllegalArgumentException("Instruction index must be >= 0");
        }
        Objects.requireNonNull(opcode, "opcode must not be null");
        destination = Objects.requireNonNull(destination, "destination must not be null");
        operands = List.copyOf(Objects.requireNonNull(operands, "operands must not be null"));
        resultType = Objects.requireNonNull(resultType, "resultType must not be null");
        Objects.requireNonNull(metadata, "metadata must not be null");
    }

    public static TacInstruction assign(
            int index, TacOperand dst, TacOperand src, NumericType resultType, TacMetadata metadata) {
        return new TacInstruction(
                index, TacOpcode.ASSIGN, Optional.of(dst), List.of(src), Optional.of(resultType), metadata);
    }

    public static TacInstruction binary(
            int index,
            TacOpcode opcode,
            TacOperand dst,
            TacOperand left,
            TacOperand right,
            NumericType resultType,
            TacMetadata metadata) {
        return new TacInstruction(
                index, opcode, Optional.of(dst), List.of(left, right), Optional.of(resultType), metadata);
    }

    public static TacInstruction unary(
            int index,
            TacOpcode opcode,
            TacOperand dst,
            TacOperand operand,
            NumericType resultType,
            TacMetadata metadata) {
        return new TacInstruction(
                index, opcode, Optional.of(dst), List.of(operand), Optional.of(resultType), metadata);
    }

    public static TacInstruction label(int index, String label, TacMetadata metadata) {
        return new TacInstruction(
                index,
                TacOpcode.LABEL,
                Optional.empty(),
                List.of(new TacOperand.LabelOperand(label)),
                Optional.empty(),
                metadata);
    }

    public static TacInstruction jump(int index, String targetLabel, TacMetadata metadata) {
        return new TacInstruction(
                index,
                TacOpcode.JUMP,
                Optional.empty(),
                List.of(new TacOperand.LabelOperand(targetLabel)),
                Optional.empty(),
                metadata);
    }

    public static TacInstruction branch(
            int index, boolean branchIfTrue, TacOperand condition, String targetLabel, TacMetadata metadata) {
        return new TacInstruction(
                index,
                branchIfTrue ? TacOpcode.BRANCH_IF_TRUE : TacOpcode.BRANCH_IF_FALSE,
                Optional.empty(),
                List.of(condition, new TacOperand.LabelOperand(targetLabel)),
                Optional.empty(),
                metadata);
    }

    public TacInstruction withIndexAndBlock(int newIndex, String blockId) {
        return new TacInstruction(
                newIndex, opcode, destination, operands, resultType, metadata.withBlockId(blockId));
    }

    public boolean isPure() {
        return !metadata.mayTrap() && !opcode.isControlFlow();
    }
}
