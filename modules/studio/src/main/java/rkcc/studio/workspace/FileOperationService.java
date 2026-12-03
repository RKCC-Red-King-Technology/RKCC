package rkcc.studio.workspace;

import java.awt.Desktop;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Objects;

/**
 * Safe Java NIO filesystem mutations with name validation, recursion guards,
 * Recycle Bin preference, and explicit conflict checks.
 */
public final class FileOperationService {

    public enum DeletionOutcome {
        MOVED_TO_TRASH,
        PERMANENTLY_DELETED
    }

    public Path createFile(Path parentDir, String fileName) throws IOException {
        Objects.requireNonNull(parentDir, "parentDir must not be null");
        FileSystemService.validateItemName(fileName);
        Path dir = parentDir.toAbsolutePath().normalize();
        if (!Files.isDirectory(dir)) {
            throw new IOException("Target parent is not a directory: " + dir);
        }
        Path target = dir.resolve(fileName.trim());
        if (Files.exists(target)) {
            throw new IOException("An item named '" + fileName.trim() + "' already exists.");
        }
        return Files.writeString(target, "", StandardCharsets.UTF_8);
    }

    public Path createFolder(Path parentDir, String folderName) throws IOException {
        Objects.requireNonNull(parentDir, "parentDir must not be null");
        FileSystemService.validateItemName(folderName);
        Path dir = parentDir.toAbsolutePath().normalize();
        if (!Files.isDirectory(dir)) {
            throw new IOException("Target parent is not a directory: " + dir);
        }
        Path target = dir.resolve(folderName.trim());
        if (Files.exists(target)) {
            throw new IOException("An item named '" + folderName.trim() + "' already exists.");
        }
        return Files.createDirectory(target);
    }

    public Path rename(Path source, String newName) throws IOException {
        Objects.requireNonNull(source, "source must not be null");
        FileSystemService.validateItemName(newName);
        Path normalized = source.toAbsolutePath().normalize();
        if (!Files.exists(normalized)) {
            throw new IOException("Source path does not exist: " + normalized);
        }
        Path parent = normalized.getParent();
        if (parent == null) {
            throw new IOException("Cannot rename root path: " + normalized);
        }
        Path target = parent.resolve(newName.trim());
        if (target.equals(normalized)) {
            return normalized;
        }
        if (Files.exists(target)) {
            throw new IOException("An item named '" + newName.trim() + "' already exists.");
        }
        return Files.move(normalized, target);
    }

    public Path duplicateFile(Path sourceFile) throws IOException {
        Objects.requireNonNull(sourceFile, "sourceFile must not be null");
        Path normalized = sourceFile.toAbsolutePath().normalize();
        if (!Files.isRegularFile(normalized)) {
            throw new IOException("Only files can be duplicated directly: " + normalized);
        }
        Path parent = normalized.getParent();
        String name = normalized.getFileName().toString();
        int dot = name.lastIndexOf('.');
        String stem = dot > 0 ? name.substring(0, dot) : name;
        String ext = dot > 0 ? name.substring(dot) : "";

        Path candidate = parent.resolve(stem + " copy" + ext);
        int index = 2;
        while (Files.exists(candidate)) {
            candidate = parent.resolve(stem + " copy " + index++ + ext);
        }
        return Files.copy(normalized, candidate);
    }

    public Path copyToDirectory(Path source, Path targetDir, boolean overwrite) throws IOException {
        Objects.requireNonNull(source, "source must not be null");
        Objects.requireNonNull(targetDir, "targetDir must not be null");
        Path normSource = source.toAbsolutePath().normalize();
        Path normDir = targetDir.toAbsolutePath().normalize();
        if (!Files.exists(normSource)) {
            throw new IOException("Source does not exist: " + normSource);
        }
        if (!Files.isDirectory(normDir)) {
            throw new IOException("Destination is not a directory: " + normDir);
        }
        if (Files.isDirectory(normSource) && FileSystemService.isSameOrDescendant(normSource, normDir)) {
            throw new IOException("Cannot copy a folder into itself or a subfolder.");
        }

        Path destination = normDir.resolve(normSource.getFileName());
        if (destination.equals(normSource)) {
            destination = uniqueCopyTarget(normDir, normSource.getFileName().toString(), Files.isDirectory(normSource));
        } else if (Files.exists(destination) && !overwrite) {
            throw new IOException("Target already exists: " + destination.getFileName());
        }

        if (Files.isDirectory(normSource)) {
            copyDirectoryRecursive(normSource, destination, overwrite);
        } else {
            if (overwrite) {
                Files.copy(normSource, destination, StandardCopyOption.REPLACE_EXISTING);
            } else {
                Files.copy(normSource, destination);
            }
        }
        return destination;
    }

    public Path moveToDirectory(Path source, Path targetDir, boolean overwrite) throws IOException {
        Objects.requireNonNull(source, "source must not be null");
        Objects.requireNonNull(targetDir, "targetDir must not be null");
        Path normSource = source.toAbsolutePath().normalize();
        Path normDir = targetDir.toAbsolutePath().normalize();
        if (!Files.exists(normSource)) {
            throw new IOException("Source does not exist: " + normSource);
        }
        if (!Files.isDirectory(normDir)) {
            throw new IOException("Destination is not a directory: " + normDir);
        }
        if (Files.isDirectory(normSource) && FileSystemService.isSameOrDescendant(normSource, normDir)) {
            throw new IOException("Cannot move a folder into itself or a subfolder.");
        }

        Path destination = normDir.resolve(normSource.getFileName());
        if (destination.equals(normSource)) {
            return normSource;
        }
        if (Files.exists(destination)) {
            if (!overwrite) {
                throw new IOException("Target already exists: " + destination.getFileName());
            }
            if (Files.isDirectory(destination)) {
                deletePermanently(destination);
            }
            return Files.move(normSource, destination, StandardCopyOption.REPLACE_EXISTING);
        }
        return Files.move(normSource, destination);
    }

    public boolean supportsRecycleBin() {
        return Desktop.isDesktopSupported()
            && Desktop.getDesktop().isSupported(Desktop.Action.MOVE_TO_TRASH);
    }

    public DeletionOutcome delete(Path target, boolean allowPermanentFallback) throws IOException {
        Objects.requireNonNull(target, "target must not be null");
        Path normalized = target.toAbsolutePath().normalize();
        if (!Files.exists(normalized)) {
            throw new IOException("Target does not exist: " + normalized);
        }
        if (supportsRecycleBin()) {
            boolean moved = Desktop.getDesktop().moveToTrash(normalized.toFile());
            if (moved) {
                return DeletionOutcome.MOVED_TO_TRASH;
            }
        }
        if (!allowPermanentFallback) {
            throw new IOException("Recycle Bin unavailable; permanent deletion confirmation required.");
        }
        deletePermanently(normalized);
        return DeletionOutcome.PERMANENTLY_DELETED;
    }

    public void deletePermanently(Path target) throws IOException {
        Path normalized = target.toAbsolutePath().normalize();
        if (!Files.exists(normalized)) {
            return;
        }
        if (!Files.isDirectory(normalized) || Files.isSymbolicLink(normalized)) {
            Files.deleteIfExists(normalized);
            return;
        }
        Files.walkFileTree(normalized, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                Files.deleteIfExists(file);
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult postVisitDirectory(Path dir, IOException exc) throws IOException {
                if (exc != null) {
                    throw exc;
                }
                Files.deleteIfExists(dir);
                return FileVisitResult.CONTINUE;
            }
        });
    }

    private static void copyDirectoryRecursive(Path sourceDir, Path targetDir, boolean overwrite) throws IOException {
        Files.walkFileTree(sourceDir, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) throws IOException {
                Path rel = sourceDir.relativize(dir);
                Path dest = targetDir.resolve(rel);
                if (!Files.exists(dest)) {
                    Files.createDirectories(dest);
                }
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                Path rel = sourceDir.relativize(file);
                Path dest = targetDir.resolve(rel);
                if (overwrite) {
                    Files.copy(file, dest, StandardCopyOption.REPLACE_EXISTING);
                } else {
                    Files.copy(file, dest);
                }
                return FileVisitResult.CONTINUE;
            }
        });
    }

    private static Path uniqueCopyTarget(Path dir, String name, boolean isDirectory) {
        String stem = name;
        String ext = "";
        if (!isDirectory) {
            int dot = name.lastIndexOf('.');
            if (dot > 0) {
                stem = name.substring(0, dot);
                ext = name.substring(dot);
            }
        }
        Path candidate = dir.resolve(stem + " copy" + ext);
        int idx = 2;
        while (Files.exists(candidate)) {
            candidate = dir.resolve(stem + " copy " + idx++ + ext);
        }
        return candidate;
    }
}
