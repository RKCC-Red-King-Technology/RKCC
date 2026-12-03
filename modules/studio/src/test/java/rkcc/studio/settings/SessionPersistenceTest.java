package rkcc.studio.settings;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class SessionPersistenceTest {

    @Test
    void savesAndRestoresSessionStateRoundTrip(@TempDir Path tempDir) throws Exception {
        Path sessionFile = tempDir.resolve("nested").resolve("session.properties");
        SessionPersistenceService service = new SessionPersistenceService(sessionFile);

        Path root = Files.createDirectory(tempDir.resolve("workspace"));
        Path fileA = Files.writeString(root.resolve("A.java"), "class A {}");
        Path fileB = Files.writeString(root.resolve("B.py"), "print(1)");

        SessionState original = new SessionState(
            List.of(root),
            List.of(fileA, fileB),
            fileB,
            Map.of(fileA.toAbsolutePath().normalize().toString(), 4, fileB.toAbsolutePath().normalize().toString(), 7),
            true,
            310.0,
            true,
            1360.0,
            840.0,
            true,
            16.0,
            true,
            2,
            false,
            true,
            true
        );

        service.save(original);
        SessionState loaded = service.load(StudioSettings.defaults());

        assertEquals(List.of(root.toAbsolutePath().normalize()), loaded.workspaceFolders());
        assertEquals(2, loaded.openFiles().size());
        assertEquals(fileB.toAbsolutePath().normalize(), loaded.activeFile());
        assertEquals(7, loaded.cursorOffsets().get(fileB.toAbsolutePath().normalize().toString()));
        assertTrue(loaded.sidebarVisible());
        assertEquals(310.0, loaded.sidebarWidth());
        assertTrue(loaded.dockVisible());
        assertEquals(1360.0, loaded.windowWidth());
        assertEquals(840.0, loaded.windowHeight());
        assertTrue(loaded.windowMaximized());
        assertEquals(16.0, loaded.fontSize());
        assertTrue(loaded.wordWrap());
        assertEquals(2, loaded.tabWidth());
        assertFalse(loaded.insertSpaces());
        assertTrue(loaded.autoSave());
        assertTrue(loaded.showHiddenFiles());
    }

    @Test
    void returnsDefaultsWhenSessionFileMissing(@TempDir Path tempDir) {
        SessionPersistenceService service = new SessionPersistenceService(tempDir.resolve("missing.properties"));
        SessionState defaults = service.load(StudioSettings.defaults());

        assertTrue(defaults.workspaceFolders().isEmpty());
        assertNull(defaults.activeFile());
        assertEquals(EditorPreferences.DEFAULT_FONT_SIZE, defaults.fontSize());
        assertFalse(defaults.showHiddenFiles());
    }
}
