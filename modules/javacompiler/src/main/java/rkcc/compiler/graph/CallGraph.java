package rkcc.compiler.graph;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Extensible Call Graph model. When compiled programs do not support Java method declarations
 * or invocations, {@link #supported()} is {@code false} and {@link #blockedReason()} explains
 * the missing frontend language feature rather than fabricating placeholder call nodes.
 */
public record CallGraph(
        String sourceName,
        boolean supported,
        Optional<String> blockedReason,
        Optional<String> entryMethodId,
        List<MethodNode> methods,
        List<CallEdge> edges,
        Set<String> reachableMethodIds) {

    public CallGraph {
        if (sourceName == null || sourceName.isBlank()) {
            sourceName = "<memory>";
        }
        blockedReason = Objects.requireNonNull(blockedReason, "blockedReason must not be null");
        entryMethodId = Objects.requireNonNull(entryMethodId, "entryMethodId must not be null");
        methods = List.copyOf(Objects.requireNonNull(methods, "methods must not be null"));
        edges = List.copyOf(Objects.requireNonNull(edges, "edges must not be null"));
        reachableMethodIds = Set.copyOf(Objects.requireNonNull(reachableMethodIds, "reachableMethodIds must not be null"));
    }

    public enum CallKind {
        DIRECT,
        RECURSIVE
    }

    public record MethodNode(String id, String name, String signature, boolean entry) {
        public MethodNode {
            if (id == null || id.isBlank()) throw new IllegalArgumentException("Method id must not be blank");
            if (name == null || name.isBlank()) throw new IllegalArgumentException("Method name must not be blank");
            Objects.requireNonNull(signature, "signature must not be null");
        }
    }

    public record CallEdge(String id, String callerId, String calleeId, CallKind kind, int callSiteCount) {
        public CallEdge {
            if (id == null || id.isBlank()) throw new IllegalArgumentException("CallEdge id must not be blank");
            Objects.requireNonNull(callerId, "callerId must not be null");
            Objects.requireNonNull(calleeId, "calleeId must not be null");
            Objects.requireNonNull(kind, "kind must not be null");
            if (callSiteCount <= 0) throw new IllegalArgumentException("callSiteCount must be > 0");
        }
    }

    public void validate() {
        Set<String> ids = new HashSet<>();
        for (MethodNode m : methods) {
            if (!ids.add(m.id())) {
                throw new IllegalStateException("Duplicate call-graph method id: " + m.id());
            }
        }
        for (CallEdge e : edges) {
            if (!ids.contains(e.callerId()) || !ids.contains(e.calleeId())) {
                throw new IllegalStateException("CallEdge references missing method: " + e);
            }
        }
    }
}
