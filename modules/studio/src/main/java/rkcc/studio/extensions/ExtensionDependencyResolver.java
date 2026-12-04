package rkcc.studio.extensions;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Inspects extensionDependencies, extensionPack, engines, and host activation events without
 * silently downloading dependencies or executing extension activation scripts.
 */
public final class ExtensionDependencyResolver {

    public record DependencyReport(
        List<String> requiredDependencies,
        List<String> missingDependencies,
        List<String> packMembers,
        List<String> missingPackMembers,
        List<List<String>> circularCycles,
        boolean isExtensionPack,
        boolean hostActivationBlocked,
        List<String> warnings
    ) {
        public DependencyReport {
            requiredDependencies = requiredDependencies == null ? List.of() : List.copyOf(requiredDependencies);
            missingDependencies = missingDependencies == null ? List.of() : List.copyOf(missingDependencies);
            packMembers = packMembers == null ? List.of() : List.copyOf(packMembers);
            missingPackMembers = missingPackMembers == null ? List.of() : List.copyOf(missingPackMembers);
            circularCycles = circularCycles == null ? List.of() : List.copyOf(circularCycles);
            warnings = warnings == null ? List.of() : List.copyOf(warnings);
        }
    }

    public DependencyReport analyze(
        ExtensionManifest manifest,
        Set<String> installedExtensionIds,
        Map<String, List<String>> knownDependencyGraph
    ) {
        Objects.requireNonNull(manifest, "manifest must not be null");
        Set<String> installed = installedExtensionIds == null ? Set.of() : installedExtensionIds;
        Map<String, List<String>> graph = knownDependencyGraph == null
            ? new HashMap<>() : new HashMap<>(knownDependencyGraph);

        String selfId = manifest.extensionId().toLowerCase(Locale.ROOT);
        List<String> required = manifest.extensionDependencies().stream()
            .map(s -> s.toLowerCase(Locale.ROOT))
            .distinct()
            .toList();
        graph.put(selfId, required);

        List<String> missingDeps = required.stream()
            .filter(dep -> !installed.contains(dep))
            .toList();

        List<String> packMembers = manifest.extensionPack().stream()
            .map(s -> s.toLowerCase(Locale.ROOT))
            .distinct()
            .toList();
        List<String> missingPack = packMembers.stream()
            .filter(m -> !installed.contains(m))
            .toList();

        List<List<String>> cycles = detectCyclesFrom(selfId, graph);

        List<String> warnings = new ArrayList<>();
        if (!missingDeps.isEmpty()) {
            warnings.add(
                "Missing required dependencies (not downloaded automatically): "
                    + String.join(", ", missingDeps)
            );
        }
        if (!cycles.isEmpty()) {
            warnings.add(
                "Circular extension dependency detected: "
                    + String.join(" -> ", cycles.get(0))
            );
        }
        boolean isPack = !packMembers.isEmpty();
        if (isPack) {
            warnings.add(
                "Extension pack referencing " + packMembers.size()
                    + " sibling extension(s); installing this pack does NOT install or activate its members."
            );
        }
        boolean hostBlocked = manifest.hasExecutableEntryPoint() || !manifest.activationEvents().isEmpty();
        if (hostBlocked) {
            warnings.add(
                "Host activation events and JS entry points are blocked in Milestone 06 (declarative import only)."
            );
        }

        return new DependencyReport(
            required,
            missingDeps,
            packMembers,
            missingPack,
            cycles,
            isPack,
            hostBlocked,
            warnings
        );
    }

    private static List<List<String>> detectCyclesFrom(String startId, Map<String, List<String>> graph) {
        List<List<String>> found = new ArrayList<>();
        List<String> stack = new ArrayList<>();
        Set<String> onStack = new HashSet<>();
        Set<String> visited = new HashSet<>();
        dfs(startId, graph, stack, onStack, visited, found);
        return found;
    }

    private static void dfs(
        String node,
        Map<String, List<String>> graph,
        List<String> stack,
        Set<String> onStack,
        Set<String> visited,
        List<List<String>> cycles
    ) {
        stack.add(node);
        onStack.add(node);
        for (String dep : graph.getOrDefault(node, List.of())) {
            if (onStack.contains(dep)) {
                int idx = stack.indexOf(dep);
                List<String> cycle = new ArrayList<>(stack.subList(idx, stack.size()));
                cycle.add(dep);
                cycles.add(List.copyOf(cycle));
            } else if (!visited.contains(dep)) {
                dfs(dep, graph, stack, onStack, visited, cycles);
            }
        }
        stack.remove(stack.size() - 1);
        onStack.remove(node);
        visited.add(node);
    }
}
