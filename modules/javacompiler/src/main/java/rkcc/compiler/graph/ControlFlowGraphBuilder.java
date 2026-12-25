package rkcc.compiler.graph;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Queue;
import java.util.Set;
import rkcc.compiler.ir.TacBasicBlock;
import rkcc.compiler.ir.TacInstruction;
import rkcc.compiler.ir.TacOpcode;
import rkcc.compiler.ir.TacOperand;
import rkcc.compiler.ir.TacProgram;

/**
 * Constructs a {@link ControlFlowGraph} from a {@link TacProgram}.
 *
 * <p>Generates accurate straight-line CFGs for the current Java numeric subset while supporting
 * basic-block edges, reachability, and back-edge detection whenever branch/label IR instructions
 * are present. Does not fabricate branches for unsupported Java syntax.</p>
 */
public final class ControlFlowGraphBuilder {

    public static final String ENTRY_ID = "ENTRY";
    public static final String EXIT_ID = "EXIT";
    private static final List<String> UNSUPPORTED_JAVA_CONTROL_FLOW =
            List.of("if/else", "while/do-while", "for", "switch", "try/catch");

    public ControlFlowGraph build(TacProgram program) {
        Objects.requireNonNull(program, "program must not be null");
        List<TacBasicBlock> tacBlocks = program.basicBlocks();
        Map<String, String> labelToBlockId = new HashMap<>();
        Map<String, Integer> blockIndexById = new HashMap<>();

        for (TacBasicBlock block : tacBlocks) {
            blockIndexById.put(block.id(), block.index());
            if (!block.instructions().isEmpty()) {
                TacInstruction first = block.instructions().get(0);
                if (first.opcode() == TacOpcode.LABEL
                        && first.operands().get(0) instanceof TacOperand.LabelOperand lbl) {
                    labelToBlockId.put(lbl.label(), block.id());
                }
            }
        }

        List<ControlFlowGraph.Edge> edges = new ArrayList<>();
        Map<String, List<String>> successors = new HashMap<>();
        Map<String, List<String>> predecessors = new HashMap<>();
        initNodeMaps(tacBlocks, successors, predecessors);
        int edgeSeq = 0;

        String firstBlockId = tacBlocks.isEmpty() ? EXIT_ID : tacBlocks.get(0).id();
        edgeSeq = addEdge(edges, successors, predecessors, edgeSeq,
                ENTRY_ID, firstBlockId, ControlFlowGraph.EdgeKind.ENTRY);

        for (int i = 0; i < tacBlocks.size(); i++) {
            TacBasicBlock block = tacBlocks.get(i);
            String fallthroughTarget = (i + 1 < tacBlocks.size()) ? tacBlocks.get(i + 1).id() : EXIT_ID;
            ControlFlowGraph.EdgeKind fallthroughKind =
                    (i + 1 < tacBlocks.size()) ? ControlFlowGraph.EdgeKind.FALLTHROUGH : ControlFlowGraph.EdgeKind.EXIT;

            if (block.instructions().isEmpty()) {
                edgeSeq = addEdge(edges, successors, predecessors, edgeSeq,
                        block.id(), fallthroughTarget, fallthroughKind);
                continue;
            }

            TacInstruction last = block.instructions().get(block.instructions().size() - 1);
            if (last.opcode() == TacOpcode.JUMP) {
                String targetLabel = ((TacOperand.LabelOperand) last.operands().get(0)).label();
                String targetBlock = labelToBlockId.getOrDefault(targetLabel, EXIT_ID);
                ControlFlowGraph.EdgeKind kind = isBackward(block.index(), blockIndexById.get(targetBlock))
                        ? ControlFlowGraph.EdgeKind.BACK_EDGE
                        : ControlFlowGraph.EdgeKind.UNCONDITIONAL;
                edgeSeq = addEdge(edges, successors, predecessors, edgeSeq, block.id(), targetBlock, kind);
            } else if (last.opcode() == TacOpcode.BRANCH_IF_TRUE
                    || last.opcode() == TacOpcode.BRANCH_IF_FALSE) {
                String targetLabel = ((TacOperand.LabelOperand) last.operands().get(1)).label();
                String targetBlock = labelToBlockId.getOrDefault(targetLabel, EXIT_ID);
                ControlFlowGraph.EdgeKind takenKind = isBackward(block.index(), blockIndexById.get(targetBlock))
                        ? ControlFlowGraph.EdgeKind.BACK_EDGE
                        : ControlFlowGraph.EdgeKind.CONDITIONAL_TRUE;
                edgeSeq = addEdge(edges, successors, predecessors, edgeSeq, block.id(), targetBlock, takenKind);
                ControlFlowGraph.EdgeKind falseKind = (i + 1 < tacBlocks.size())
                        ? ControlFlowGraph.EdgeKind.CONDITIONAL_FALSE
                        : ControlFlowGraph.EdgeKind.EXIT;
                edgeSeq = addEdge(edges, successors, predecessors, edgeSeq,
                        block.id(), fallthroughTarget, falseKind);
            } else {
                edgeSeq = addEdge(edges, successors, predecessors, edgeSeq,
                        block.id(), fallthroughTarget, fallthroughKind);
            }
        }

        Set<String> reachable = computeReachable(ENTRY_ID, successors);
        List<ControlFlowGraph.Edge> backEdges = detectBackEdges(ENTRY_ID, edges, successors);

        List<ControlFlowGraph.BlockNode> nodes = new ArrayList<>(tacBlocks.size() + 2);
        nodes.add(new ControlFlowGraph.BlockNode(
                ENTRY_ID, true, false, -1, -1, 0,
                reachable.contains(ENTRY_ID),
                predecessors.get(ENTRY_ID),
                successors.get(ENTRY_ID)));

        for (TacBasicBlock block : tacBlocks) {
            int start = block.instructions().isEmpty() ? -1 : block.instructions().get(0).index();
            int end = block.instructions().isEmpty()
                    ? -1
                    : block.instructions().get(block.instructions().size() - 1).index();
            nodes.add(new ControlFlowGraph.BlockNode(
                    block.id(),
                    false,
                    false,
                    start,
                    end,
                    block.instructions().size(),
                    reachable.contains(block.id()),
                    predecessors.get(block.id()),
                    successors.get(block.id())));
        }

        nodes.add(new ControlFlowGraph.BlockNode(
                EXIT_ID, false, true, -1, -1, 0,
                reachable.contains(EXIT_ID),
                predecessors.get(EXIT_ID),
                successors.get(EXIT_ID)));

        ControlFlowGraph cfg = new ControlFlowGraph(
                program.sourceName(),
                ENTRY_ID,
                EXIT_ID,
                nodes,
                edges,
                reachable,
                backEdges,
                UNSUPPORTED_JAVA_CONTROL_FLOW);
        cfg.validate();
        return cfg;
    }

    private static void initNodeMaps(
            List<TacBasicBlock> blocks,
            Map<String, List<String>> successors,
            Map<String, List<String>> predecessors) {
        successors.put(ENTRY_ID, new ArrayList<>());
        predecessors.put(ENTRY_ID, new ArrayList<>());
        successors.put(EXIT_ID, new ArrayList<>());
        predecessors.put(EXIT_ID, new ArrayList<>());
        for (TacBasicBlock b : blocks) {
            successors.put(b.id(), new ArrayList<>());
            predecessors.put(b.id(), new ArrayList<>());
        }
    }

    private static int addEdge(
            List<ControlFlowGraph.Edge> edges,
            Map<String, List<String>> successors,
            Map<String, List<String>> predecessors,
            int seq,
            String src,
            String dst,
            ControlFlowGraph.EdgeKind kind) {
        edges.add(new ControlFlowGraph.Edge("cfg_" + seq, src, dst, kind));
        successors.get(src).add(dst);
        predecessors.get(dst).add(src);
        return seq + 1;
    }

    private static boolean isBackward(int srcIndex, Integer targetIndex) {
        return targetIndex != null && targetIndex <= srcIndex;
    }

    private static Set<String> computeReachable(String entryId, Map<String, List<String>> successors) {
        Set<String> visited = new LinkedHashSet<>();
        Queue<String> queue = new ArrayDeque<>();
        visited.add(entryId);
        queue.add(entryId);
        while (!queue.isEmpty()) {
            String cur = queue.poll();
            for (String next : successors.getOrDefault(cur, List.of())) {
                if (visited.add(next)) {
                    queue.add(next);
                }
            }
        }
        return visited;
    }

    private static List<ControlFlowGraph.Edge> detectBackEdges(
            String entryId,
            List<ControlFlowGraph.Edge> edges,
            Map<String, List<String>> successors) {
        // Iterative DFS to avoid recursion overflow on large block graphs
        Set<String> visited = new LinkedHashSet<>();
        Set<String> onStack = new LinkedHashSet<>();
        List<String> dfsStack = new ArrayList<>();
        Map<String, Integer> nextChildIdx = new HashMap<>();
        Set<String> backEdgePairs = new LinkedHashSet<>();

        visited.add(entryId);
        onStack.add(entryId);
        dfsStack.add(entryId);
        nextChildIdx.put(entryId, 0);

        while (!dfsStack.isEmpty()) {
            String cur = dfsStack.get(dfsStack.size() - 1);
            List<String> children = successors.getOrDefault(cur, List.of());
            int idx = nextChildIdx.getOrDefault(cur, 0);
            if (idx < children.size()) {
                nextChildIdx.put(cur, idx + 1);
                String child = children.get(idx);
                if (!visited.contains(child)) {
                    visited.add(child);
                    onStack.add(child);
                    dfsStack.add(child);
                    nextChildIdx.put(child, 0);
                } else if (onStack.contains(child)) {
                    backEdgePairs.add(cur + "->" + child);
                }
            } else {
                onStack.remove(cur);
                dfsStack.remove(dfsStack.size() - 1);
            }
        }

        List<ControlFlowGraph.Edge> result = new ArrayList<>();
        for (ControlFlowGraph.Edge edge : edges) {
            if (edge.kind() == ControlFlowGraph.EdgeKind.BACK_EDGE
                    || backEdgePairs.contains(edge.sourceBlockId() + "->" + edge.targetBlockId())) {
                result.add(edge);
            }
        }
        return result;
    }
}
