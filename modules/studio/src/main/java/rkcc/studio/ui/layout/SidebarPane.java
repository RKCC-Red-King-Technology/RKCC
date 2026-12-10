package rkcc.studio.ui.layout;

import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import org.kordamp.ikonli.codicons.Codicons;
import org.kordamp.ikonli.javafx.FontIcon;
import rkcc.studio.commands.CommandRegistry;
import rkcc.studio.commands.StudioCommands;
import rkcc.studio.editor.DocumentManager;
import rkcc.studio.editor.DocumentModel;
import rkcc.studio.settings.EditorPreferences;
import rkcc.studio.workspace.WorkspaceService;
import rkcc.studio.workspace.WorkspaceSummary;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * Collapsible, resizable sidebar displaying Explorer, Settings, Extensions quick actions,
 * and honest empty/pending states for upcoming IDE modules.
 */
public final class SidebarPane extends VBox {

    private final Label titleLabel = new Label("EXPLORER");
    private final VBox bodyContainer = new VBox(12);

    private final WorkspaceService workspaceService;
    private final DocumentManager documentManager;
    private final CommandRegistry commandRegistry;
    private final EditorPreferences preferences;
    private final Consumer<DocumentModel> onSelectDocument;
    private final Consumer<Path> onOpenFilePath;
    private final Runnable onCollapse;

    private ActivityRail.Section currentSection = ActivityRail.Section.EXPLORER;
    private String extensionsSummaryText =
        "Discover local VS Code extensions read-only, import JSON inventories, or inspect .vsix packages.";
    private final ScrollPane scroll;
    private final VBox explorerOpenEditorsBox = new VBox(2);
    private final VBox explorerSectionBox = new VBox(6);
    private final VBox searchSectionBox = new VBox(8);
    private ExplorerTreeView explorerTreeView;
    private WorkspaceSearchPane workspaceSearchPane;
    private rkcc.studio.ui.compiler.CompilerDeveloperToolsPane compilerToolsPane;

    public SidebarPane(
        WorkspaceService workspaceService,
        DocumentManager documentManager,
        CommandRegistry commandRegistry,
        EditorPreferences preferences,
        Consumer<DocumentModel> onSelectDocument,
        Consumer<Path> onOpenFilePath,
        Runnable onCollapse
    ) {
        this.workspaceService = Objects.requireNonNull(workspaceService, "workspaceService must not be null");
        this.documentManager = Objects.requireNonNull(documentManager, "documentManager must not be null");
        this.commandRegistry = Objects.requireNonNull(commandRegistry, "commandRegistry must not be null");
        this.preferences = Objects.requireNonNull(preferences, "preferences must not be null");
        this.onSelectDocument = Objects.requireNonNull(onSelectDocument, "onSelectDocument must not be null");
        this.onOpenFilePath = Objects.requireNonNull(onOpenFilePath, "onOpenFilePath must not be null");
        this.onCollapse = Objects.requireNonNull(onCollapse, "onCollapse must not be null");

        getStyleClass().add("sidebar-pane");
        setMinWidth(220);
        setPrefWidth(270);

        titleLabel.getStyleClass().add("sidebar-header-title");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        Button collapseBtn = new Button();
        collapseBtn.setGraphic(new FontIcon(Codicons.CHEVRON_LEFT));
        collapseBtn.getStyleClass().add("icon-action-button");
        collapseBtn.setTooltip(new Tooltip("Collapse Sidebar (Ctrl+B)"));
        collapseBtn.setOnAction(e -> this.onCollapse.run());

        HBox header = new HBox(8, titleLabel, spacer, collapseBtn);
        header.getStyleClass().add("sidebar-header");
        header.setAlignment(Pos.CENTER_LEFT);

        bodyContainer.getStyleClass().add("sidebar-body");

        this.scroll = new ScrollPane(bodyContainer);
        scroll.getStyleClass().add("sidebar-scroll");
        scroll.setFitToWidth(true);
        VBox.setVgrow(scroll, Priority.ALWAYS);

        explorerSectionBox.getStyleClass().add("explorer-pane");
        VBox.setVgrow(explorerSectionBox, Priority.ALWAYS);
        searchSectionBox.setPadding(new javafx.geometry.Insets(10));
        VBox.setVgrow(searchSectionBox, Priority.ALWAYS);

        getChildren().addAll(header, scroll);
        showSection(ActivityRail.Section.EXPLORER);
    }

    public void attachWorkspaceViews(ExplorerTreeView explorerTreeView, WorkspaceSearchPane workspaceSearchPane) {
        this.explorerTreeView = explorerTreeView;
        this.workspaceSearchPane = workspaceSearchPane;
        if (workspaceSearchPane != null) {
            VBox.setVgrow(workspaceSearchPane, Priority.ALWAYS);
            searchSectionBox.getChildren().setAll(workspaceSearchPane);
        }
        rebuildExplorerSectionLayout();
        showSection(currentSection);
    }

    public void attachCompilerToolsPane(rkcc.studio.ui.compiler.CompilerDeveloperToolsPane compilerToolsPane) {
        this.compilerToolsPane = compilerToolsPane;
        if (this.compilerToolsPane != null) {
            VBox.setVgrow(this.compilerToolsPane, Priority.ALWAYS);
        }
        showSection(currentSection);
    }

    public Optional<ExplorerTreeView> explorerTreeView() {
        return Optional.ofNullable(explorerTreeView);
    }

    public void refreshExplorer() {
        if (explorerTreeView != null) {
            explorerTreeView.refreshTree();
        }
    }

    public void revealInExplorer(Path path) {
        if (explorerTreeView != null && path != null) {
            explorerTreeView.revealPath(path);
        }
    }

    public void focusWorkspaceSearch() {
        if (workspaceSearchPane != null) {
            workspaceSearchPane.focusSearchInput();
        }
    }

    public void showSection(ActivityRail.Section section) {
        this.currentSection = Objects.requireNonNull(section, "section must not be null");
        titleLabel.setText(section.label().toUpperCase());
        if (currentSection == ActivityRail.Section.EXPLORER && explorerTreeView != null) {
            getChildren().set(1, explorerSectionBox);
        } else if (currentSection == ActivityRail.Section.SEARCH && workspaceSearchPane != null) {
            getChildren().set(1, searchSectionBox);
        } else if (currentSection == ActivityRail.Section.COMPILER_TOOLS && compilerToolsPane != null) {
            getChildren().set(1, compilerToolsPane);
            compilerToolsPane.refreshAll();
        } else {
            getChildren().set(1, scroll);
        }
        refresh();
    }

    private void rebuildExplorerSectionLayout() {
        explorerSectionBox.getChildren().clear();
        VBox openHeaderBox = new VBox(4);
        openHeaderBox.setPadding(new javafx.geometry.Insets(8, 10, 4, 12));
        Label openEditorsHeading = new Label("OPEN EDITORS");
        openEditorsHeading.getStyleClass().add("sidebar-section-label");
        openHeaderBox.getChildren().addAll(openEditorsHeading, explorerOpenEditorsBox);
        explorerSectionBox.getChildren().add(openHeaderBox);
        if (explorerTreeView != null) {
            VBox.setVgrow(explorerTreeView, Priority.ALWAYS);
            explorerSectionBox.getChildren().add(explorerTreeView);
        }
        refreshOpenEditorsList();
    }

    public void refresh() {
        if (currentSection == ActivityRail.Section.EXPLORER && explorerTreeView != null) {
            refreshOpenEditorsList();
            Path activePath = documentManager.activeDocument().map(DocumentModel::filePath).orElse(null);
            explorerTreeView.setActiveFile(activePath);
            return;
        }
        if (currentSection == ActivityRail.Section.SEARCH && workspaceSearchPane != null) {
            return;
        }
        if (currentSection == ActivityRail.Section.COMPILER_TOOLS && compilerToolsPane != null) {
            compilerToolsPane.refreshAll();
            return;
        }
        bodyContainer.getChildren().clear();
        switch (currentSection) {
            case EXPLORER -> renderExplorer();
            case SEARCH -> renderPendingModule(
                Codicons.SEARCH,
                "Search Across Files",
                "Multi-file workspace search & replace is planned for Milestone 03.",
                "Find in Active File (Ctrl+F)",
                () -> commandRegistry.execute(StudioCommands.FIND)
            );
            case SOURCE_CONTROL -> renderPendingModule(
                Codicons.SOURCE_CONTROL,
                "Source Control (JGit)",
                "Repository status, diffs, and commit workflows are planned for Milestone 05. No fake Git status is displayed.",
                null,
                null
            );
            case RUN_DEBUG -> renderPendingModule(
                Codicons.DEBUG_ALT,
                "Run and Debug",
                "Java, C/C++, and Python run configurations and debugger integration are planned for Milestone 04.",
                null,
                null
            );
            case EXTENSIONS -> renderExtensionsSidebar();
            case COMPILER_TOOLS -> renderPendingModule(
                Codicons.TOOLS,
                "RKCC Compiler Tools",
                "Integration with RKCC compiler modules and JavaCompiler diagnostics is planned for Milestone 03 / Milestone 04.",
                null,
                null
            );
            case SETTINGS -> renderSettingsSidebar();
        }
    }

    private void refreshOpenEditorsList() {
        explorerOpenEditorsBox.getChildren().clear();
        List<DocumentModel> docs = documentManager.openDocuments();
        if (docs.isEmpty()) {
            Label emptyDocs = new Label("No open documents");
            emptyDocs.getStyleClass().add("empty-state-body");
            explorerOpenEditorsBox.getChildren().add(emptyDocs);
            return;
        }
        for (DocumentModel doc : docs) {
            boolean active = documentManager.activeDocument().map(doc::equals).orElse(false);
            Button btn = new Button(doc.displayName() + (doc.isDirty() ? " ●" : ""));
            btn.setMnemonicParsing(false);
            btn.setMaxWidth(Double.MAX_VALUE);
            FontIcon icon = doc.filePath() != null
                ? rkcc.studio.ui.components.FileIconProvider.forFilePath(doc.filePath())
                : new FontIcon(Codicons.FILE_CODE);
            btn.setGraphic(icon);
            btn.getStyleClass().addAll("sidebar-item-button", active ? "sidebar-item-active" : "sidebar-item-idle");
            btn.setOnAction(e -> onSelectDocument.accept(doc));
            explorerOpenEditorsBox.getChildren().add(btn);
        }
    }

    private void renderExplorer() {
        Label openEditorsHeading = new Label("OPEN EDITORS");
        openEditorsHeading.getStyleClass().add("sidebar-section-label");
        bodyContainer.getChildren().add(openEditorsHeading);

        List<DocumentModel> docs = documentManager.openDocuments();
        if (docs.isEmpty()) {
            Label emptyDocs = new Label("No open documents");
            emptyDocs.getStyleClass().add("empty-state-body");
            bodyContainer.getChildren().add(emptyDocs);
        } else {
            VBox openList = new VBox(2);
            for (DocumentModel doc : docs) {
                boolean active = documentManager.activeDocument().map(doc::equals).orElse(false);
                Button btn = new Button(doc.displayName() + (doc.isDirty() ? " ●" : ""));
                btn.setMaxWidth(Double.MAX_VALUE);
                btn.setGraphic(new FontIcon(Codicons.FILE_CODE));
                btn.getStyleClass().addAll("sidebar-item-button", active ? "sidebar-item-active" : "sidebar-item-idle");
                btn.setOnAction(e -> onSelectDocument.accept(doc));
                openList.getChildren().add(btn);
            }
            bodyContainer.getChildren().add(openList);
        }

        Label folderHeading = new Label("WORKSPACE FOLDER");
        folderHeading.getStyleClass().add("sidebar-section-label");
        VBox.setMargin(folderHeading, new javafx.geometry.Insets(8, 0, 0, 0));
        bodyContainer.getChildren().add(folderHeading);

        Optional<WorkspaceSummary> workspace = workspaceService.activeWorkspace();
        if (workspace.isEmpty()) {
            Label noFolder = new Label("No folder opened. Full workspace tree arrives in Milestone 03.");
            noFolder.getStyleClass().add("empty-state-body");
            noFolder.setWrapText(true);

            Button openFolderBtn = new Button("Open Folder...");
            openFolderBtn.getStyleClass().add("primary-button");
            openFolderBtn.setMaxWidth(Double.MAX_VALUE);
            openFolderBtn.setOnAction(e -> commandRegistry.execute(StudioCommands.OPEN_FOLDER));

            bodyContainer.getChildren().addAll(noFolder, openFolderBtn);
            return;
        }

        WorkspaceSummary summary = workspace.get();
        Label rootLabel = new Label(summary.name());
        rootLabel.getStyleClass().add("action-row-title");
        bodyContainer.getChildren().add(rootLabel);

        try {
            List<Path> children = workspaceService.listImmediateEntries(summary.rootPath());
            VBox entriesList = new VBox(2);
            for (Path child : children) {
                boolean isDir = Files.isDirectory(child);
                String name = child.getFileName() != null ? child.getFileName().toString() : child.toString();
                Button row = new Button(name);
                row.setMaxWidth(Double.MAX_VALUE);
                row.setGraphic(new FontIcon(isDir ? Codicons.FOLDER : Codicons.FILE));
                row.getStyleClass().addAll("sidebar-item-button", "sidebar-item-idle");
                if (isDir) {
                    row.setTooltip(new Tooltip("Subfolder browsing planned for Milestone 03"));
                    row.setDisable(true);
                } else {
                    row.setOnAction(e -> onOpenFilePath.accept(child));
                }
                entriesList.getChildren().add(row);
            }
            bodyContainer.getChildren().add(entriesList);
        } catch (IOException ex) {
            Label err = new Label("Unable to list folder: " + ex.getMessage());
            err.getStyleClass().add("empty-state-body");
            err.setWrapText(true);
            bodyContainer.getChildren().add(err);
        }
    }

    public void setExtensionsSummaryText(String summaryText) {
        this.extensionsSummaryText = (summaryText == null || summaryText.isBlank())
            ? "Discover local VS Code extensions read-only, import JSON inventories, or inspect .vsix packages."
            : summaryText;
        if (currentSection == ActivityRail.Section.EXTENSIONS) {
            showSection(ActivityRail.Section.EXTENSIONS);
        }
    }

    private void renderExtensionsSidebar() {
        Label info = new Label(extensionsSummaryText);
        info.getStyleClass().add("empty-state-body");
        info.setWrapText(true);

        Button installVsixBtn = new Button("Install from VSIX...");
        installVsixBtn.getStyleClass().add("primary-button");
        installVsixBtn.setMaxWidth(Double.MAX_VALUE);
        installVsixBtn.setOnAction(e -> commandRegistry.execute(StudioCommands.EXTENSIONS_INSTALL_VSIX));

        Button importLocalBtn = new Button("Import Selected Local Extension");
        importLocalBtn.getStyleClass().add("secondary-button");
        importLocalBtn.setMaxWidth(Double.MAX_VALUE);
        importLocalBtn.setOnAction(e -> commandRegistry.execute(StudioCommands.EXTENSIONS_IMPORT_LOCAL));

        Button installedBtn = new Button("Installed Extensions");
        installedBtn.getStyleClass().add("secondary-button");
        installedBtn.setMaxWidth(Double.MAX_VALUE);
        installedBtn.setOnAction(e -> commandRegistry.execute(StudioCommands.EXTENSIONS_INSTALLED));

        Button discoverBtn = new Button("Discover Local Extensions");
        discoverBtn.getStyleClass().add("secondary-button");
        discoverBtn.setMaxWidth(Double.MAX_VALUE);
        discoverBtn.setOnAction(e -> commandRegistry.execute(StudioCommands.EXTENSIONS_DISCOVER));

        Button hubBtn = new Button("Open Extensions Hub");
        hubBtn.getStyleClass().add("secondary-button");
        hubBtn.setMaxWidth(Double.MAX_VALUE);
        hubBtn.setOnAction(e -> commandRegistry.execute(StudioCommands.OPEN_EXTENSIONS));

        Button themesBtn = new Button("Manage Extension Themes...");
        themesBtn.getStyleClass().add("secondary-button");
        themesBtn.setMaxWidth(Double.MAX_VALUE);
        themesBtn.setOnAction(e -> commandRegistry.execute(StudioCommands.EXTENSIONS_MANAGE_THEMES));

        Button inspectVsixBtn = new Button("Inspect VSIX Package...");
        inspectVsixBtn.getStyleClass().add("secondary-button");
        inspectVsixBtn.setMaxWidth(Double.MAX_VALUE);
        inspectVsixBtn.setOnAction(e -> commandRegistry.execute(StudioCommands.EXTENSIONS_INSPECT_VSIX));

        Button dirBtn = new Button("Open Extension Storage Folder");
        dirBtn.getStyleClass().add("secondary-button");
        dirBtn.setMaxWidth(Double.MAX_VALUE);
        dirBtn.setOnAction(e -> commandRegistry.execute(StudioCommands.EXTENSIONS_OPEN_DIRECTORY));

        bodyContainer.getChildren().addAll(
            info,
            installVsixBtn,
            importLocalBtn,
            installedBtn,
            discoverBtn,
            hubBtn,
            themesBtn,
            inspectVsixBtn,
            dirBtn
        );
    }

    private void renderSettingsSidebar() {
        CheckBox wrapCheck = new CheckBox("Word Wrap");
        wrapCheck.getStyleClass().add("studio-checkbox");
        wrapCheck.selectedProperty().bindBidirectional(preferences.wordWrapProperty());

        CheckBox autoSaveCheck = new CheckBox("Auto Save");
        autoSaveCheck.getStyleClass().add("studio-checkbox");
        autoSaveCheck.selectedProperty().bindBidirectional(preferences.autoSaveProperty());

        Label fontLabel = new Label("Font Size: " + (int) preferences.fontSize() + " px");
        fontLabel.getStyleClass().add("empty-state-body");
        preferences.fontSizeProperty().addListener((obs, o, n) ->
            fontLabel.setText("Font Size: " + n.intValue() + " px"));

        Button zoomOut = new Button("-");
        zoomOut.getStyleClass().add("header-action-button");
        zoomOut.setOnAction(e -> commandRegistry.execute(StudioCommands.ZOOM_OUT));

        Button zoomReset = new Button("Reset");
        zoomReset.getStyleClass().add("header-action-button");
        zoomReset.setOnAction(e -> commandRegistry.execute(StudioCommands.ZOOM_RESET));

        Button zoomIn = new Button("+");
        zoomIn.getStyleClass().add("header-action-button");
        zoomIn.setOnAction(e -> commandRegistry.execute(StudioCommands.ZOOM_IN));

        HBox zoomRow = new HBox(6, zoomOut, zoomReset, zoomIn);

        Button openFullSettings = new Button("Open Full Settings View");
        openFullSettings.getStyleClass().add("primary-button");
        openFullSettings.setMaxWidth(Double.MAX_VALUE);
        openFullSettings.setOnAction(e -> commandRegistry.execute(StudioCommands.OPEN_SETTINGS));

        bodyContainer.getChildren().addAll(
            wrapCheck,
            autoSaveCheck,
            fontLabel,
            zoomRow,
            openFullSettings
        );
    }

    private void renderPendingModule(
        Codicons icon,
        String heading,
        String body,
        String actionLabel,
        Runnable action
    ) {
        FontIcon graphic = new FontIcon(icon);
        graphic.getStyleClass().add("empty-state-icon");

        Label title = new Label(heading);
        title.getStyleClass().add("empty-state-title");
        title.setWrapText(true);

        Label desc = new Label(body);
        desc.getStyleClass().add("empty-state-body");
        desc.setWrapText(true);

        VBox box = new VBox(8, graphic, title, desc);
        box.getStyleClass().add("surface-panel");

        if (actionLabel != null && action != null) {
            Button btn = new Button(actionLabel);
            btn.getStyleClass().add("primary-button");
            btn.setMaxWidth(Double.MAX_VALUE);
            btn.setOnAction(e -> action.run());
            box.getChildren().add(btn);
        }
        bodyContainer.getChildren().add(box);
    }
}
