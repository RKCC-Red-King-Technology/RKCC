package rkcc.studio.workspace;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;

/**
 * Node descriptor for entries rendered inside the hierarchical Explorer tree.
 */
public record FileTreeModel(
    Path path,
    String displayName,
    boolean directory,
    boolean workspaceRoot,
    boolean symbolicLink,
    boolean inaccessible
) {

    public FileTreeModel {
        Objects.requireNonNull(path, "path must not be null");
        Objects.requireNonNull(displayName, "displayName must not be null");
        path = path.toAbsolutePath().normalize();
    }

    public static FileTreeModel ofPath(Path path, boolean workspaceRoot) {
        Path normalized = path.toAbsolutePath().normalize();
        String name = normalized.getFileName() != null
            ? normalized.getFileName().toString()
            : normalized.toString();
        boolean isSymlink = Files.isSymbolicLink(normalized);
        boolean isDir = Files.isDirectory(normalized);
        boolean inaccessible = !Files.isReadable(normalized);
        return new FileTreeModel(normalized, name, isDir, workspaceRoot, isSymlink, inaccessible);
    }
}
