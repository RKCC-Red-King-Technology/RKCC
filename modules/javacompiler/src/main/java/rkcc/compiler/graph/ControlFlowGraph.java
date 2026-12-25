package rkcc.compiler.graph;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Immutable Control Flow Graph (CFG) with explicit {@code ENTRY} / {@code EXIT} nodes,
 * basic-block boundaries, reachability, loop back-edges, and unsupported-feature markers.
 */
public record ControlFlowGraph(
        String sourceName,
        String entryBlockId,
        String exitBlockId,
        List<BlockNode> blocks,
        List<Edge> edges,
        Set<String> reachableBlockIds,
        List<Edge> backEdges,
        List<String> unsupportedControlFlowFeatures) {

    public ControlFlowGraph {
        if (sourceName == null || sourceName.isBlank()) {
            sourceName = "<memory>";
        }
        Objects.requireNonNull(entryBlockId, "entryBlockId must not be null");
        Objects.requireNonNull(exitBlockId, "exitBlockId must not be null");
        blocks = List.copyOf(Objects.requireNonNull(blocks, "blocks must not be null"));
        edges = List.copyOf(Objects.requireNonNull(edges, "edges must not be null"));
        reachableBlockIds = Set.copyOf(Objects.requireNonNull(reachableBlockIds, "reachableBlockIds must not be null"));
        backEdges = List.copyOf(Objects.requireNonNull(backEdges, "backEdges must not be null"));
        unsupportedControlFlowFeatures = List.copyOf(
                Objects.requireNonNull(unsupportedControlFlowFeatures, "unsupportedControlFlowFeatures must not be null"));
    }

    public enum EdgeKind {
        ENTRY,
        FALLTHROUGH,
        UNCONDITIONAL,
        CONDITIONAL_TRUE,
        CONDITIONAL_FALSE,
        BACK_EDGE,
        EXIT
    }

    public record BlockNode(
            String id,
            boolean entry,
            boolean exit,
            int startInstructionIndex,
            int endInstructionIndex,
            int instructionCount,
            boolean reachable,
            List<String> predecessors,
            List<String> successors) {

        public BlockNode {
            if (id == null || id.isBlank()) {
                throw new IllegalArgumentException("Block id must not be blank");
            }
            predecessors = List.copyOf(Objects.requireNonNull(predecessors, "predecessors must not be null"));
            successors = List.copyOf(Objects.requireNonNull(successors, "successors must not be null"));
        }
    }

    public record Edge(
            String id,
            String sourceBlockId,
            String targetBlockId,
            EdgeKind kind) {

        public Edge {
            if (id == null || id.isBlank()) {
                throw new IllegalArgumentException("Edge id must not be blank");
            }
            Objects.requireNonNull(sourceBlockId, "sourceBlockId must not be null");
            Objects.requireNonNull(targetBlockId, "targetBlockId must not be null");
            Objects.requireNonNull(kind, "kind must not be null");
        }
    }

    public boolean hasLoops() {
        return !backEdges.isEmpty();
    }

    public void validate() {
        Set<String> blockIds = new HashSet<>();
        for (BlockNode b : blocks) {
            if (!blockIds.add(b.id())) {
                throw new IllegalStateException("Duplicate CFG block id: " + b.id());
            }
        }
        if (!blockIds.contains(entryBlockId) || !blockIds.contains(exitBlockId)) {
            throw new IllegalStateException("CFG missing entry or exit block");
        }
        for (Edge e : edges) {
            if (!blockIds.contains(e.sourceBlockId()) || !blockIds.contains(e.targetBlockId())) {
                throw new IllegalStateException("CFG edge references unknown block: " + e);
            }
        }
    }
}
