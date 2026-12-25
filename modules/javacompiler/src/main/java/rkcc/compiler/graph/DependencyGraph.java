package rkcc.compiler.graph;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import rkcc.compiler.ir.TacOpcode;
import rkcc.compiler.ir.TacProgram;

/**
 * Immutable instruction-level data dependency graph derived from a {@link TacProgram}.
 */
public record DependencyGraph(
        String sourceName,
        List<Node> nodes,
        List<Edge> edges) {

    public DependencyGraph {
        if (sourceName == null || sourceName.isBlank()) {
            sourceName = "<memory>";
        }
        nodes = List.copyOf(Objects.requireNonNull(nodes, "nodes must not be null"));
        edges = List.copyOf(Objects.requireNonNull(edges, "edges must not be null"));
    }

    public record Node(
            String id,
            int instructionIndex,
            String blockId,
            TacOpcode opcode,
            String label,
            Optional<String> defines,
            List<String> uses) {

        public Node {
            if (id == null || id.isBlank()) {
                throw new IllegalArgumentException("Node id must not be blank");
            }
            if (instructionIndex < 0) {
                throw new IllegalArgumentException("instructionIndex must be >= 0");
            }
            Objects.requireNonNull(blockId, "blockId must not be null");
            Objects.requireNonNull(opcode, "opcode must not be null");
            Objects.requireNonNull(label, "label must not be null");
            defines = Objects.requireNonNull(defines, "defines must not be null");
            uses = List.copyOf(Objects.requireNonNull(uses, "uses must not be null"));
        }
    }

    public record Edge(
            String id,
            String sourceNodeId,
            String targetNodeId,
            DependencyKind kind,
            String symbol,
            boolean interBlock) {

        public Edge {
            if (id == null || id.isBlank()) {
                throw new IllegalArgumentException("Edge id must not be blank");
            }
            Objects.requireNonNull(sourceNodeId, "sourceNodeId must not be null");
            Objects.requireNonNull(targetNodeId, "targetNodeId must not be null");
            Objects.requireNonNull(kind, "kind must not be null");
            Objects.requireNonNull(symbol, "symbol must not be null");
        }
    }

    /**
     * Verifies that all node IDs are unique and every edge references real IR instruction nodes
     * belonging to {@code program}.
     */
    public void validateAgainst(TacProgram program) {
        Objects.requireNonNull(program, "program must not be null");
        if (nodes.size() != program.instructions().size()) {
            throw new IllegalStateException("DependencyGraph node count (" + nodes.size()
                    + ") does not match TAC instruction count (" + program.instructions().size() + ")");
        }
        Map<String, Node> byId = new HashMap<>(nodes.size() * 2);
        for (int i = 0; i < nodes.size(); i++) {
            Node node = nodes.get(i);
            if (node.instructionIndex() != i) {
                throw new IllegalStateException("Node index mismatch at " + i + ": " + node.instructionIndex());
            }
            if (byId.put(node.id(), node) != null) {
                throw new IllegalStateException("Duplicate dependency node id: " + node.id());
            }
        }
        Set<String> edgeIds = new HashSet<>(edges.size() * 2);
        for (Edge edge : edges) {
            if (!edgeIds.add(edge.id())) {
                throw new IllegalStateException("Duplicate dependency edge id: " + edge.id());
            }
            if (!byId.containsKey(edge.sourceNodeId()) || !byId.containsKey(edge.targetNodeId())) {
                throw new IllegalStateException("Dependency edge references missing node: " + edge);
            }
        }
    }
}
