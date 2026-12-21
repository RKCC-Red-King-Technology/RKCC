package rkcc.studio.ui;

import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import rkcc.studio.commands.ShortcutManager;
import rkcc.studio.commands.StudioCommands;
import rkcc.studio.compiler.diagnostics.CompilerDiagnostic;
import rkcc.studio.compiler.diagnostics.DiagnosticSeverity;
import rkcc.studio.language.StructureNavigator.Symbol;
import rkcc.studio.language.StructureNavigator.SymbolKind;
import rkcc.studio.services.NotificationService;
import rkcc.studio.ui.components.KeyboardShortcutsOverlay;
import rkcc.studio.ui.components.SymbolPickerOverlay;
import rkcc.studio.ui.components.ToastNotificationPane;
import rkcc.studio.ui.editor.DiagnosticMarkerHelper;
import rkcc.studio.ui.editor.DiagnosticMarkerHelper.DiagnosticMarker;
import java.util.function.BooleanSupplier;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuItem;
import rkcc.studio.commands.CommandRegistry;
import rkcc.studio.settings.EditorPreferences;
import rkcc.studio.settings.RecentProjectsStore;
import rkcc.studio.ui.layout.StudioMenuBar;
import rkcc.studio.ui.layout.WorkspaceHeader;
import rkcc.studio.workspace.WorkspaceService;

import javafx.application.Platform;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import rkcc.studio.editor.DocumentModel;
import rkcc.studio.editor.LineEnding;
import rkcc.studio.editor.NavigationHistory;
import rkcc.studio.editor.NavigationHistory.Location;
import rkcc.studio.search.WorkspaceSearchService;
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
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Integration tests for the Day 1-8 UI/UX features of RKCC Studio.
 */
class StudioUxIntegrationTest {

    // ---------------------------------------------------------------
    // JavaFX test helpers (used by the UI tests added later)
    // ---------------------------------------------------------------

    @BeforeAll
    static void startJavaFx() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        try {
            Platform.startup(started::countDown);
        } catch (IllegalStateException alreadyRunning) {
            started.countDown();
        }
        if (!started.await(10, TimeUnit.SECONDS)) {
            throw new IllegalStateException("JavaFX toolkit did not start");
        }
    }

    static <T> T onFx(Callable<T> action) throws Exception {
        AtomicReference<T> result = new AtomicReference<>();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        CountDownLatch done = new CountDownLatch(1);
        Platform.runLater(() -> {
            try {
                result.set(action.call());
            } catch (Throwable t) {
                failure.set(t);
            } finally {
                done.countDown();
            }
        });
        if (!done.await(10, TimeUnit.SECONDS)) {
            throw new IllegalStateException("Timed out waiting for the FX thread");
        }
        if (failure.get() != null) {
            throw new RuntimeException(failure.get());
        }
        return result.get();
    }

    static void onFx(Runnable action) throws Exception {
        onFx(() -> {
            action.run();
            return null;
        });
    }

        private static KeyEvent key(KeyCode code) {
        return new KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, false, false, false, false);
    }

    @SuppressWarnings("unchecked")
    private static <T extends Node> T find(Node root, String styleClass) {
        Node node = root.lookup("." + styleClass);
        assertNotNull(node, "No node with style class ." + styleClass);
        return (T) node;
    }

    /** Polls a condition on the FX thread until it is true. No fixed sleep is relied on. */
    private static void awaitFx(BooleanSupplier condition, long timeoutMs) throws Exception {
        long deadline = System.nanoTime() + timeoutMs * 1_000_000L;
        while (System.nanoTime() < deadline) {
            Boolean ok = onFx((Callable<Boolean>) condition::getAsBoolean);
            if (Boolean.TRUE.equals(ok)) {
                return;
            }
            Thread.sleep(25);
        }
        fail("Condition not met within " + timeoutMs + " ms");
    }

    // ---------------------------------------------------------------
    // 2. Navigation Back and Forward
    // ---------------------------------------------------------------

    @Test
    void navigationStoresFileAndCursorAndMovesBackAndForward() {
        NavigationHistory history = new NavigationHistory();
        Location main = new Location(Path.of("Main.java"), 10, 5);
        Location calc = new Location(Path.of("Calculator.java"), 42, 3);
        Location bank = new Location(Path.of("Bank.java"), 7, 1);

        history.record(main);
        history.record(calc);
        history.record(bank);

        assertEquals(calc, history.back().orElseThrow());
        assertEquals(main, history.back().orElseThrow());
        assertFalse(history.canGoBack());
        assertTrue(history.canGoForward());

        assertEquals(calc, history.forward().orElseThrow());
        assertEquals(bank, history.forward().orElseThrow());
        assertFalse(history.canGoForward());
    }

    @Test
    void navigatingAfterGoingBackClearsForwardHistory() {
        NavigationHistory history = new NavigationHistory();
        history.record(new Location(Path.of("Main.java"), 10, 5));
        history.record(new Location(Path.of("Calculator.java"), 42, 3));
        history.record(new Location(Path.of("Bank.java"), 7, 1));

        history.back();
        history.back();
        assertTrue(history.canGoForward());

        history.record(new Location(Path.of("Employee.java"), 1, 1));

        assertFalse(history.canGoForward());
        assertEquals(2, history.size());
        assertEquals(new Location(Path.of("Employee.java"), 1, 1), history.current().orElseThrow());
    }

    // ---------------------------------------------------------------
    // 4. Replace in Files
    // ---------------------------------------------------------------

    private static SearchOptions literal(String query) {
        return new SearchOptions(query, true, false, false, "", "");
    }

    @Test
    void replaceAllAcrossFilesKeepsOpenBufferUnsavedAndSynchronised(@TempDir Path tempDir) throws Exception {
        Path onDisk = Files.writeString(tempDir.resolve("Teacher.java"),
            "String studentName = y;\n", StandardCharsets.UTF_8);
        Path open = Files.writeString(tempDir.resolve("Student.java"),
            "String studentName = x;\n", StandardCharsets.UTF_8);

        DocumentModel doc = new DocumentModel(open, "Student.java", "String studentName = x;\n", LineEnding.LF);
        doc.updateText("String studentName = x;\n// unsaved note\n");
        assertTrue(doc.isDirty());

        Map<Path, DocumentModel> openDocs = new HashMap<>();
        openDocs.put(open.toAbsolutePath().normalize(), doc);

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
            new ReplaceOptions(literal("studentName"), "fullName", true, Set.of()),
            adapter,
            new AtomicBoolean(false)
        );

        assertEquals(2, report.filesModified());
        assertEquals(2, report.replacementsApplied());
        assertEquals(1, report.openBuffersUpdated());
        assertEquals(1, report.filesWrittenToDisk());

        // File that was not open: written to disk.
        assertTrue(Files.readString(onDisk).contains("fullName"));

        // File that was open: buffer updated, still dirty, disk untouched.
        assertTrue(doc.currentText().contains("fullName"));
        assertTrue(doc.currentText().contains("// unsaved note"));
        assertTrue(doc.isDirty());
        assertTrue(Files.readString(open).contains("studentName"));
    }

    @Test
    void replaceSelectedChangesOnlyTheChosenMatchAcrossFiles(@TempDir Path tempDir) throws Exception {
        Path fileA = Files.writeString(tempDir.resolve("FileA.java"), "target\ntarget\n", StandardCharsets.UTF_8);
        Path fileB = Files.writeString(tempDir.resolve("FileB.java"), "target\n", StandardCharsets.UTF_8);
        WorkspaceModel workspace = new WorkspaceModel(List.of(tempDir));
        WorkspaceSearchService service = new WorkspaceSearchService();

        Set<MatchTarget> selected = Set.of(new MatchTarget(fileA, 2, 1, "target".length()));
        ReplaceReport report = service.replaceInFiles(
            workspace,
            new ReplaceOptions(literal("target"), "updated", false, selected),
            null,
            new AtomicBoolean(false)
        );

        assertEquals(1, report.replacementsApplied());
        assertEquals("target\nupdated\n", Files.readString(fileA));
        assertEquals("target\n", Files.readString(fileB));
    }

        // ---------------------------------------------------------------
    // 3. Symbol Picker
    // ---------------------------------------------------------------

    private static List<Symbol> sampleSymbols() {
        return List.of(
            new Symbol("BankAccount", SymbolKind.CLASS, 2, 0, "public class BankAccount"),
            new Symbol("deposit", SymbolKind.METHOD, 6, 1, "public void deposit(int amount)"),
            new Symbol("withdraw", SymbolKind.METHOD, 11, 1, "public void withdraw(int amount)")
        );
    }

    @Test
    void symbolPickerOpensFiltersAndNavigatesToSelectedSymbol() throws Exception {
        AtomicReference<Symbol> chosen = new AtomicReference<>();
        AtomicBoolean closed = new AtomicBoolean(false);

        onFx(() -> {
            SymbolPickerOverlay overlay = new SymbolPickerOverlay(chosen::set, () -> closed.set(true));
            assertFalse(overlay.isVisible());

            overlay.openOverlay(sampleSymbols());
            assertTrue(overlay.isVisible());

            TextField query = find(overlay, "command-palette-input");
            ListView<Symbol> list = find(overlay, "command-palette-list");
            Label status = find(overlay, "find-match-label");

            assertEquals(3, list.getItems().size());
            assertEquals("3 symbol(s)", status.getText());

            query.setText("with");
            assertEquals(1, list.getItems().size());
            assertEquals("withdraw", list.getItems().get(0).name());

            query.setText("zzz");
            assertEquals(0, list.getItems().size());
            assertEquals("No matching symbols", status.getText());

            query.setText("with");
            query.fireEvent(key(KeyCode.ENTER));
            assertFalse(overlay.isVisible());
        });

        assertNotNull(chosen.get());
        assertEquals("withdraw", chosen.get().name());
        assertEquals(12, chosen.get().lineNumber());
        assertTrue(closed.get());
    }

    @Test
    void symbolPickerClosesOnEscapeWithoutSelecting() throws Exception {
        AtomicReference<Symbol> chosen = new AtomicReference<>();
        AtomicBoolean closed = new AtomicBoolean(false);

        onFx(() -> {
            SymbolPickerOverlay overlay = new SymbolPickerOverlay(chosen::set, () -> closed.set(true));
            overlay.openOverlay(sampleSymbols());
            assertTrue(overlay.isVisible());

            TextField query = find(overlay, "command-palette-input");
            query.fireEvent(key(KeyCode.ESCAPE));

            assertFalse(overlay.isVisible());
        });

        assertTrue(closed.get());
        assertNull(chosen.get());
    }

    // ---------------------------------------------------------------
    // 5. Inline diagnostic markers
    // ---------------------------------------------------------------

    private static final String DIAG_TEXT = "int count = 0;\nString name = 5;\nint unused;\n";

    private static CompilerDiagnostic diag(DiagnosticSeverity severity, String code, Path file,
                                           int line, int column, String message) {
        return new CompilerDiagnostic(severity, code, file, line, column, null, message, null);
    }

    @Test
    void errorAndWarningDiagnosticsProduceDifferentMarkers() {
        Path file = Path.of("Main.java");
        List<DiagnosticMarker> markers = DiagnosticMarkerHelper.computeMarkers(DIAG_TEXT, List.of(
            diag(DiagnosticSeverity.ERROR, "E100", file, 2, 1, "incompatible types"),
            diag(DiagnosticSeverity.WARNING, "W200", file, 3, 0, "unused variable")
        ));

        assertEquals(2, markers.size());

        DiagnosticMarker error = markers.get(0);
        int errorStart = DIAG_TEXT.indexOf("String");
        assertEquals(DiagnosticSeverity.ERROR, error.severity());
        assertEquals(1, error.zeroBasedLine());
        assertEquals(errorStart, error.startOffset());
        assertEquals(errorStart + "String".length(), error.endOffset());

        DiagnosticMarker warning = markers.get(1);
        int warningStart = DIAG_TEXT.indexOf("int unused;");
        assertEquals(DiagnosticSeverity.WARNING, warning.severity());
        assertEquals(2, warning.zeroBasedLine());
        assertEquals(warningStart, warning.startOffset());
        assertEquals(warningStart + "int unused;".length(), warning.endOffset());

        assertEquals("diagnostic-error", DiagnosticMarkerHelper.styleClassFor(DiagnosticSeverity.ERROR));
        assertEquals("diagnostic-warning", DiagnosticMarkerHelper.styleClassFor(DiagnosticSeverity.WARNING));
        assertNotEquals(
            DiagnosticMarkerHelper.styleClassFor(DiagnosticSeverity.ERROR),
            DiagnosticMarkerHelper.styleClassFor(DiagnosticSeverity.WARNING)
        );

        assertEquals(Optional.of(DiagnosticSeverity.ERROR), DiagnosticMarkerHelper.highestSeverityForLine(markers, 1));
        assertEquals(Optional.of(DiagnosticSeverity.WARNING), DiagnosticMarkerHelper.highestSeverityForLine(markers, 2));
        assertTrue(DiagnosticMarkerHelper.highestSeverityForLine(markers, 0).isEmpty());
    }

    @Test
    void diagnosticMessagesAreAvailableOnHover() {
        Path file = Path.of("Main.java");
        List<DiagnosticMarker> markers = DiagnosticMarkerHelper.computeMarkers(DIAG_TEXT, List.of(
            diag(DiagnosticSeverity.ERROR, "E100", file, 2, 1, "incompatible types")
        ));
        int errorStart = DIAG_TEXT.indexOf("String");

        String tooltip = DiagnosticMarkerHelper.tooltipAtOffset(markers, errorStart + 2).orElseThrow();
        assertTrue(tooltip.startsWith("[ERROR]"));
        assertTrue(tooltip.contains("incompatible types"));
        assertTrue(tooltip.contains("Line 2"));

        assertEquals(tooltip, DiagnosticMarkerHelper.tooltipForLine(markers, 1).orElseThrow());
        assertTrue(DiagnosticMarkerHelper.tooltipAtOffset(markers, 0).isEmpty());
        assertTrue(DiagnosticMarkerHelper.tooltipForLine(markers, 0).isEmpty());
    }

    @Test
    void staleMarkersDisappearWhenDiagnosticsAreCleared() {
        Path main = Path.of("Main.java");
        Path other = Path.of("Other.java");
        CompilerDiagnostic forMain = diag(DiagnosticSeverity.ERROR, "E1", main, 2, 1, "bad");
        CompilerDiagnostic forOther = diag(DiagnosticSeverity.ERROR, "E2", other, 2, 1, "bad");
        CompilerDiagnostic noPath = diag(DiagnosticSeverity.WARNING, "W1", null, 3, 0, "meh");

        // Only diagnostics for the open document are kept.
        assertEquals(2, DiagnosticMarkerHelper.filterForDocument(main, main, List.of(forMain, forOther, noPath)).size());
        assertEquals(1, DiagnosticMarkerHelper.filterForDocument(main, other, List.of(forMain, forOther, noPath)).size());

        // After Clean or an edit the diagnostic list is empty, so no markers remain.
        assertTrue(DiagnosticMarkerHelper.computeMarkers(DIAG_TEXT, List.of(forMain)).size() == 1);
        assertTrue(DiagnosticMarkerHelper.computeMarkers(DIAG_TEXT, List.of()).isEmpty());
        assertTrue(DiagnosticMarkerHelper.computeMarkers(DIAG_TEXT, null).isEmpty());
    }

    // ---------------------------------------------------------------
    // 6. Toast notifications
    // ---------------------------------------------------------------

    private static ToastNotificationPane paneWired(NotificationService service) throws Exception {
        return onFx(() -> {
            ToastNotificationPane pane = new ToastNotificationPane();
            service.setToastSink(pane::show);
            return pane;
        });
    }

    @Test
    void successAndErrorToastsAppearWithTheirOwnStyle() throws Exception {
        NotificationService service = new NotificationService();
        ToastNotificationPane pane = paneWired(service);

        onFx(() -> service.showSuccess("Saved", "Main.java saved"));
        onFx(() -> service.showError("Build failed", "2 errors", null));

        onFx(() -> {
            assertEquals(2, pane.getChildren().size());
            assertTrue(pane.getChildren().get(0).getStyleClass().contains("toast-success"));
            assertTrue(pane.getChildren().get(1).getStyleClass().contains("toast-error"));
        });
        assertTrue(service.outputLog().stream().anyMatch(l -> l.contains("[SUCCESS]")));
        assertTrue(service.outputLog().stream().anyMatch(l -> l.contains("[ERROR]")));
    }

    @Test
    void toastCanBeDismissedWithItsCloseButton() throws Exception {
        NotificationService service = new NotificationService();
        ToastNotificationPane pane = paneWired(service);

        onFx(() -> service.showError("Build failed", "2 errors", null));
        onFx(() -> {
            assertEquals(1, pane.getChildren().size());
            Button close = find(pane.getChildren().get(0), "toast-close-button");
            close.fire();
        });

        awaitFx(() -> pane.getChildren().isEmpty(), 5000);
    }

    @Test
    void errorToastQuickActionRunsAndDismissesTheToast() throws Exception {
        NotificationService service = new NotificationService();
        ToastNotificationPane pane = paneWired(service);
        AtomicBoolean problemsOpened = new AtomicBoolean(false);

        onFx(() -> service.showError(
            "Build failed", "2 errors",
            new NotificationService.ToastAction("Open Problems", () -> problemsOpened.set(true))
        ));
        onFx(() -> {
            Button action = find(pane.getChildren().get(0), "toast-action-button");
            assertEquals("Open Problems", action.getText());
            action.fire();
        });

        assertTrue(problemsOpened.get());
        awaitFx(() -> pane.getChildren().isEmpty(), 5000);
    }

    @Test
    void successToastDismissesItselfAutomatically() throws Exception {
        NotificationService service = new NotificationService();
        ToastNotificationPane pane = paneWired(service);

        onFx(() -> service.showSuccess("Saved", "Main.java saved"));
        assertEquals(1, onFx(() -> pane.getChildren().size()).intValue());

        // SUCCESS toasts auto-dismiss after 4 seconds, so allow up to 10.
        awaitFx(() -> pane.getChildren().isEmpty(), 10_000);
    }

    // ---------------------------------------------------------------
    // 7. Keyboard shortcuts overlay
    // ---------------------------------------------------------------

    private static List<KeyboardShortcutsOverlay.Entry> sampleShortcuts() {
        return List.of(
            new KeyboardShortcutsOverlay.Entry("Save", "File", "Ctrl+S"),
            new KeyboardShortcutsOverlay.Entry("Save As", "File", "Ctrl+Shift+S"),
            new KeyboardShortcutsOverlay.Entry("Go to Symbol", "Go", "Ctrl+Shift+O"),
            new KeyboardShortcutsOverlay.Entry("Navigate Back", "Go", "Alt+Left")
        );
    }

        @Test
    void shortcutsOverlayOpensListsAndFiltersEntries() throws Exception {
        onFx(() -> {
            KeyboardShortcutsOverlay overlay =
                new KeyboardShortcutsOverlay(StudioUxIntegrationTest::sampleShortcuts, null);
            assertFalse(overlay.isVisible());

            overlay.openOverlay();
            assertTrue(overlay.isVisible());

            TextField search = find(overlay, "command-palette-input");
            ListView<KeyboardShortcutsOverlay.Entry> list = find(overlay, "shortcuts-overlay-list");
            Label count = find(overlay, "shortcuts-overlay-count");

            assertEquals(4, list.getItems().size());
            assertEquals("4 of 4", count.getText());

            search.setText("symbol");
            assertEquals(1, list.getItems().size());
            KeyboardShortcutsOverlay.Entry entry = list.getItems().get(0);
            assertEquals("Go to Symbol", entry.action());
            assertEquals("Go", entry.category());
            assertEquals("Ctrl+Shift+O", entry.keys());
            assertEquals("1 of 4", count.getText());

            search.setText("ctrl shift");
            assertEquals(2, list.getItems().size());

            search.setText("zzz");
            assertEquals(0, list.getItems().size());
            assertEquals("0 of 4", count.getText());
        });
    }

    @Test
    void shortcutsOverlayClosesOnEscape() throws Exception {
        AtomicBoolean closed = new AtomicBoolean(false);
        onFx(() -> {
            KeyboardShortcutsOverlay overlay =
                new KeyboardShortcutsOverlay(StudioUxIntegrationTest::sampleShortcuts, () -> closed.set(true));
            overlay.openOverlay();
            assertTrue(overlay.isVisible());

            overlay.fireEvent(key(KeyCode.ESCAPE));

            assertFalse(overlay.isVisible());
        });
        assertTrue(closed.get());
    }

    @Test
    void shortcutManagerExposesGoToSymbolNavigationAndSaveAllChord() {
        ShortcutManager shortcuts = new ShortcutManager();
        assertTrue(shortcuts.bindingFor(StudioCommands.GO_TO_SYMBOL).isPresent());
        assertTrue(shortcuts.bindingFor(StudioCommands.NAVIGATE_BACK).isPresent());
        assertTrue(shortcuts.bindingFor(StudioCommands.NAVIGATE_FORWARD).isPresent());
        assertEquals("Ctrl+K, S", shortcuts.displayTextFor(StudioCommands.SAVE_ALL));
    }

    /**
     * Fails until the conflict is fixed: OPEN_FOLDER and GO_TO_SYMBOL are both
     * bound to Ctrl+Shift+O in ShortcutManager.registerDefaults().
     */
    @Test
    void goToSymbolShortcutDoesNotCollideWithOpenFolder() {
        ShortcutManager shortcuts = new ShortcutManager();
        assertNotEquals(
            shortcuts.bindingFor(StudioCommands.OPEN_FOLDER),
            shortcuts.bindingFor(StudioCommands.GO_TO_SYMBOL)
        );
    }
        // ---------------------------------------------------------------
    // 1. Window controls and full-screen state
    // ---------------------------------------------------------------

    private static StudioMenuBar newMenuBar(Path tempDir) {
        WorkspaceService workspace = new WorkspaceService(
            new RecentProjectsStore(tempDir.resolve("recent.tsv"), 5));
        return new StudioMenuBar(
            new CommandRegistry(), new ShortcutManager(), workspace,
            new EditorPreferences(), entry -> { });
    }

    @Test
    void exitFullScreenButtonIsHiddenUntilFullScreenIsOn(@TempDir Path tempDir) throws Exception {
        onFx(() -> {
            WorkspaceHeader header = new WorkspaceHeader(
                newMenuBar(tempDir), () -> { }, () -> { }, () -> { }, () -> { }, () -> { });
            Button exit = find(header, "exit-fullscreen-button");

            // Normal window: button hidden and takes no space.
            assertFalse(exit.isVisible());
            assertFalse(exit.isManaged());

            // Full screen: button appears.
            header.setFullScreen(true);
            assertTrue(exit.isVisible());
            assertTrue(exit.isManaged());

            // Back to a normal window: hidden again.
            header.setFullScreen(false);
            assertFalse(exit.isVisible());
            assertFalse(exit.isManaged());
        });
    }

    @Test
    void exitFullScreenButtonCallsTheExitCallback(@TempDir Path tempDir) throws Exception {
        AtomicBoolean exited = new AtomicBoolean(false);
        onFx(() -> {
            WorkspaceHeader header = new WorkspaceHeader(
                newMenuBar(tempDir), () -> { }, () -> { }, () -> { }, () -> { },
                () -> exited.set(true));
            header.setFullScreen(true);
            Button exit = find(header, "exit-fullscreen-button");
            assertEquals("Exit Full Screen", exit.getText());
            exit.fire();
        });
        assertTrue(exited.get());
    }

    @Test
    void headerShowsActiveFileAndDirtyIndicator(@TempDir Path tempDir) throws Exception {
        onFx(() -> {
            WorkspaceHeader header = new WorkspaceHeader(
                newMenuBar(tempDir), () -> { }, () -> { }, () -> { }, () -> { }, () -> { });
            Label file = find(header, "header-active-file");
            Label dirty = find(header, "header-dirty-indicator");

            assertEquals("No file open", file.getText());
            assertFalse(dirty.isVisible());

            header.setActiveFile("Bank.java");
            header.setDirty(true);
            assertEquals("Bank.java", file.getText());
            assertTrue(dirty.isVisible());

            header.setDirty(false);
            assertFalse(dirty.isVisible());
        });
    }

    @Test
    void menuBarFullScreenItemFollowsFullScreenState(@TempDir Path tempDir) throws Exception {
        onFx(() -> {
            StudioMenuBar menuBar = newMenuBar(tempDir);
            Menu view = menuBar.getMenus().stream()
                .filter(m -> "View".equals(m.getText()))
                .findFirst().orElseThrow();
            CheckMenuItem fullScreen = view.getItems().stream()
                .filter(i -> i instanceof CheckMenuItem c && "Full Screen".equals(c.getText()))
                .map(i -> (CheckMenuItem) i)
                .findFirst().orElseThrow();

            menuBar.syncStates(true);
            assertTrue(fullScreen.isSelected());

            menuBar.syncStates(false);
            assertFalse(fullScreen.isSelected());
        });
    }

    @Test
    void goToSymbolReplaceInFilesAndShortcutsMenuItemsAreEnabledEntries(@TempDir Path tempDir) throws Exception {
        onFx(() -> {
            StudioMenuBar menuBar = newMenuBar(tempDir);
            for (Menu menu : menuBar.getMenus()) {
                for (MenuItem item : menu.getItems()) {
                    String text = item.getText();
                    if (text == null) {
                        continue;
                    }
                    // Implemented features must not be shown as "[Pending]" placeholders.
                    if (text.startsWith("Go to Symbol")
                        || text.startsWith("Replace in Files")
                        || text.startsWith("Keyboard Shortcuts")) {
                        assertFalse(text.contains("["), "Still a pending item: " + text);
                    }
                }
            }
        });
    }
    // Still to add once I see the classes:
    // 1. Window controls and full-screen
    // 3. Symbol picker
    // 4. Undo after replace (needs DocumentModel's undo API)
    // 5. Inline diagnostic markers
    // 6. Toast notifications
    // 7. Keyboard shortcuts overlay
}