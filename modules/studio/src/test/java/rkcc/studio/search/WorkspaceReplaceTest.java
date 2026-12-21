package rkcc.studio.search;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import rkcc.studio.editor.DocumentModel;
import rkcc.studio.editor.LineEnding;
import rkcc.studio.search.WorkspaceSearchService.MatchTarget;
import rkcc.studio.search.WorkspaceSearchService.OpenBufferAdapter;
import rkcc.studio.search.WorkspaceSearchService.ReplaceOptions;
import rkcc.studio.search.WorkspaceSearchService.ReplaceReport;
import rkcc.studio.search.WorkspaceSearchService.SearchOptions;
import rkcc.studio.workspace.WorkspaceModel;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;

class WorkspaceReplaceTest {

    private static SearchOptions literalOptions(String query) {
        return new SearchOptions(query, true, false, false, "", "");
    }

    @Test
    void replacesInSingleAndMultipleFiles(@TempDir Path tempDir) throws Exception {
        Path a = Files.writeString(tempDir.resolve("Student.java"), "String studentName = x;\n", StandardCharsets.UTF_8);
        Path b = Files.writeString(tempDir.resolve("Teacher.java"), "String studentName = y;\nint z = 1;\n", StandardCharsets.UTF_8);
        WorkspaceModel workspace = new WorkspaceModel(List.of(tempDir));
        WorkspaceSearchService service = new WorkspaceSearchService();

        ReplaceReport report = service.replaceInFiles(
            workspace,
            new ReplaceOptions(literalOptions("studentName"), "fullName", true, Set.of()),
            null,
            new AtomicBoolean(false)
        );

        assertEquals(2, report.filesModified());
        assertEquals(2, report.replacementsApplied());
        assertEquals(2, report.filesWrittenToDisk());
        assertTrue(Files.readString(a).contains("fullName"));
        assertTrue(Files.readString(b).contains("fullName"));
    }

    @Test
    void replacesOnlySelectedMatches(@TempDir Path tempDir) throws Exception {
        Path file = Files.writeString(
            tempDir.resolve("Main.java"),
            "studentName\nstudentName\n",
            StandardCharsets.UTF_8
        );
        WorkspaceModel workspace = new WorkspaceModel(List.of(tempDir));
        WorkspaceSearchService service = new WorkspaceSearchService();

        Set<MatchTarget> selected = Set.of(new MatchTarget(file, 1, 1, "studentName".length()));
        ReplaceReport report = service.replaceInFiles(
            workspace,
            new ReplaceOptions(literalOptions("studentName"), "fullName", false, selected),
            null,
            new AtomicBoolean(false)
        );

        assertEquals(1, report.replacementsApplied());
        assertEquals("fullName\nstudentName\n", Files.readString(file));
    }

    @Test
    void handlesNoMatchesAndEmptyQuery(@TempDir Path tempDir) throws Exception {
        Files.writeString(tempDir.resolve("Calc.java"), "int a = 1;\n", StandardCharsets.UTF_8);
        WorkspaceModel workspace = new WorkspaceModel(List.of(tempDir));
        WorkspaceSearchService service = new WorkspaceSearchService();

        ReplaceReport noMatch = service.replaceInFiles(
            workspace,
            new ReplaceOptions(literalOptions("missingSymbol"), "x", true, Set.of()),
            null,
            new AtomicBoolean(false)
        );
        assertEquals(0, noMatch.replacementsApplied());
        assertEquals(0, noMatch.filesModified());

        assertThrows(IllegalArgumentException.class, () ->
            service.replaceInFiles(
                workspace,
                new ReplaceOptions(literalOptions(""), "x", true, Set.of()),
                null,
                new AtomicBoolean(false)
            )
        );
    }

    @Test
    void handlesSpecialReplacementCharactersLiterally(@TempDir Path tempDir) throws Exception {
        Path file = Files.writeString(tempDir.resolve("Regex.java"), "token\n", StandardCharsets.UTF_8);
        WorkspaceModel workspace = new WorkspaceModel(List.of(tempDir));
        WorkspaceSearchService service = new WorkspaceSearchService();

        service.replaceInFiles(
            workspace,
            new ReplaceOptions(literalOptions("token"), "$1\\n$$", true, Set.of()),
            null,
            new AtomicBoolean(false)
        );

        assertEquals("$1\\n$$\n", Files.readString(file));
    }

    @Test
    void synchronizesOpenDocumentBufferAndPreservesDirtyState(@TempDir Path tempDir) throws Exception {
        Path file = Files.writeString(tempDir.resolve("OpenDoc.java"), "oldName\n", StandardCharsets.UTF_8);
        DocumentModel doc = new DocumentModel(file, "OpenDoc.java", "oldName\n", LineEnding.LF);
        doc.updateText("oldName\n// unsaved note\n");
        assertTrue(doc.isDirty());

        Map<Path, DocumentModel> openDocs = new HashMap<>();
        openDocs.put(file.toAbsolutePath().normalize(), doc);

        OpenBufferAdapter adapter = new OpenBufferAdapter() {
            @Override
            public Optional<String> readOpenBuffer(Path path) {
                DocumentModel d = openDocs.get(path.toAbsolutePath().normalize());
                return d == null ? Optional.empty() : Optional.of(d.currentText());
            }

            @Override
            public boolean applyToOpenBuffer(Path path, String updatedLfText, int replacementsInFile) {
                DocumentModel d = openDocs.get(path.toAbsolutePath().normalize());
                if (d == null) {
                    return false;
                }
                d.updateText(updatedLfText, "replaceInFiles");
                return true;
            }
        };

        WorkspaceModel workspace = new WorkspaceModel(List.of(tempDir));
        WorkspaceSearchService service = new WorkspaceSearchService();

        ReplaceReport report = service.replaceInFiles(
            workspace,
            new ReplaceOptions(literalOptions("oldName"), "newName", true, Set.of()),
            adapter,
            new AtomicBoolean(false)
        );

        assertEquals(1, report.openBuffersUpdated());
        assertEquals(0, report.filesWrittenToDisk());
        assertTrue(doc.currentText().startsWith("newName\n// unsaved note\n"));
        assertTrue(doc.isDirty());
        assertEquals("oldName\n", Files.readString(file));

        var reSearch = service.search(
            workspace,
            literalOptions("newName"),
            adapter,
            new AtomicBoolean(false),
            null
        );
        assertEquals(1, reSearch.totalMatchCount());
    }

    @Test
    void replacesOnlyTargetFileWhenMultipleFilesHaveSameLineAndColumn(@TempDir Path tempDir) throws Exception {
        Path fileA = Files.writeString(tempDir.resolve("FileA.java"), "target\n", StandardCharsets.UTF_8);
        Path fileB = Files.writeString(tempDir.resolve("FileB.java"), "target\n", StandardCharsets.UTF_8);
        WorkspaceModel workspace = new WorkspaceModel(List.of(tempDir));
        WorkspaceSearchService service = new WorkspaceSearchService();

        Set<MatchTarget> selected = Set.of(new MatchTarget(fileA, 1, 1, "target".length()));
        ReplaceReport report = service.replaceInFiles(
            workspace,
            new ReplaceOptions(literalOptions("target"), "updated", false, selected),
            null,
            new AtomicBoolean(false)
        );

        assertEquals(1, report.filesModified());
        assertEquals(1, report.replacementsApplied());
        assertEquals("updated\n", Files.readString(fileA));
        assertEquals("target\n", Files.readString(fileB));
    }
}