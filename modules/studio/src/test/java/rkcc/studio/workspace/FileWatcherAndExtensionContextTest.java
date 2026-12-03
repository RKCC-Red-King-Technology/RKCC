package rkcc.studio.workspace;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import rkcc.studio.commands.CommandRegistry;
import rkcc.studio.editor.DocumentManager;
import rkcc.studio.editor.DocumentModel;
import rkcc.studio.editor.LanguageMode;
import rkcc.studio.editor.LineEnding;
import rkcc.studio.extensions.StudioExtensionContext;
import rkcc.studio.settings.RecentProjectsStore;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class FileWatcherAndExtensionContextTest {

    @Test
    void fileWatcherDetectsExternalCreationAndModification(@TempDir Path tempDir) throws Exception {
        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<FileWatcherService.WatchBatch> observed = new AtomicReference<>();

        try (FileWatcherService watcher = new FileWatcherService(50L, batch -> {
            observed.set(batch);
            latch.countDown();
        })) {
            watcher.watchDirectory(tempDir);
            Path created = Files.writeString(tempDir.resolve("Hello.java"), "class Hello {}");
            assertTrue(latch.await(5, TimeUnit.SECONDS), "Expected file watcher batch event");
            assertTrue(observed.get().affectedDirectories().contains(tempDir.toAbsolutePath().normalize()));
            assertTrue(
                observed.get().structuralChanges().contains(created.toAbsolutePath().normalize())
                    || observed.get().modifiedFiles().contains(created.toAbsolutePath().normalize())
            );
        }
    }

    @Test
    void documentManagerRebasesNestedDocumentsAndReloadsFromDisk(@TempDir Path tempDir) throws Exception {
        Path folder = Files.createDirectory(tempDir.resolve("pkg"));
        Path file = Files.writeString(folder.resolve("Demo.java"), "v1");

        WorkspaceService workspaceService = new WorkspaceService(new RecentProjectsStore(tempDir.resolve("recent.tsv"), 10));
        DocumentManager docs = new DocumentManager(workspaceService);
        DocumentModel doc = docs.openFile(file);

        Path renamedFolder = tempDir.resolve("pkg_renamed");
        Files.move(folder, renamedFolder);
        docs.rebaseOpenDocuments(folder, renamedFolder);

        Path expectedRebased = renamedFolder.resolve("Demo.java").toAbsolutePath().normalize();
        assertEquals(expectedRebased, doc.filePath());
        assertTrue(docs.findByPath(expectedRebased).isPresent());

        doc.reloadFromDisk("v2", LineEnding.LF);
        assertFalse(doc.isDirty());
        assertEquals("v2", doc.currentText());
    }

    @Test
    void extensionContextExposesScopedReadOnlyWorkspaceState(@TempDir Path tempDir) throws Exception {
        WorkspaceService workspaceService = new WorkspaceService(new RecentProjectsStore(tempDir.resolve("recent.tsv"), 10));
        WorkspaceManager workspaceManager = new WorkspaceManager(workspaceService);
        DocumentManager docManager = new DocumentManager(workspaceService);
        CommandRegistry commands = new CommandRegistry();

        StudioExtensionContext context = new StudioExtensionContext(workspaceManager, docManager, commands);
        Path root = Files.createDirectory(tempDir.resolve("repo"));
        workspaceManager.openFolder(root);
        context.registerFileTypeAssociation("rkcc", LanguageMode.JAVA);

        assertEquals(List.of(root.toAbsolutePath().normalize()), context.currentWorkspace().rootFolders());
        assertEquals(LanguageMode.JAVA, context.resolveCustomFileAssociation("rkcc").orElseThrow());
    }
}
