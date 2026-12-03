package rkcc.studio.workspace;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class FileOperationAndSystemTest {

    @Test
    void sortsDirectoryChildrenFoldersFirstCaseInsensitiveAndFiltersHidden(@TempDir Path tempDir) throws Exception {
        Files.createDirectory(tempDir.resolve("zebra"));
        Files.createDirectory(tempDir.resolve("Alpha"));
        Files.createDirectory(tempDir.resolve(".hidden-dir"));
        Files.writeString(tempDir.resolve("beta.java"), "class Beta {}");
        Files.writeString(tempDir.resolve("App.java"), "class App {}");
        Files.writeString(tempDir.resolve(".env"), "KEY=1");

        List<Path> visible = FileSystemService.listDirectoryChildren(tempDir, false);
        assertEquals(
            List.of("Alpha", "zebra", "App.java", "beta.java"),
            visible.stream().map(p -> p.getFileName().toString()).toList()
        );

        List<Path> withHidden = FileSystemService.listDirectoryChildren(tempDir, true);
        assertEquals(6, withHidden.size());
    }

    @Test
    void validatesInvalidAndReservedWindowsFilenames() {
        assertThrows(IOException.class, () -> FileSystemService.validateItemName(""));
        assertThrows(IOException.class, () -> FileSystemService.validateItemName("."));
        assertThrows(IOException.class, () -> FileSystemService.validateItemName(".."));
        assertThrows(IOException.class, () -> FileSystemService.validateItemName("bad:name.txt"));
        assertThrows(IOException.class, () -> FileSystemService.validateItemName("trailing."));
        assertThrows(IOException.class, () -> FileSystemService.validateItemName("CON"));
        assertThrows(IOException.class, () -> FileSystemService.validateItemName("nul.txt"));
        assertThrows(IOException.class, () -> FileSystemService.validateItemName("COM1.java"));
    }

    @Test
    void executesCreateRenameDuplicateCopyMoveDeleteAndPreventsSelfNesting(@TempDir Path tempDir) throws Exception {
        FileOperationService ops = new FileOperationService();

        Path folder = ops.createFolder(tempDir, "src");
        Path file = ops.createFile(folder, "Main.java");
        Files.writeString(file, "public class Main {}");
        assertThrows(IOException.class, () -> ops.createFile(folder, "Main.java"));

        Path duplicate = ops.duplicateFile(file);
        assertEquals("Main copy.java", duplicate.getFileName().toString());
        assertEquals("public class Main {}", Files.readString(duplicate));

        Path renamed = ops.rename(duplicate, "Helper.java");
        assertEquals("Helper.java", renamed.getFileName().toString());
        assertFalse(Files.exists(duplicate));

        Path dest = ops.createFolder(tempDir, "dest");
        Path copied = ops.copyToDirectory(renamed, dest, false);
        assertTrue(Files.exists(copied));
        assertTrue(Files.exists(renamed));

        Path sub = ops.createFolder(folder, "nested");
        assertThrows(IOException.class, () -> ops.moveToDirectory(folder, sub, false));
        assertThrows(IOException.class, () -> ops.copyToDirectory(folder, sub, false));

        Path moved = ops.moveToDirectory(renamed, dest, true);
        assertTrue(Files.exists(moved));
        assertFalse(Files.exists(renamed));

        ops.deletePermanently(folder);
        assertFalse(Files.exists(folder));
    }
}
