package rkcc.studio.ui.editor;

import javafx.application.Platform;
import javafx.scene.Scene;
import org.fxmisc.richtext.model.StyleSpans;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import rkcc.studio.commands.CommandRegistry;
import rkcc.studio.compiler.capabilities.CompilationStage;
import rkcc.studio.compiler.diagnostics.CompilerDiagnostic;
import rkcc.studio.compiler.diagnostics.DiagnosticSeverity;
import rkcc.studio.editor.DocumentModel;
import rkcc.studio.editor.LineEnding;
import rkcc.studio.settings.EditorPreferences;
import rkcc.studio.ui.editor.DiagnosticMarkerHelper.DiagnosticMarker;
import rkcc.studio.ui.theme.ThemeManager;

import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DiagnosticMarkerHelperTest {

    private static final AtomicBoolean TOOLKIT_STARTED = new AtomicBoolean(false);

    @BeforeAll
    static void startJavaFxToolkit() throws Exception {
        if (TOOLKIT_STARTED.compareAndSet(false, true)) {
            CompletableFuture<Void> ready = new CompletableFuture<>();
            try {
                Platform.startup(() -> ready.complete(null));
            } catch (IllegalStateException alreadyRunning) {
                ready.complete(null);
            }
            ready.get(10, TimeUnit.SECONDS);
        }
    }

    @Test
    void computesColumnTokenRangeAndLineTrimmedRange() {
        String code = "int a = missingVar;\n    int b = 1 / 0;\n";
        Path file = Path.of("Demo.java").toAbsolutePath().normalize();

        CompilerDiagnostic error = new CompilerDiagnostic(
            DiagnosticSeverity.ERROR,
            "SEM001",
            file,
            1,
            9,
            CompilationStage.SEMANTIC,
            "Undefined variable 'missingVar'",
            ""
        );
        CompilerDiagnostic warning = new CompilerDiagnostic(
            DiagnosticSeverity.WARNING,
            "SEM009",
            file,
            2,
            0,
            CompilationStage.SEMANTIC,
            "Division by zero",
            ""
        );

        List<DiagnosticMarker> markers = DiagnosticMarkerHelper.computeMarkers(code, List.of(error, warning));
        assertEquals(2, markers.size());

        DiagnosticMarker first = markers.get(0);
        assertEquals("missingVar", code.substring(first.startOffset(), first.endOffset()));
        assertEquals(DiagnosticSeverity.ERROR, first.severity());
        assertTrue(first.tooltipText().contains("[ERROR] [SEM001] Undefined variable 'missingVar' (Line 1, Col 9)"));

        DiagnosticMarker second = markers.get(1);
        assertEquals("int b = 1 / 0;", code.substring(second.startOffset(), second.endOffset()));
        assertEquals(DiagnosticSeverity.WARNING, second.severity());

        Optional<String> tip = DiagnosticMarkerHelper.tooltipAtOffset(markers, first.startOffset() + 2);
        assertTrue(tip.isPresent());
        assertTrue(tip.get().contains("missingVar"));
        assertTrue(DiagnosticMarkerHelper.tooltipAtOffset(markers, 0).isEmpty());
    }

    @Test
    void ranksLineSeverityAndFiltersByDocument() {
        Path docA = Path.of("src/A.java").toAbsolutePath().normalize();
        Path docB = Path.of("src/B.java").toAbsolutePath().normalize();
        String code = "int x = y;\n";

        CompilerDiagnostic warn = new CompilerDiagnostic(
            DiagnosticSeverity.WARNING, "W1", docA, 1, 1, CompilationStage.SEMANTIC, "warn", "");
        CompilerDiagnostic err = new CompilerDiagnostic(
            DiagnosticSeverity.ERROR, "E1", docA, 1, 5, CompilationStage.SEMANTIC, "err", "");
        CompilerDiagnostic other = new CompilerDiagnostic(
            DiagnosticSeverity.ERROR, "E2", docB, 1, 1, CompilationStage.SEMANTIC, "other", "");
        CompilerDiagnostic noPath = new CompilerDiagnostic(
            DiagnosticSeverity.INFO, "I1", null, 1, 1, CompilationStage.CODEGEN, "note", "");

        List<CompilerDiagnostic> filteredA = DiagnosticMarkerHelper.filterForDocument(
            docA, docA, List.of(warn, err, other, noPath));
        assertEquals(3, filteredA.size());

        List<DiagnosticMarker> markers = DiagnosticMarkerHelper.computeMarkers(code, filteredA);
        assertEquals(Optional.of(DiagnosticSeverity.ERROR),
            DiagnosticMarkerHelper.highestSeverityForLine(markers, 0));
        assertTrue(DiagnosticMarkerHelper.tooltipForLine(markers, 0).orElse("").contains("err"));

        StyleSpans<Collection<String>> spans = StyleSpanMerger.buildMergedSpans(
            code.length(), code, List.of(), null, List.of(), false, List.of(), -1, markers);
        assertTrue(spans.stream().anyMatch(s -> s.getStyle().contains("diagnostic-error")));
    }

    @Test
    void surfaceAppliesAndClearsDiagnosticsOnEditAndClean() throws Exception {
        CompletableFuture<Void> done = new CompletableFuture<>();
        Platform.runLater(() -> {
            try {
                Path file = Path.of("Sample.java").toAbsolutePath().normalize();
                DocumentModel doc = new DocumentModel(file, "Sample.java", "int a = x;\n", LineEnding.LF);
                RichTextEditorSurface surface = new RichTextEditorSurface(
                    doc, new EditorPreferences(), new CommandRegistry(), null, null);
                Scene scene = new Scene(surface.viewNode(), 640, 480);
                new ThemeManager().apply(scene);

                CompilerDiagnostic diag = new CompilerDiagnostic(
                    DiagnosticSeverity.ERROR, "SEM001", file, 1, 9,
                    CompilationStage.SEMANTIC, "Undefined variable 'x'", "");

                surface.setDiagnostics(List.of(diag));
                assertEquals(1, surface.activeDiagnostics().size());

                // Editing the document must clear stale diagnostic markers immediately.
                surface.replaceRange(8, 9, "10");
                assertTrue(surface.activeDiagnostics().isEmpty());

                surface.setDiagnostics(List.of(diag));
                assertFalse(surface.activeDiagnostics().isEmpty());
                surface.clearDiagnostics();
                assertTrue(surface.activeDiagnostics().isEmpty());

                surface.dispose();
                done.complete(null);
            } catch (Throwable ex) {
                done.completeExceptionally(ex);
            }
        });
        done.get(15, TimeUnit.SECONDS);
    }
}
