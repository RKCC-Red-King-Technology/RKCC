package rkcc.compiler.graph;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Queue;
import java.util.Set;
import rkcc.compiler.ir.TacProgram;

/**
 * Builds {@link CallGraph} representations. For the current script-like Java subset (no method
 * declarations or call sites in {@code Parser}/{@code AstNode}), explicitly reports that executable
 * call-graph extraction is blocked by missing language features.
 */
public final class CallGraphBuilder {

    public static final String MISSING_METHODS_REASON =
            "Call graph extraction is unavailable: Java method declarations and method calls are not supported by Parser/AST";

    /**
     * Explicit specification for future or synthetic method call-graph construction.
     */
    public record MethodCallSpec(
            String id,
            String name,
            String signature,
            boolean entry,
            List<String> calledMethodIds) {
        public MethodCallSpec {
            Objects.requireNonNull(id, "id must not be null");
            Objects.requireNonNull(name, "name must not be null");
            Objects.requireNonNull(signature, "signature must not be null");
            calledMethodIds = List.copyOf(Objects.requireNonNull(calledMethodIds, "calledMethodIds must not be null"));
        }
    }

    public CallGraph buildForProgram(TacProgram program) {
        Objects.requireNonNull(program, "program must not be null");
        return new CallGraph(
                program.sourceName(),
                false,
                Optional.of(MISSING_METHODS_REASON),
                Optional.empty(),
                List.of(),
                List.of(),
                Set.of());
    }

    /**
     * Constructs and validates a {@link CallGraph} from structured method call descriptors
     * (supporting direct calls, multiple call sites, recursion, entry points, and reachability).
     */
    public CallGraph fromMethodSpecs(String sourceName, List<MethodCallSpec> specs) {
        Objects.requireNonNull(specs, "specs must not be null");
        List<CallGraph.MethodNode> methods = new ArrayList<>(specs.size());
        String entryId = null;
        for (MethodCallSpec spec : specs) {
            methods.add(new CallGraph.MethodNode(spec.id(), spec.name(), spec.signature(), spec.entry()));
            if (spec.entry() && entryId == null) {
                entryId = spec.id();
            }
        }

        Map<String, List<String>> adjacency = new HashMap<>();
        List<CallGraph.CallEdge> edges = new ArrayList<>();
        int edgeSeq = 0;

        for (MethodCallSpec spec : specs) {
            Map<String, Integer> callSiteCounts = new LinkedHashMap<>();
            for (String callee : spec.calledMethodIds()) {
                callSiteCounts.merge(callee, 1, Integer::sum);
            }
            for (Map.Entry<String, Integer> entry : callSiteCounts.entrySet()) {
                String callee = entry.getKey();
                CallGraph.CallKind kind = spec.id().equals(callee)
                        ? CallGraph.CallKind.RECURSIVE
                        : CallGraph.CallKind.DIRECT;
                edges.add(new CallGraph.CallEdge(
                        "call_" + (edgeSeq++),
                        spec.id(),
                        callee,
                        kind,
                        entry.getValue()));
                adjacency.computeIfAbsent(spec.id(), k -> new ArrayList<>()).add(callee);
            }
        }

        Set<String> reachable = new LinkedHashSet<>();
        if (entryId != null) {
            Queue<String> queue = new ArrayDeque<>();
            reachable.add(entryId);
            queue.add(entryId);
            while (!queue.isEmpty()) {
                String cur = queue.poll();
                for (String next : adjacency.getOrDefault(cur, List.of())) {
                    if (reachable.add(next)) {
                        queue.add(next);
                    }
                }
            }
        }

        CallGraph graph = new CallGraph(
                sourceName,
                true,
                Optional.empty(),
                Optional.ofNullable(entryId),
                methods,
                edges,
                reachable);
        graph.validate();
        return graph;
    }
}
