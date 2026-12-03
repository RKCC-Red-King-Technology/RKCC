package rkcc.studio.workspace;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import rkcc.studio.settings.RecentProjectsStore;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class WorkspaceManagerTest {

    @Test
    void supportsSingleAndMultiRootWorkspaceLifecycleWithoutDeletingDiskFiles(@TempDir Path tempDir) throws Exception {
        Path rootA = Files.createDirectory(tempDir.resolve("alpha-project"));
        Path rootB = Files.createDirectory(tempDir.resolve("beta-project"));
        Path nestedFile = Files.writeString(Files.createDirectory(rootB.resolve("src")).resolve("Main.java"), "class Main {}");

        WorkspaceService service = new WorkspaceService(new RecentProjectsStore(tempDir.resolve("recent.tsv"), 10));
        WorkspaceManager manager = new WorkspaceManager(service);
        AtomicInteger notifications = new AtomicInteger();
        manager.addWorkspaceListener(w -> notifications.incrementAndGet());

        WorkspaceModel single = manager.openFolder(rootA);
        assertEquals("alpha-project", single.displayName());
        assertEquals(List.of(rootA.toAbsolutePath().normalize()), single.rootFolders());
        assertEquals(1, notifications.get());

        WorkspaceModel multi = manager.addFolder(rootB);
        assertEquals("alpha-project (+1)", multi.displayName());
        assertEquals(2, multi.rootFolders().size());
        assertEquals("beta-project/src/Main.java", multi.relativePathDisplay(nestedFile));
        assertTrue(multi.resolveContainingRoot(nestedFile).isPresent());

        // Duplicate folder should be a no-op
        manager.addFolder(rootB);
        assertEquals(2, manager.currentWorkspace().rootFolders().size());

        // Remove folder without deleting files on disk
        WorkspaceModel reduced = manager.removeFolder(rootB);
        assertEquals(1, reduced.rootFolders().size());
        assertTrue(Files.isRegularFile(nestedFile));

        manager.closeWorkspace();
        assertTrue(manager.currentWorkspace().isEmpty());
        assertTrue(Files.exists(rootA));
    }

    @Test
    void openFoldersReplacesWorkspaceAndHandlesMissingFoldersSafely(@TempDir Path tempDir) throws Exception {
        Path rootA = Files.createDirectory(tempDir.resolve("first"));
        Path missing = tempDir.resolve("does-not-exist");

        WorkspaceService service = new WorkspaceService(new RecentProjectsStore(tempDir.resolve("recent.tsv"), 10));
        WorkspaceManager manager = new WorkspaceManager(service);

        WorkspaceModel loaded = manager.openFolders(List.of(rootA, missing));
        assertEquals(List.of(rootA.toAbsolutePath().normalize()), loaded.rootFolders());

        WorkspaceModel empty = manager.openFolders(List.of(missing));
        assertTrue(empty.isEmpty());
    }
}
