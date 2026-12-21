package rkcc.studio.ui;

import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.Tooltip;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Window;
import org.kordamp.ikonli.codicons.Codicons;
import org.kordamp.ikonli.javafx.FontIcon;
import rkcc.studio.commands.CommandRegistry;
import rkcc.studio.commands.StudioCommands;
import rkcc.studio.compiler.diagnostics.CompilerDiagnostic;
import rkcc.studio.editor.DocumentModel;
import rkcc.studio.editor.LanguageMode;
import rkcc.studio.language.HighlightingService;
import rkcc.studio.language.LanguageDetector;
import rkcc.studio.language.SnippetRegistry;
import rkcc.studio.settings.EditorPreferences;
import rkcc.studio.ui.components.FindReplaceBar;
import rkcc.studio.ui.components.GoToLineBar;
import rkcc.studio.ui.editor.DiagnosticMarkerHelper;
import rkcc.studio.ui.editor.RichTextEditorSurface;

import java.nio.file.Path;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Independent editor group hosting its own tab strip, surfaces, Find/Replace, and Go to Line
 * while sharing {@link DocumentModel} state across split groups.
 */
public final class EditorGroupPane extends BorderPane {

    public interface GroupHost {
        void onGroupFocused(EditorGroupPane group);
        void onStateChanged();
        boolean saveDocument(DocumentModel doc);
        void onAutoSaveFocusLost();
        boolean closeDocumentFromGroup(EditorGroupPane group, DocumentModel doc, Window owner);
        boolean closeOtherDocumentsInGroup(EditorGroupPane group, DocumentModel keep, Window owner);
        boolean closeAllDocumentsInGroup(EditorGroupPane group, Window owner);
        void openDocumentToSide(DocumentModel doc);
        void moveDocumentToNextGroup(EditorGroupPane sourceGroup, DocumentModel doc);
        void splitHorizontal(EditorGroupPane sourceGroup);
        void splitVertical(EditorGroupPane sourceGroup);
        void closeGroup(EditorGroupPane group);
        boolean canCloseGroup();
    }

    private final EditorPreferences preferences;
    private final CommandRegistry commandRegistry;
    private final LanguageDetector languageDetector;
    private final HighlightingService highlightingService;
    private final SnippetRegistry snippetRegistry;
    private final GroupHost host;

    private final HBox tabStrip = new HBox(0);
    private final ScrollPane tabScroll = new ScrollPane(tabStrip);
    private final HBox groupActionsBox = new HBox(2);
    private final HBox topBar = new HBox(4);
    private final StackPane centerContainer = new StackPane();
    private final FindReplaceBar findReplaceBar;
    private final GoToLineBar goToLineBar = new GoToLineBar();
    private final VBox emptyStatePane;

    private final List<DocumentModel> groupDocs = new ArrayList<>();
    private final Map<UUID, RichTextEditorSurface> surfacesByDocId = new LinkedHashMap<>();

    private DocumentModel activeGroupDoc;
    private WelcomeView welcomeView;
    private Node extensionsView;
    private Node settingsView;
    private EditorWorkspacePane.SpecialViewKind activeSpecialView;

    public EditorGroupPane(
        EditorPreferences preferences,
        CommandRegistry commandRegistry,
        LanguageDetector languageDetector,
        HighlightingService highlightingService,
        SnippetRegistry snippetRegistry,
        GroupHost host,
        Consumer<String> onFindFeedback
    ) {
        this.preferences = Objects.requireNonNull(preferences, "preferences must not be null");
        this.commandRegistry = Objects.requireNonNull(commandRegistry, "commandRegistry must not be null");
        this.languageDetector = Objects.requireNonNull(languageDetector, "languageDetector must not be null");
        this.highlightingService = Objects.requireNonNull(highlightingService, "highlightingService must not be null");
        this.snippetRegistry = Objects.requireNonNull(snippetRegistry, "snippetRegistry must not be null");
        this.host = Objects.requireNonNull(host, "host must not be null");
        this.findReplaceBar = new FindReplaceBar(onFindFeedback);
        this.emptyStatePane = buildEmptyStatePane();

        getStyleClass().add("editor-group-pane");

        tabStrip.getStyleClass().add("editor-tab-strip");
        tabStrip.setAlignment(Pos.CENTER_LEFT);

        tabScroll.getStyleClass().add("editor-tab-scroll");
        tabScroll.setFitToHeight(true);
        tabScroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.AS_NEEDED);
        tabScroll.setVbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        HBox.setHgrow(tabScroll, Priority.ALWAYS);

        buildGroupHeaderControls();
        topBar.getStyleClass().add("editor-tabs-container");
        topBar.setAlignment(Pos.CENTER_LEFT);
        topBar.getChildren().addAll(tabScroll, groupActionsBox);
        setTop(topBar);

        VBox topOverlayBars = new VBox(4, findReplaceBar, goToLineBar);
        topOverlayBars.setPickOnBounds(false);
        StackPane.setAlignment(topOverlayBars, Pos.TOP_RIGHT);
        StackPane.setMargin(topOverlayBars, new Insets(8, 18, 0, 18));

        centerContainer.getChildren().addAll(emptyStatePane, topOverlayBars);
        setCenter(centerContainer);

        addEventFilter(javafx.scene.input.MouseEvent.MOUSE_PRESSED, e -> host.onGroupFocused(this));
    }

    private void buildGroupHeaderControls() {
        Button splitRightBtn = smallHeaderBtn(Codicons.SPLIT_HORIZONTAL, "Split Editor Right (Ctrl+\\)",
            () -> host.splitHorizontal(this));
        Button splitDownBtn = smallHeaderBtn(Codicons.SPLIT_VERTICAL, "Split Editor Down",
            () -> host.splitVertical(this));
        Button closeGroupBtn = smallHeaderBtn(Codicons.CLOSE, "Close Editor Group",
            () -> host.closeGroup(this));
        closeGroupBtn.setId("closeGroupBtn");

        groupActionsBox.setAlignment(Pos.CENTER_RIGHT);
        groupActionsBox.setPadding(new Insets(0, 6, 0, 4));
        groupActionsBox.getChildren().addAll(splitRightBtn, splitDownBtn, closeGroupBtn);
    }

    private static Button smallHeaderBtn(Codicons iconCode, String tip, Runnable action) {
        Button btn = new Button();
        FontIcon icon = new FontIcon(iconCode);
        icon.getStyleClass().add("explorer-toolbar-icon");
        btn.setGraphic(icon);
        btn.getStyleClass().add("explorer-action-button");
        btn.setTooltip(new javafx.scene.control.Tooltip(tip));
        btn.setFocusTraversable(false);
        btn.setOnAction(e -> action.run());
        return btn;
    }

    public void attachSpecialViews(WelcomeView welcomeView, Node extensionsView, Node settingsView) {
        this.welcomeView = welcomeView;
        this.extensionsView = extensionsView;
        this.settingsView = settingsView;
    }

    public void setFocusedStyle(boolean focused) {
        getStyleClass().remove("editor-group-focused");
        if (focused) {
            getStyleClass().add("editor-group-focused");
        }
        Node closeBtn = groupActionsBox.lookup("#closeGroupBtn");
        if (closeBtn != null) {
            boolean showClose = host.canCloseGroup();
            closeBtn.setVisible(showClose);
            closeBtn.setManaged(showClose);
        }
    }

    public List<DocumentModel> documents() {
        return Collections.unmodifiableList(groupDocs);
    }

    public boolean containsDocument(DocumentModel doc) {
        return doc != null && groupDocs.contains(doc);
    }

    public Optional<DocumentModel> activeDocument() {
        if (activeSpecialView != null) {
            return Optional.empty();
        }
        return Optional.ofNullable(activeGroupDoc);
    }

    public Optional<EditorWorkspacePane.SpecialViewKind> activeSpecialView() {
        return Optional.ofNullable(activeSpecialView);
    }

    public Optional<RichTextEditorSurface> activeEditorSurface() {
        if (activeSpecialView != null || activeGroupDoc == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(surfacesByDocId.get(activeGroupDoc.id()));
    }

    public void openOrSelectDocument(DocumentModel doc) {
        Objects.requireNonNull(doc, "doc must not be null");
        if (!groupDocs.contains(doc)) {
            groupDocs.add(doc);
        }
        surfacesByDocId.computeIfAbsent(doc.id(), id -> {
            RichTextEditorSurface surface = new RichTextEditorSurface(
                doc,
                preferences,
                commandRegistry,
                languageDetector,
                highlightingService,
                snippetRegistry,
                () -> {
                    refreshTabs();
                    findReplaceBar.refreshIfVisible();
                    host.onStateChanged();
                },
                host::onAutoSaveFocusLost
            );
            surface.codeArea().focusedProperty().addListener((obs, o, focused) -> {
                if (Boolean.TRUE.equals(focused)) {
                    host.onGroupFocused(this);
                }
            });
            return surface;
        });
        activeGroupDoc = doc;
        activeSpecialView = null;
        renderActiveContent();
    }

    public void showSpecialView(EditorWorkspacePane.SpecialViewKind kind) {
        this.activeSpecialView = kind;
        findReplaceBar.hideBar();
        goToLineBar.hideBar();
        renderActiveContent();
    }

    public void refreshLanguageModes() {
        for (RichTextEditorSurface surface : surfacesByDocId.values()) {
            surface.refreshLanguageDetection();
        }
        refreshTabs();
    }

    public void applyDiagnostics(Path compiledFile, List<CompilerDiagnostic> diagnostics) {
        for (RichTextEditorSurface surface : surfacesByDocId.values()) {
            DocumentModel doc = surface.document();
            if (doc.isDirty() || doc.filePath() == null) {
                surface.clearDiagnostics();
                continue;
            }
            List<CompilerDiagnostic> matching = DiagnosticMarkerHelper.filterForDocument(
                doc.filePath(), compiledFile, diagnostics);
            surface.setDiagnostics(matching);
        }
    }

    public void clearAllDiagnostics() {
        for (RichTextEditorSurface surface : surfacesByDocId.values()) {
            surface.clearDiagnostics();
        }
    }

    public void removeDocumentView(DocumentModel doc) {
        int idx = groupDocs.indexOf(doc);
        if (idx < 0) {
            return;
        }
        groupDocs.remove(idx);
        RichTextEditorSurface removed = surfacesByDocId.remove(doc.id());
        if (removed != null) {
            removed.dispose();
        }
        if (doc.equals(activeGroupDoc)) {
            if (groupDocs.isEmpty()) {
                activeGroupDoc = null;
            } else {
                int next = Math.min(idx, groupDocs.size() - 1);
                activeGroupDoc = groupDocs.get(next);
            }
        }
        renderActiveContent();
    }

    public void disposeAllSurfaces() {
        for (RichTextEditorSurface surface : surfacesByDocId.values()) {
            surface.dispose();
        }
        surfacesByDocId.clear();
        groupDocs.clear();
        activeGroupDoc = null;
    }

    public void switchNextDocument() {
        if (groupDocs.size() <= 1 || activeGroupDoc == null) {
            return;
        }
        int idx = groupDocs.indexOf(activeGroupDoc);
        DocumentModel next = groupDocs.get((idx + 1) % groupDocs.size());
        openOrSelectDocument(next);
    }

    public void openFind(boolean withReplace) {
        activeEditorSurface().ifPresent(surface -> {
            goToLineBar.hideBar();
            findReplaceBar.open(surface, withReplace);
        });
    }

    public void openGoToLine() {
        activeEditorSurface().ifPresent(surface -> {
            findReplaceBar.hideBar();
            goToLineBar.open(surface, surface.document().lineCount());
        });
    }

    public boolean closeActivePopup() {
    boolean closed = false;
    if (findReplaceBar.isVisible()) {
        findReplaceBar.hideBar();
        closed = true;
    }
    if (goToLineBar.isVisible()) {
        goToLineBar.hideBar();
        closed = true;
    }
    if (closed) {
        // Focus the editor that is active right now, not the one that was active when the bar opened.
        activeEditorSurface().ifPresent(RichTextEditorSurface::requestEditorFocus);
    }
    return closed;
}

    public void markDocumentSaved(DocumentModel doc) {
        RichTextEditorSurface surface = surfacesByDocId.get(doc.id());
        if (surface != null) {
            surface.markSavedSnapshot();
        }
        refreshTabs();
    }

    public void reloadDocumentSurface(DocumentModel doc) {
        RichTextEditorSurface surface = surfacesByDocId.get(doc.id());
        if (surface != null) {
            surface.reloadExternalContent(doc.currentText());
        }
        refreshTabs();
    }

    public void refreshLanguageForDocument(DocumentModel doc) {
        RichTextEditorSurface surface = surfacesByDocId.get(doc.id());
        if (surface != null) {
            surface.refreshLanguageDetection();
        }
        refreshTabs();
    }

    public void jumpToLocation(DocumentModel doc, int oneBasedLine, int oneBasedColumn, int matchLength) {
        openOrSelectDocument(doc);
        RichTextEditorSurface surface = surfacesByDocId.get(doc.id());
        if (surface != null) {
            javafx.application.Platform.runLater(() -> {
                surface.goToLine(oneBasedLine, oneBasedColumn);
                if (matchLength > 0) {
                    int start = surface.caretOffset();
                    surface.selectRange(start, start + matchLength);
                }
            });
        }
    }

    public void refreshTabs() {
        tabStrip.getChildren().clear();
        for (DocumentModel doc : groupDocs) {
            boolean isActive = activeSpecialView == null && doc.equals(activeGroupDoc);
            tabStrip.getChildren().add(buildDocumentTab(doc, isActive));
        }

        if (activeSpecialView == EditorWorkspacePane.SpecialViewKind.EXTENSIONS) {
            tabStrip.getChildren().add(buildSpecialTab("Extensions Hub", Codicons.EXTENSIONS, EditorWorkspacePane.SpecialViewKind.EXTENSIONS));
        } else if (activeSpecialView == EditorWorkspacePane.SpecialViewKind.SETTINGS) {
            tabStrip.getChildren().add(buildSpecialTab("Settings", Codicons.SETTINGS_GEAR, EditorWorkspacePane.SpecialViewKind.SETTINGS));
        } else if (activeSpecialView == EditorWorkspacePane.SpecialViewKind.WELCOME) {
            tabStrip.getChildren().add(buildSpecialTab("Welcome", Codicons.HOME, EditorWorkspacePane.SpecialViewKind.WELCOME));
        }

        boolean showTop = !tabStrip.getChildren().isEmpty() || host.canCloseGroup();
        topBar.setVisible(showTop);
        topBar.setManaged(showTop);
        setFocusedStyle(getStyleClass().contains("editor-group-focused"));
    }

    public void renderActiveContent() {
        Node mainContent;
        if (activeSpecialView == EditorWorkspacePane.SpecialViewKind.WELCOME && welcomeView != null) {
            mainContent = welcomeView;
            findReplaceBar.updateTarget(null);
        } else if (activeSpecialView == EditorWorkspacePane.SpecialViewKind.EXTENSIONS && extensionsView != null) {
            mainContent = extensionsView;
            findReplaceBar.updateTarget(null);
        } else if (activeSpecialView == EditorWorkspacePane.SpecialViewKind.SETTINGS && settingsView != null) {
            mainContent = settingsView;
            findReplaceBar.updateTarget(null);
        } else if (activeGroupDoc != null) {
            RichTextEditorSurface surface = surfacesByDocId.get(activeGroupDoc.id());
            mainContent = surface != null ? surface.viewNode() : emptyStatePane;
            findReplaceBar.updateTarget(surface);
            if (surface != null) {
                surface.requestEditorFocus();
            }
        } else {
            mainContent = emptyStatePane;
            findReplaceBar.updateTarget(null);
        }

        if (centerContainer.getChildren().size() >= 2) {
            centerContainer.getChildren().set(0, mainContent);
        }
        refreshTabs();
        host.onStateChanged();
    }

    private HBox buildDocumentTab(DocumentModel doc, boolean active) {
        HBox tab = new HBox(7);
        tab.getStyleClass().addAll("editor-tab", active ? "editor-tab-active" : "editor-tab-inactive");
        tab.setAlignment(Pos.CENTER_LEFT);

        FontIcon icon = new FontIcon(iconForLanguage(doc.languageMode()));
        icon.getStyleClass().add("tab-file-icon");

        Label nameLabel = new Label(doc.displayName());
        nameLabel.getStyleClass().add("editor-tab-label");

        Label dirtyDot = new Label("●");
        dirtyDot.getStyleClass().add("tab-dirty-dot");
        dirtyDot.setVisible(doc.isDirty());
        dirtyDot.setManaged(doc.isDirty());

        Button closeBtn = new Button();
        closeBtn.setGraphic(new FontIcon(Codicons.CLOSE));
        closeBtn.getStyleClass().add("tab-close-button");
        closeBtn.setOnAction(e -> {
            e.consume();
            host.closeDocumentFromGroup(this, doc, getScene() != null ? getScene().getWindow() : null);
        });

        tab.getChildren().addAll(icon, nameLabel, dirtyDot, closeBtn);
        Tooltip.install(tab, new Tooltip(tabTooltipText(doc)));
        tab.addEventFilter(javafx.scene.input.MouseEvent.MOUSE_PRESSED, e -> {
            if (e.getButton() == MouseButton.MIDDLE) {
                e.consume();
                Window owner = getScene() != null ? getScene().getWindow() : null;
                javafx.application.Platform.runLater(() -> host.closeDocumentFromGroup(this, doc, owner));
            }
        });

        tab.setOnMouseClicked(e -> {
            host.onGroupFocused(this);
            if (e.getButton() == MouseButton.PRIMARY) {
                openOrSelectDocument(doc);
            }
        });

        ContextMenu tabMenu = new ContextMenu();
        MenuItem closeItem = new MenuItem("Close");
        closeItem.setOnAction(e -> host.closeDocumentFromGroup(this, doc, getScene() != null ? getScene().getWindow() : null));
        MenuItem closeOthersItem = new MenuItem("Close Others");
        closeOthersItem.setOnAction(e -> host.closeOtherDocumentsInGroup(this, doc, getScene() != null ? getScene().getWindow() : null));
        MenuItem closeAllItem = new MenuItem("Close All");
        closeAllItem.setOnAction(e -> host.closeAllDocumentsInGroup(this, getScene() != null ? getScene().getWindow() : null));
        MenuItem saveItem = new MenuItem("Save");
        saveItem.setOnAction(e -> host.saveDocument(doc));
        MenuItem openSideItem = new MenuItem("Open to the Side");
        openSideItem.setOnAction(e -> host.openDocumentToSide(doc));
        MenuItem moveNextItem = new MenuItem("Move to Next Group");
        moveNextItem.setOnAction(e -> host.moveDocumentToNextGroup(this, doc));
        MenuItem closeSavedItem = new MenuItem("Close Saved");
        closeSavedItem.setOnAction(e -> closeSavedDocuments());

        tabMenu.getItems().addAll(
            closeItem, closeOthersItem, closeAllItem, closeSavedItem,
            new SeparatorMenuItem(),
            openSideItem, moveNextItem,
            new SeparatorMenuItem(),
            saveItem
        );
        tab.setOnContextMenuRequested(e -> tabMenu.show(tab, e.getScreenX(), e.getScreenY()));
        return tab;
    }

    private HBox buildSpecialTab(String title, Codicons iconCode, EditorWorkspacePane.SpecialViewKind kind) {
        HBox tab = new HBox(7);
        tab.getStyleClass().addAll("editor-tab", "editor-tab-active");
        tab.setAlignment(Pos.CENTER_LEFT);

        FontIcon icon = new FontIcon(iconCode);
        icon.getStyleClass().add("tab-file-icon");

        Label label = new Label(title);
        label.getStyleClass().add("editor-tab-label");

        Button closeBtn = new Button();
        closeBtn.setGraphic(new FontIcon(Codicons.CLOSE));
        closeBtn.getStyleClass().add("tab-close-button");
        closeBtn.setOnAction(e -> {
            e.consume();
            activeSpecialView = null;
            renderActiveContent();
        });

        tab.getChildren().addAll(icon, label, closeBtn);
        tab.setOnMouseClicked(e -> showSpecialView(kind));
        return tab;
    }

    private VBox buildEmptyStatePane() {
        FontIcon icon = new FontIcon(Codicons.CODE);
        icon.getStyleClass().add("empty-editor-icon");

        Label title = new Label("No Open Editors");
        title.getStyleClass().add("welcome-heading");

        Label subtitle = new Label("Create a new file, open an existing file, or split your workspace.");
        subtitle.getStyleClass().add("welcome-subtitle");

        Button newBtn = new Button("New File (Ctrl+N)");
        newBtn.getStyleClass().add("primary-button");
        newBtn.setOnAction(e -> commandRegistry.execute(StudioCommands.NEW_FILE));

        Button openBtn = new Button("Open File (Ctrl+O)");
        openBtn.getStyleClass().add("header-action-button");
        openBtn.setOnAction(e -> commandRegistry.execute(StudioCommands.OPEN_FILE));

        Button welcomeBtn = new Button("Open Welcome");
        welcomeBtn.getStyleClass().add("header-action-button");
        welcomeBtn.setOnAction(e -> showSpecialView(EditorWorkspacePane.SpecialViewKind.WELCOME));

        HBox buttons = new HBox(10, newBtn, openBtn, welcomeBtn);
        buttons.setAlignment(Pos.CENTER);

        VBox box = new VBox(12, icon, title, subtitle, buttons);
        box.setAlignment(Pos.CENTER);
        box.getStyleClass().add("studio-shell");
        return box;
    }

    private static Codicons iconForLanguage(LanguageMode mode) {
        return switch (mode) {
            case JAVA, C, CPP, PYTHON, JAVASCRIPT, TYPESCRIPT, HTML, CSS, SQL, SHELL, POWERSHELL -> Codicons.FILE_CODE;
            case MARKDOWN -> Codicons.BOOK;
            default -> Codicons.FILE;
        };
    }

    private static String tabTooltipText(DocumentModel doc) {
    String path = doc.filePath() != null
        ? doc.filePath().toString()
        : doc.displayName() + " (not saved to disk)";
    return "File: " + path + "\nStatus: " + (doc.isDirty() ? "Unsaved Changes" : "Saved");
    }

    /** Closes only clean tabs. Dirty tabs are never touched. */
    private void closeSavedDocuments() {
        Window owner = getScene() != null ? getScene().getWindow() : null;
        for (DocumentModel d : new ArrayList<>(groupDocs)) {
            if (!d.isDirty()) {
                host.closeDocumentFromGroup(this, d, owner);
            }
        }
    }
}
