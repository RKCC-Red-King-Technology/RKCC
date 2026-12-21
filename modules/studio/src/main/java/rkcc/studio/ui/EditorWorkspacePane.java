package rkcc.studio.ui;

import javafx.geometry.Orientation;
import javafx.scene.Node;
import javafx.scene.control.Alert;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.SplitPane;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.VBox;
import javafx.stage.Window;
import rkcc.studio.app.StudioMetadata;
import rkcc.studio.commands.CommandRegistry;
import rkcc.studio.compiler.diagnostics.CompilerDiagnostic;
import rkcc.studio.editor.DocumentManager;
import rkcc.studio.editor.DocumentModel;
import rkcc.studio.language.HighlightingService;
import rkcc.studio.language.LanguageDetector;
import rkcc.studio.language.LanguageRegistry;
import rkcc.studio.language.SnippetRegistry;
import rkcc.studio.settings.EditorPreferences;
import rkcc.studio.ui.components.BreadcrumbBar;
import rkcc.studio.ui.editor.RichTextEditorSurface;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Multi-group workspace center host supporting horizontal & vertical split editors,
 * shared synchronized {@link DocumentModel} views, tab/group lifecycle, and special hub tabs.
 */
public final class EditorWorkspacePane extends BorderPane implements EditorGroupPane.GroupHost {

    public enum SpecialViewKind {
        WELCOME,
        EXTENSIONS,
        SETTINGS
    }

    private final DocumentManager documentManager;
    private final EditorPreferences preferences;
    private final CommandRegistry commandRegistry;
    private final LanguageDetector languageDetector;
    private final HighlightingService highlightingService;
    private final SnippetRegistry snippetRegistry;
    private final Runnable onStateChanged;
    private final Function<DocumentModel, Boolean> saveHandler;
    private final Runnable onAutoSaveFocusLost;
    private final Consumer<String> onFindFeedback;

    private final SplitPane groupsSplitPane = new SplitPane();
    private final VBox topContainer = new VBox();
    private final List<EditorGroupPane> groups = new ArrayList<>();
    private EditorGroupPane activeGroup;

    private WelcomeView welcomeView;
    private Node extensionsView;
    private Node settingsView;

    public EditorWorkspacePane(
        DocumentManager documentManager,
        EditorPreferences preferences,
        CommandRegistry commandRegistry,
        Runnable onStateChanged,
        Function<DocumentModel, Boolean> saveHandler,
        Runnable onAutoSaveFocusLost,
        Consumer<String> onFindFeedback
    ) {
        this(
            documentManager,
            preferences,
            commandRegistry,
            new LanguageDetector(new LanguageRegistry()),
            new HighlightingService(),
            new SnippetRegistry(),
            onStateChanged,
            saveHandler,
            onAutoSaveFocusLost,
            onFindFeedback
        );
    }

    public EditorWorkspacePane(
        DocumentManager documentManager,
        EditorPreferences preferences,
        CommandRegistry commandRegistry,
        LanguageDetector languageDetector,
        HighlightingService highlightingService,
        SnippetRegistry snippetRegistry,
        Runnable onStateChanged,
        Function<DocumentModel, Boolean> saveHandler,
        Runnable onAutoSaveFocusLost,
        Consumer<String> onFindFeedback
    ) {
        this.documentManager = Objects.requireNonNull(documentManager, "documentManager must not be null");
        this.preferences = Objects.requireNonNull(preferences, "preferences must not be null");
        this.commandRegistry = Objects.requireNonNull(commandRegistry, "commandRegistry must not be null");
        this.languageDetector = Objects.requireNonNull(languageDetector, "languageDetector must not be null");
        this.highlightingService = Objects.requireNonNull(highlightingService, "highlightingService must not be null");
        this.snippetRegistry = Objects.requireNonNull(snippetRegistry, "snippetRegistry must not be null");
        this.onStateChanged = Objects.requireNonNull(onStateChanged, "onStateChanged must not be null");
        this.saveHandler = Objects.requireNonNull(saveHandler, "saveHandler must not be null");
        this.onAutoSaveFocusLost = onAutoSaveFocusLost;
        this.onFindFeedback = onFindFeedback;

        topContainer.getStyleClass().add("editor-tabs-container");
        setTop(topContainer);

        groupsSplitPane.getStyleClass().addAll("studio-split-pane", "editor-group-split");
        groupsSplitPane.setOrientation(Orientation.HORIZONTAL);
        setCenter(groupsSplitPane);

        EditorGroupPane primary = createGroup();
        this.activeGroup = primary;
        groups.add(primary);
        groupsSplitPane.getItems().add(primary);
        primary.setFocusedStyle(true);
    }

    private EditorGroupPane createGroup() {
        EditorGroupPane group = new EditorGroupPane(
            preferences,
            commandRegistry,
            languageDetector,
            highlightingService,
            snippetRegistry,
            this,
            onFindFeedback
        );
        group.attachSpecialViews(welcomeView, extensionsView, settingsView);
        return group;
    }

    public void attachBreadcrumbBar(BreadcrumbBar bar) {
        if (bar != null && !topContainer.getChildren().contains(bar)) {
            topContainer.getChildren().add(bar);
        }
    }

    public void attachSpecialViews(WelcomeView welcomeView, Node extensionsView, Node settingsView) {
        this.welcomeView = Objects.requireNonNull(welcomeView, "welcomeView must not be null");
        this.extensionsView = Objects.requireNonNull(extensionsView, "extensionsView must not be null");
        this.settingsView = Objects.requireNonNull(settingsView, "settingsView must not be null");
        for (EditorGroupPane group : groups) {
            group.attachSpecialViews(welcomeView, extensionsView, settingsView);
        }
        showSpecialView(SpecialViewKind.WELCOME);
    }

    public int groupCount() {
        return groups.size();
    }

    public Orientation splitOrientation() {
        return groupsSplitPane.getOrientation();
    }

    public void openOrSelectDocument(DocumentModel doc) {
        Objects.requireNonNull(doc, "doc must not be null");
        activeGroup.openOrSelectDocument(doc);
        documentManager.setActiveDocument(doc);
        onStateChanged.run();
    }

    public void showSpecialView(SpecialViewKind kind) {
        activeGroup.showSpecialView(kind);
    }

    public Optional<SpecialViewKind> activeSpecialView() {
        return activeGroup.activeSpecialView();
    }

    public Optional<RichTextEditorSurface> activeEditorSurface() {
        return activeGroup.activeEditorSurface();
    }

    public void splitEditor(Orientation orientation, boolean duplicateActiveDoc) {
        groupsSplitPane.setOrientation(orientation);
        EditorGroupPane newGroup = createGroup();
        int insertIndex = Math.min(groups.indexOf(activeGroup) + 1, groups.size());
        groups.add(insertIndex, newGroup);
        groupsSplitPane.getItems().add(insertIndex, newGroup);

        Optional<DocumentModel> current = activeGroup.activeDocument();
        setActiveGroup(newGroup);
        if (duplicateActiveDoc && current.isPresent()) {
            newGroup.openOrSelectDocument(current.get());
        } else {
            newGroup.renderActiveContent();
        }
        distributeGroupDividers();
        onStateChanged.run();
    }

    private void distributeGroupDividers() {
        int count = groups.size();
        if (count <= 1) {
            return;
        }
        double[] positions = new double[count - 1];
        for (int i = 0; i < count - 1; i++) {
            positions[i] = (double) (i + 1) / count;
        }
        groupsSplitPane.setDividerPositions(positions);
    }

    public void openFind(boolean withReplace) {
        activeGroup.openFind(withReplace);
    }

    public void openGoToLine() {
        activeGroup.openGoToLine();
    }

    public boolean closeActivePopup() {
        boolean closed = false;
        for (EditorGroupPane group : groups) {
            if (group.closeActivePopup()) {
                closed = true;
            }
        }
        return closed;
    }

    public void markDocumentSaved(DocumentModel doc) {
        for (EditorGroupPane group : groups) {
            group.markDocumentSaved(doc);
        }
        onStateChanged.run();
    }

    public void reloadDocumentSurface(DocumentModel doc) {
        if (doc == null) {
            return;
        }
        for (EditorGroupPane group : groups) {
            group.reloadDocumentSurface(doc);
        }
        onStateChanged.run();
    }

    public void refreshLanguageForDocument(DocumentModel doc) {
        if (doc == null) {
            return;
        }
        for (EditorGroupPane group : groups) {
            group.refreshLanguageForDocument(doc);
        }
        onStateChanged.run();
    }

    public void jumpToLocation(DocumentModel doc, int oneBasedLine, int oneBasedColumn, int matchLength) {
        activeGroup.jumpToLocation(doc, oneBasedLine, oneBasedColumn, matchLength);
        documentManager.setActiveDocument(doc);
        onStateChanged.run();
    }

    public void closeDeletedDocumentsUnder(Path deletedPath) {
        if (deletedPath == null) {
            return;
        }
        Path normalized = deletedPath.toAbsolutePath().normalize();
        List<DocumentModel> toClose = documentManager.openDocuments().stream()
            .filter(d -> d.filePath() != null && d.filePath().startsWith(normalized))
            .toList();
        for (DocumentModel doc : toClose) {
            for (EditorGroupPane group : groups) {
                group.removeDocumentView(doc);
            }
            documentManager.closeDocument(doc);
        }
        onStateChanged.run();
    }

    public boolean closeDocumentWithConfirmation(DocumentModel doc, Window owner) {
        return closeDocumentFromGroup(activeGroup, doc, owner);
    }

    public boolean closeOtherDocuments(DocumentModel keep, Window owner) {
        return closeOtherDocumentsInGroup(activeGroup, keep, owner);
    }

    public boolean closeAllDocuments(Window owner) {
        List<DocumentModel> snapshot = List.copyOf(documentManager.openDocuments());
        for (DocumentModel doc : snapshot) {
            if (doc.isDirty() && !confirmDirtyClose(doc, owner)) {
                return false;
            }
        }
        for (EditorGroupPane group : List.copyOf(groups)) {
            group.disposeAllSurfaces();
        }
        for (DocumentModel doc : snapshot) {
            documentManager.closeDocument(doc);
        }
        while (groups.size() > 1) {
            EditorGroupPane extra = groups.remove(groups.size() - 1);
            groupsSplitPane.getItems().remove(extra);
        }
        activeGroup = groups.get(0);
        activeGroup.setFocusedStyle(true);
        activeGroup.renderActiveContent();
        onStateChanged.run();
        return true;
    }

    public void switchNextDocument() {
        activeGroup.switchNextDocument();
        activeGroup.activeDocument().ifPresent(documentManager::setActiveDocument);
        onStateChanged.run();
    }

    public void refreshTabs() {
        for (EditorGroupPane group : groups) {
            group.refreshTabs();
        }
    }

    @Override
    public void onGroupFocused(EditorGroupPane group) {
        setActiveGroup(group);
        activeGroup.activeDocument().ifPresent(documentManager::setActiveDocument);
        onStateChanged.run();
    }

    private void setActiveGroup(EditorGroupPane target) {
        if (target == null || !groups.contains(target)) {
            return;
        }
        this.activeGroup = target;
        for (EditorGroupPane g : groups) {
            g.setFocusedStyle(g == activeGroup);
        }
    }

    @Override
    public void onStateChanged() {
        onStateChanged.run();
    }

    @Override
    public boolean saveDocument(DocumentModel doc) {
        return Boolean.TRUE.equals(saveHandler.apply(doc));
    }

    @Override
    public void onAutoSaveFocusLost() {
        if (onAutoSaveFocusLost != null) {
            onAutoSaveFocusLost.run();
        }
    }

    @Override
    public boolean closeDocumentFromGroup(EditorGroupPane group, DocumentModel doc, Window owner) {
        if (doc == null || group == null) {
            return true;
        }
        long groupsHoldingDoc = groups.stream().filter(g -> g.containsDocument(doc)).count();
        boolean lastView = groupsHoldingDoc <= 1;
        if (lastView && doc.isDirty() && !confirmDirtyClose(doc, owner)) {
            return false;
        }
        group.removeDocumentView(doc);
        if (lastView) {
            documentManager.closeDocument(doc);
        } else {
            activeGroup.activeDocument().ifPresent(documentManager::setActiveDocument);
        }
        onStateChanged.run();
        return true;
    }

    @Override
    public boolean closeOtherDocumentsInGroup(EditorGroupPane group, DocumentModel keep, Window owner) {
        List<DocumentModel> snapshot = List.copyOf(group.documents());
        for (DocumentModel doc : snapshot) {
            if (!doc.equals(keep) && !closeDocumentFromGroup(group, doc, owner)) {
                return false;
            }
        }
        return true;
    }

    @Override
    public boolean closeAllDocumentsInGroup(EditorGroupPane group, Window owner) {
        List<DocumentModel> snapshot = List.copyOf(group.documents());
        for (DocumentModel doc : snapshot) {
            if (!closeDocumentFromGroup(group, doc, owner)) {
                return false;
            }
        }
        return true;
    }

    @Override
    public void openDocumentToSide(DocumentModel doc) {
        if (doc == null) {
            return;
        }
        if (groups.size() == 1) {
            splitEditor(Orientation.HORIZONTAL, false);
            activeGroup.openOrSelectDocument(doc);
        } else {
            int idx = (groups.indexOf(activeGroup) + 1) % groups.size();
            EditorGroupPane target = groups.get(idx);
            setActiveGroup(target);
            target.openOrSelectDocument(doc);
        }
        documentManager.setActiveDocument(doc);
        onStateChanged.run();
    }

    @Override
    public void moveDocumentToNextGroup(EditorGroupPane sourceGroup, DocumentModel doc) {
        if (sourceGroup == null || doc == null) {
            return;
        }
        if (groups.size() == 1) {
            splitEditor(Orientation.HORIZONTAL, false);
            EditorGroupPane target = activeGroup;
            sourceGroup.removeDocumentView(doc);
            target.openOrSelectDocument(doc);
            documentManager.setActiveDocument(doc);
        } else {
            int nextIdx = (groups.indexOf(sourceGroup) + 1) % groups.size();
            EditorGroupPane target = groups.get(nextIdx);
            sourceGroup.removeDocumentView(doc);
            setActiveGroup(target);
            target.openOrSelectDocument(doc);
            documentManager.setActiveDocument(doc);
        }
        onStateChanged.run();
    }

    @Override
    public void splitHorizontal(EditorGroupPane sourceGroup) {
        setActiveGroup(sourceGroup);
        splitEditor(Orientation.HORIZONTAL, true);
    }

    @Override
    public void splitVertical(EditorGroupPane sourceGroup) {
        setActiveGroup(sourceGroup);
        splitEditor(Orientation.VERTICAL, true);
    }

    @Override
    public void closeGroup(EditorGroupPane group) {
        if (groups.size() <= 1 || group == null) {
            return;
        }
        Window owner = getScene() != null ? getScene().getWindow() : null;
        if (!closeAllDocumentsInGroup(group, owner)) {
            return;
        }
        int idx = groups.indexOf(group);
        groups.remove(group);
        groupsSplitPane.getItems().remove(group);
        EditorGroupPane nextFocus = groups.get(Math.max(0, Math.min(idx, groups.size() - 1)));
        setActiveGroup(nextFocus);
        nextFocus.activeDocument().ifPresent(documentManager::setActiveDocument);
        distributeGroupDividers();
        onStateChanged.run();
    }

    @Override
    public boolean canCloseGroup() {
        return groups.size() > 1;
    }

    public void closeActiveGroup() {
        closeGroup(activeGroup);
    }

    public void moveActiveDocumentToNextGroup() {
        activeGroup.activeDocument().ifPresent(doc -> moveDocumentToNextGroup(activeGroup, doc));
    }

    public void openActiveDocumentToSide() {
        activeGroup.activeDocument().ifPresent(this::openDocumentToSide);
    }

    public void refreshLanguageModes() {
        for (EditorGroupPane group : groups) {
            group.refreshLanguageModes();
        }
    }

    public void applyDiagnostics(Path compiledFile, List<CompilerDiagnostic> diagnostics) {
        for (EditorGroupPane group : groups) {
            group.applyDiagnostics(compiledFile, diagnostics);
        }
    }

    public void clearDiagnostics() {
        for (EditorGroupPane group : groups) {
            group.clearAllDiagnostics();
        }
    }

    private boolean confirmDirtyClose(DocumentModel doc, Window owner) {
        ButtonType saveBtn = new ButtonType("Save", ButtonBar.ButtonData.YES);
        ButtonType discardBtn = new ButtonType("Don't Save", ButtonBar.ButtonData.NO);
        ButtonType cancelBtn = new ButtonType("Cancel", ButtonBar.ButtonData.CANCEL_CLOSE);

        Alert alert = new Alert(
            Alert.AlertType.CONFIRMATION,
            "Do you want to save the changes you made to " + doc.displayName() + "?",
            saveBtn,
            discardBtn,
            cancelBtn
        );
        if (owner != null) {
            alert.initOwner(owner);
        }
        alert.setTitle(StudioMetadata.APP_NAME);
        alert.setHeaderText("Unsaved Changes");

        Optional<ButtonType> choice = alert.showAndWait();
        if (choice.isEmpty() || choice.get() == cancelBtn) {
            return false;
        }
        if (choice.get() == saveBtn && !Boolean.TRUE.equals(saveHandler.apply(doc))) {
            return false;
        }
        return true;
    }
}
