package rkcc.studio.workspace;

import java.nio.file.Path;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Immutable snapshot of the active single-root or multi-root workspace.
 */
public record WorkspaceModel(List<Path> rootFolders) {

    public WorkspaceModel {
        Objects.requireNonNull(rootFolders, "rootFolders must not be null");
        rootFolders = rootFolders.stream()
            .map(p -> p.toAbsolutePath().normalize())
            .distinct()
            .toList();
    }

    public static WorkspaceModel empty() {
        return new WorkspaceModel(List.of());
    }

    public boolean isEmpty() {
        return rootFolders.isEmpty();
    }

    public Optional<Path> primaryRoot() {
        return rootFolders.isEmpty() ? Optional.empty() : Optional.of(rootFolders.get(0));
    }

    public String displayName() {
        if (rootFolders.isEmpty()) {
            return "";
        }
        String first = folderName(rootFolders.get(0));
        return rootFolders.size() == 1
            ? first
            : first + " (+" + (rootFolders.size() - 1) + ")";
    }

    public Optional<Path> resolveContainingRoot(Path target) {
        if (target == null) {
            return Optional.empty();
        }
        Path normalized = target.toAbsolutePath().normalize();
        Path bestMatch = null;
        for (Path root : rootFolders) {
            if (normalized.startsWith(root)) {
                if (bestMatch == null || root.getNameCount() > bestMatch.getNameCount()) {
                    bestMatch = root;
                }
            }
        }
        return Optional.ofNullable(bestMatch);
    }

    public String relativePathDisplay(Path target) {
        if (target == null) {
            return "";
        }
        Path normalized = target.toAbsolutePath().normalize();
        Optional<Path> root = resolveContainingRoot(normalized);
        if (root.isEmpty()) {
            return normalized.toString();
        }
        Path r = root.get();
        Path rel = r.relativize(normalized);
        String relStr = rel.toString().replace('\\', '/');
        if (rootFolders.size() > 1) {
            return relStr.isEmpty() ? folderName(r) : folderName(r) + "/" + relStr;
        }
        return relStr.isEmpty() ? folderName(r) : relStr;
    }

    public static String folderName(Path folder) {
        Path name = folder.getFileName();
        return name != null ? name.toString() : folder.toString();
    }
}
