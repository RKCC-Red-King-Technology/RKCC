package rkcc.studio.extensions;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Serializes mutating extension storage transactions, isolates work in per-transaction staging
 * directories, preserves rollback backups on existing destinations, and sweeps abandoned temporary
 * staging folders on startup.
 */
public final class ExtensionTransactionManager {

    private final ExtensionStoragePaths storagePaths;
    private final ReentrantLock operationLock = new ReentrantLock();

    public ExtensionTransactionManager(ExtensionStoragePaths storagePaths) {
        this.storagePaths = Objects.requireNonNull(storagePaths, "storagePaths must not be null");
    }

    public <T> T executeSerialized(TransactionWork<T> work) throws ExtensionOperationException {
        Objects.requireNonNull(work, "work must not be null");
        if (!operationLock.tryLock()) {
            throw new ExtensionOperationException(
                ExtensionOperationException.Reason.CONCURRENT_OPERATION,
                "Another extension installation or lifecycle operation is already in progress."
            );
        }
        try {
            storagePaths.ensureDirectoriesExist();
            return work.run();
        } catch (IOException ex) {
            throw new ExtensionOperationException(
                ExtensionOperationException.Reason.IO_FAILURE,
                "Unable to initialize RKCC Studio extension storage: " + ex.getMessage(),
                ex
            );
        } finally {
            operationLock.unlock();
        }
    }

    public Path createStagingDirectory(String tag) throws IOException {
        storagePaths.ensureDirectoriesExist();
        String safeTag = tag == null ? "tx" : tag.replaceAll("[^A-Za-z0-9._-]", "_");
        Path staging = storagePaths.tempDirectory()
            .resolve("stage-" + safeTag + "-" + UUID.randomUUID());
        return Files.createDirectories(staging);
    }

    /**
     * Atomically promotes staging contents into destinationDirectory while preserving any pre-existing
     * destination inside a rollback backup directory until commit succeeds.
     */
    public Path promoteWithBackup(Path stagingDir, Path destinationDir) throws IOException {
        Objects.requireNonNull(stagingDir, "stagingDir must not be null");
        Objects.requireNonNull(destinationDir, "destinationDir must not be null");
        Path parent = destinationDir.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }

        Path backupDir = null;
        if (Files.exists(destinationDir, LinkOption.NOFOLLOW_LINKS)) {
            backupDir = storagePaths.tempDirectory().resolve("backup-" + UUID.randomUUID());
            moveOrCopyReplace(destinationDir, backupDir);
        }
        try {
            moveOrCopyReplace(stagingDir, destinationDir);
            return backupDir;
        } catch (IOException | RuntimeException ex) {
            // Best-effort rollback of partial destination before rethrowing
            deleteTreeQuietly(destinationDir);
            if (backupDir != null && Files.exists(backupDir, LinkOption.NOFOLLOW_LINKS)) {
                try {
                    moveOrCopyReplace(backupDir, destinationDir);
                } catch (IOException ignored) {
                    // Caller logs transaction failure
                }
            }
            throw ex;
        }
    }

    public void rollbackPromotion(Path destinationDir, Path backupDir) {
        deleteTreeQuietly(destinationDir);
        if (backupDir != null && Files.exists(backupDir, LinkOption.NOFOLLOW_LINKS)) {
            try {
                Path parent = destinationDir.getParent();
                if (parent != null) {
                    Files.createDirectories(parent);
                }
                moveOrCopyReplace(backupDir, destinationDir);
            } catch (IOException ignored) {
                // Preserved in temp backup if filesystem denied move
            }
        }
    }

    public void commitCleanup(Path stagingDir, Path backupDir) {
        deleteTreeQuietly(stagingDir);
        deleteTreeQuietly(backupDir);
    }

    /**
     * Sweeps abandoned staging and backup directories from temp/ after an unexpected crash or
     * hard process termination during an earlier transaction.
     */
    public int recoverAbandonedTransactions() {
        Path tempRoot = storagePaths.tempDirectory();
        if (!Files.isDirectory(tempRoot, LinkOption.NOFOLLOW_LINKS)) {
            return 0;
        }
        int cleaned = 0;
        try (var stream = Files.list(tempRoot)) {
            List<Path> children = stream.toList();
            for (Path child : children) {
                String name = child.getFileName().toString();
                if (name.startsWith("stage-") || name.startsWith("backup-") || name.startsWith("uninstall-")) {
                    if (deleteTreeQuietly(child)) {
                        cleaned++;
                    }
                }
            }
        } catch (IOException ignored) {
            return cleaned;
        }
        return cleaned;
    }

    public static boolean deleteTreeQuietly(Path target) {
        if (target == null || !Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
            return true;
        }
        try (var walk = Files.walk(target)) {
            List<Path> paths = walk.sorted(Comparator.reverseOrder()).toList();
            for (Path p : paths) {
                Files.deleteIfExists(p);
            }
            return true;
        } catch (IOException ex) {
            return false;
        }
    }

    private static void moveOrCopyReplace(Path source, Path destination) throws IOException {
        try {
            Files.move(source, destination, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException ex) {
            // Cross-filesystem or Windows file-lock fallback via copy + cleanup
            copyDirectoryTree(source, destination);
            deleteTreeQuietly(source);
        }
    }

    private static void copyDirectoryTree(Path source, Path destination) throws IOException {
        try (var stream = Files.walk(source)) {
            for (Path src : stream.toList()) {
                Path rel = source.relativize(src);
                Path dst = destination.resolve(rel.toString());
                if (Files.isDirectory(src, LinkOption.NOFOLLOW_LINKS)) {
                    Files.createDirectories(dst);
                } else {
                    if (dst.getParent() != null) {
                        Files.createDirectories(dst.getParent());
                    }
                    Files.copy(src, dst, StandardCopyOption.REPLACE_EXISTING);
                }
            }
        }
    }

    @FunctionalInterface
    public interface TransactionWork<T> {
        T run() throws ExtensionOperationException;
    }
}
