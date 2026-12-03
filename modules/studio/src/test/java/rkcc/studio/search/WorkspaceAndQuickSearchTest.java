package rkcc.studio.search;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import rkcc.studio.workspace.WorkspaceModel;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class WorkspaceAndQuickSearchTest {

    @Test
    void quickFileSearchCollectsVisibleFilesAndRanksMatches(@TempDir Path tempDir) throws Exception {
        Path src = Files.createDirectory(tempDir.resolve("src"));
        Path app = Files.writeString(src.resolve("StudioApp.java"), "class StudioApp {}");
        Files.writeString(src.resolve("WorkspaceHelper.java"), "class WorkspaceHelper {}");
        Path ignoredGit = Files.createDirectory(tempDir.resolve(".git"));
        Files.writeString(ignoredGit.resolve("config"), "core");
        Files.writeString(tempDir.resolve(".hidden.txt"), "secret");

        QuickFileSearchService quickSearch = new QuickFileSearchService();
        WorkspaceModel workspace = new WorkspaceModel(List.of(tempDir));

        List<Path> visibleFiles = quickSearch.collectWorkspaceFiles(workspace, false);
        assertEquals(2, visibleFiles.size());

        List<QuickFileSearchService.QuickFileMatch> matches = quickSearch.search(workspace, visibleFiles, "stapp", 20);
        assertFalse(matches.isEmpty());
        assertEquals(app.toAbsolutePath().normalize(), matches.get(0).file());
    }

    @Test
    void workspaceTextSearchSupportsRegexWholeWordFiltersAndCancellation(@TempDir Path tempDir) throws Exception {
        Path src = Files.createDirectory(tempDir.resolve("src"));
        Path target = Files.createDirectory(tempDir.resolve("target"));
        Files.writeString(src.resolve("Engine.java"), "public class Engine {\n    void runEngine() {}\n}\n");
        Files.writeString(src.resolve("notes.md"), "Engine documentation line\n");
        Files.writeString(target.resolve("Engine.txt"), "should be skipped");

        WorkspaceSearchService searchService = new WorkspaceSearchService();
        WorkspaceModel workspace = new WorkspaceModel(List.of(tempDir));

        WorkspaceSearchService.SearchReport javaOnly = searchService.search(
            workspace,
            new WorkspaceSearchService.SearchOptions("Engine", true, true, false, "*.java", ""),
            new AtomicBoolean(false),
            null
        );
        assertEquals(1, javaOnly.fileResults().size());
        assertEquals(1, javaOnly.totalMatchCount());
        assertEquals(1, javaOnly.fileResults().get(0).matches().get(0).lineNumber());

        WorkspaceSearchService.SearchReport regexAll = searchService.search(
            workspace,
            new WorkspaceSearchService.SearchOptions("run[A-Z]\\w+", true, false, true, "", "*.md"),
            new AtomicBoolean(false),
            null
        );
        assertEquals(1, regexAll.totalMatchCount());

        AtomicBoolean cancelled = new AtomicBoolean(true);
        WorkspaceSearchService.SearchReport aborted = searchService.search(
            workspace,
            new WorkspaceSearchService.SearchOptions("Engine", false, false, false, "", ""),
            cancelled,
            null
        );
        assertTrue(aborted.cancelled());

        assertThrows(IllegalArgumentException.class, () -> searchService.compilePattern(
            new WorkspaceSearchService.SearchOptions("[unclosed", false, false, true, "", "")
        ));
    }
}
