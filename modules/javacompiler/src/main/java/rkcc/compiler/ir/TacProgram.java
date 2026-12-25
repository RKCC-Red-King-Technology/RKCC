package rkcc.compiler.ir;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Immutable Three-Address Code program container produced by {@link AstToTacGenerator}
 * or {@link TacOptimizer}.
 */
public record TacProgram(
        String sourceName,
        List<TacInstruction> instructions,
        List<TacBasicBlock> basicBlocks,
        int temporaryCount,
        List<String> declaredVariables,
        List<String> rootVariables,
        Optional<String> entryBlockId) {

    public TacProgram {
        if (sourceName == null || sourceName.isBlank()) {
            sourceName = "<memory>";
        }
        instructions = List.copyOf(Objects.requireNonNull(instructions, "instructions must not be null"));
        basicBlocks = List.copyOf(Objects.requireNonNull(basicBlocks, "basicBlocks must not be null"));
        if (temporaryCount < 0) {
            throw new IllegalArgumentException("temporaryCount must be >= 0");
        }
        declaredVariables = List.copyOf(Objects.requireNonNull(declaredVariables, "declaredVariables must not be null"));
        rootVariables = List.copyOf(Objects.requireNonNull(rootVariables, "rootVariables must not be null"));
        entryBlockId = Objects.requireNonNull(entryBlockId, "entryBlockId must not be null");
    }

    /**
     * Partitions a flat instruction list into basic blocks at {@code LABEL} targets and
     * control-flow terminators ({@code JUMP}, {@code BRANCH_IF_TRUE}, {@code BRANCH_IF_FALSE}),
     * returning a re-indexed {@link TacProgram}.
     */
    public static TacProgram fromInstructions(
            String sourceName,
            List<TacInstruction> rawInstructions,
            int temporaryCount,
            List<String> declaredVariables,
            List<String> rootVariables) {
        if (rawInstructions.isEmpty()) {
            TacBasicBlock emptyEntry = new TacBasicBlock("B0", 0, List.of(), true, true);
            return new TacProgram(
                    sourceName,
                    List.of(),
                    List.of(emptyEntry),
                    temporaryCount,
                    declaredVariables,
                    rootVariables,
                    Optional.of("B0"));
        }

        List<TacBasicBlock> blocks = new ArrayList<>();
        List<TacInstruction> reindexedAll = new ArrayList<>(rawInstructions.size());
        List<TacInstruction> currentBlockInsns = new ArrayList<>();
        int blockIdx = 0;
        int instIdx = 0;

        for (int i = 0; i < rawInstructions.size(); i++) {
            TacInstruction raw = rawInstructions.get(i);
            if (raw.opcode() == TacOpcode.LABEL && !currentBlockInsns.isEmpty()) {
                String blockId = "B" + blockIdx;
                blocks.add(new TacBasicBlock(blockId, blockIdx, currentBlockInsns, blockIdx == 0, false));
                blockIdx++;
                currentBlockInsns = new ArrayList<>();
            }

            String blockId = "B" + blockIdx;
            TacInstruction updated = raw.withIndexAndBlock(instIdx++, blockId);
            currentBlockInsns.add(updated);
            reindexedAll.add(updated);

            boolean isTerminator = raw.opcode() == TacOpcode.JUMP
                    || raw.opcode() == TacOpcode.BRANCH_IF_TRUE
                    || raw.opcode() == TacOpcode.BRANCH_IF_FALSE;
            if (isTerminator && i + 1 < rawInstructions.size()) {
                blocks.add(new TacBasicBlock(blockId, blockIdx, currentBlockInsns, blockIdx == 0, false));
                blockIdx++;
                currentBlockInsns = new ArrayList<>();
            }
        }

        if (!currentBlockInsns.isEmpty()) {
            String blockId = "B" + blockIdx;
            blocks.add(new TacBasicBlock(blockId, blockIdx, currentBlockInsns, blockIdx == 0, true));
        } else if (!blocks.isEmpty()) {
            TacBasicBlock last = blocks.get(blocks.size() - 1);
            blocks.set(blocks.size() - 1,
                    new TacBasicBlock(last.id(), last.index(), last.instructions(), last.entry(), true));
        }

        return new TacProgram(
                sourceName,
                reindexedAll,
                blocks,
                temporaryCount,
                declaredVariables,
                rootVariables,
                Optional.of(blocks.get(0).id()));
    }
}
