package rkcc.compiler.graph;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import rkcc.compiler.ir.TacBasicBlock;
import rkcc.compiler.ir.TacFormatter;
import rkcc.compiler.ir.TacInstruction;
import rkcc.compiler.ir.TacOperand;
import rkcc.compiler.ir.TacProgram;

/**
 * Builds an instruction-level {@link DependencyGraph} ({@code RAW}, {@code WAR}, {@code WAW})
 * from a {@link TacProgram} using reaching-definition tracking in {@code O(N)} time for
 * straight-line programs and iterative dataflow for multi-block programs.
 */
public final class DependencyGraphBuilder {

    private final TacFormatter formatter = new TacFormatter();

    public DependencyGraph build(TacProgram program) {
        return build(program, null);
    }

    public DependencyGraph build(TacProgram program, ControlFlowGraph cfg) {
        Objects.requireNonNull(program, "program must not be null");
        List<TacInstruction> insns = program.instructions();
        List<DependencyGraph.Node> nodes = new ArrayList<>(insns.size());

        for (TacInstruction insn : insns) {
            Optional<String> def = insn.destination().flatMap(TacOperand::storageKey);
            Set<String> uniqueUses = new LinkedHashSet<>();
            for (TacOperand op : insn.operands()) {
                op.storageKey().ifPresent(uniqueUses::add);
            }
            nodes.add(new DependencyGraph.Node(
                    nodeId(insn.index()),
                    insn.index(),
                    insn.metadata().basicBlockId(),
                    insn.opcode(),
                    formatter.formatInstruction(insn),
                    def,
                    List.copyOf(uniqueUses)));
        }

        List<DependencyGraph.Edge> edges = program.basicBlocks().size() <= 1
                ? buildSingleBlockEdges(nodes)
                : buildMultiBlockEdges(program, nodes, cfg != null ? cfg : new ControlFlowGraphBuilder().build(program));

        DependencyGraph graph = new DependencyGraph(program.sourceName(), nodes, edges);
        graph.validateAgainst(program);
        return graph;
    }

    private List<DependencyGraph.Edge> buildSingleBlockEdges(List<DependencyGraph.Node> nodes) {
        List<DependencyGraph.Edge> edges = new ArrayList<>();
        Map<String, Integer> lastDef = new HashMap<>();
        Map<String, List<Integer>> readersSinceDef = new HashMap<>();
        int edgeSeq = 0;

        for (DependencyGraph.Node node : nodes) {
            int curIdx = node.instructionIndex();
            String curId = node.id();

            // 1. Reads: link to current reaching definition (RAW)
            for (String sym : node.uses()) {
                Integer defIdx = lastDef.get(sym);
                if (defIdx != null) {
                    edges.add(new DependencyGraph.Edge(
                            "dep_" + (edgeSeq++),
                            nodeId(defIdx),
                            curId,
                            DependencyKind.RAW,
                            displaySymbol(sym),
                            false));
                }
                readersSinceDef.computeIfAbsent(sym, k -> new ArrayList<>()).add(curIdx);
            }

            // 2. Write: link prior readers (WAR) and prior writer (WAW)
            if (node.defines().isPresent()) {
                String defSym = node.defines().get();
                List<Integer> priorReaders = readersSinceDef.remove(defSym);
                if (priorReaders != null) {
                    for (int readerIdx : priorReaders) {
                        if (readerIdx != curIdx) {
                            edges.add(new DependencyGraph.Edge(
                                    "dep_" + (edgeSeq++),
                                    nodeId(readerIdx),
                                    curId,
                                    DependencyKind.WAR,
                                    displaySymbol(defSym),
                                    false));
                        }
                    }
                }
                Integer prevDefIdx = lastDef.put(defSym, curIdx);
                if (prevDefIdx != null) {
                    edges.add(new DependencyGraph.Edge(
                            "dep_" + (edgeSeq++),
                            nodeId(prevDefIdx),
                            curId,
                            DependencyKind.WAW,
                            displaySymbol(defSym),
                            false));
                }
            }
        }
        return edges;
    }

    private List<DependencyGraph.Edge> buildMultiBlockEdges(
            TacProgram program,
            List<DependencyGraph.Node> nodes,
            ControlFlowGraph cfg) {
        Map<String, List<String>> predecessorsByBlock = new HashMap<>();
        for (ControlFlowGraph.BlockNode blockNode : cfg.blocks()) {
            predecessorsByBlock.put(blockNode.id(), blockNode.predecessors());
        }

        // Compute reaching definitions (IN/OUT maps: symbol -> set of defining instruction indices)
        Map<String, Map<String, Set<Integer>>> inDefs = new HashMap<>();
        Map<String, Map<String, Set<Integer>>> outDefs = new HashMap<>();
        for (TacBasicBlock block : program.basicBlocks()) {
            inDefs.put(block.id(), new HashMap<>());
            outDefs.put(block.id(), new HashMap<>());
        }

        boolean changed = true;
        while (changed) {
            changed = false;
            for (TacBasicBlock block : program.basicBlocks()) {
                Map<String, Set<Integer>> newIn = new HashMap<>();
                for (String predId : predecessorsByBlock.getOrDefault(block.id(), List.of())) {
                    Map<String, Set<Integer>> predOut = outDefs.get(predId);
                    if (predOut == null) continue;
                    for (Map.Entry<String, Set<Integer>> entry : predOut.entrySet()) {
                        newIn.computeIfAbsent(entry.getKey(), k -> new LinkedHashSet<>())
                                .addAll(entry.getValue());
                    }
                }
                Map<String, Set<Integer>> newOut = copyDefMap(newIn);
                for (TacInstruction insn : block.instructions()) {
                    DependencyGraph.Node node = nodes.get(insn.index());
                    if (node.defines().isPresent()) {
                        Set<Integer> killGen = new LinkedHashSet<>();
                        killGen.add(node.instructionIndex());
                        newOut.put(node.defines().get(), killGen);
                    }
                }
                if (!newIn.equals(inDefs.get(block.id())) || !newOut.equals(outDefs.get(block.id()))) {
                    inDefs.put(block.id(), newIn);
                    outDefs.put(block.id(), newOut);
                    changed = true;
                }
            }
        }

        // Emit deterministic RAW/WAR/WAW edges per block using IN reaching definitions
        List<DependencyGraph.Edge> edges = new ArrayList<>();
        int edgeSeq = 0;

        for (TacBasicBlock block : program.basicBlocks()) {
            Map<String, Set<Integer>> activeDefs = copyDefMap(inDefs.get(block.id()));
            Map<String, Set<Integer>> readersSinceDef = new HashMap<>();

            for (TacInstruction insn : block.instructions()) {
                DependencyGraph.Node node = nodes.get(insn.index());
                int curIdx = node.instructionIndex();

                for (String sym : node.uses()) {
                    Set<Integer> defs = activeDefs.get(sym);
                    if (defs != null) {
                        for (int defIdx : defs) {
                            boolean interBlock = !nodes.get(defIdx).blockId().equals(node.blockId());
                            edges.add(new DependencyGraph.Edge(
                                    "dep_" + (edgeSeq++),
                                    nodeId(defIdx),
                                    node.id(),
                                    DependencyKind.RAW,
                                    displaySymbol(sym),
                                    interBlock));
                        }
                    }
                    readersSinceDef.computeIfAbsent(sym, k -> new LinkedHashSet<>()).add(curIdx);
                }

                if (node.defines().isPresent()) {
                    String defSym = node.defines().get();
                    Set<Integer> readers = readersSinceDef.remove(defSym);
                    if (readers != null) {
                        for (int rIdx : readers) {
                            if (rIdx != curIdx) {
                                edges.add(new DependencyGraph.Edge(
                                        "dep_" + (edgeSeq++),
                                        nodeId(rIdx),
                                        node.id(),
                                        DependencyKind.WAR,
                                        displaySymbol(defSym),
                                        false));
                            }
                        }
                    }
                    Set<Integer> prevDefs = activeDefs.get(defSym);
                    if (prevDefs != null) {
                        for (int prevIdx : prevDefs) {
                            boolean interBlock = !nodes.get(prevIdx).blockId().equals(node.blockId());
                            edges.add(new DependencyGraph.Edge(
                                    "dep_" + (edgeSeq++),
                                    nodeId(prevIdx),
                                    node.id(),
                                    DependencyKind.WAW,
                                    displaySymbol(defSym),
                                    interBlock));
                        }
                    }
                    Set<Integer> gen = new HashSet<>();
                    gen.add(curIdx);
                    activeDefs.put(defSym, gen);
                }
            }
        }
        return edges;
    }

    private static Map<String, Set<Integer>> copyDefMap(Map<String, Set<Integer>> src) {
        Map<String, Set<Integer>> copy = new HashMap<>(src.size() * 2);
        for (Map.Entry<String, Set<Integer>> entry : src.entrySet()) {
            copy.put(entry.getKey(), new LinkedHashSet<>(entry.getValue()));
        }
        return copy;
    }

    private static String nodeId(int index) {
        return "inst_" + index;
    }

    private static String displaySymbol(String storageKey) {
        int colon = storageKey.indexOf(':');
        return colon >= 0 ? storageKey.substring(colon + 1) : storageKey;
    }
}
