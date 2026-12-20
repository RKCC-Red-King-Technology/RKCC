package rkcc.studio.ui;

import javafx.application.Platform;
import javafx.geometry.Orientation;
import javafx.scene.control.Alert;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ChoiceDialog;
import javafx.scene.control.SplitPane;
import javafx.scene.input.TransferMode;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.DirectoryChooser;
import javafx.stage.FileChooser;
import javafx.stage.Stage;
import rkcc.studio.app.StudioApplication;
import rkcc.studio.app.StudioMetadata;
import rkcc.studio.commands.CommandRegistry;
import rkcc.studio.commands.StudioCommand;
import rkcc.studio.commands.StudioCommands;
import rkcc.studio.language.StructureNavigator;
import rkcc.studio.compiler.acceleration.AccelerationConfiguration;
import rkcc.studio.compiler.benchmark.BenchmarkRequest;
import rkcc.studio.compiler.benchmark.CompilationMetrics;
import rkcc.studio.compiler.capabilities.CompilerCapabilities;
import rkcc.studio.compiler.capabilities.OptimizationLevel;
import rkcc.studio.compiler.diagnostics.CompilerDiagnostic;
import rkcc.studio.compiler.execution.CompilationResult;
import rkcc.studio.compiler.optimization.OptimizationConfiguration;
import rkcc.studio.ui.compiler.CompilerDeveloperToolsPane;
import rkcc.studio.ui.compiler.CompilerExplorerPane;
import rkcc.studio.ui.compiler.CompilerToolbar;
import rkcc.studio.ui.compiler.DeveloperDockCompilerTabs;
import rkcc.studio.ui.compiler.NewJavaProjectDialog;
import rkcc.studio.editor.DocumentManager;
import rkcc.studio.editor.DocumentModel;
import rkcc.studio.editor.LineEnding;
import rkcc.studio.extensions.ExtensionEntry;
import rkcc.studio.services.NotificationService;
import rkcc.studio.services.ServiceRegistry;
import rkcc.studio.settings.EditorPreferences;
import rkcc.studio.settings.SessionState;
import rkcc.studio.settings.StudioSettings;
import rkcc.studio.ui.components.BreadcrumbBar;
import rkcc.studio.ui.components.CommandPaletteOverlay;
import rkcc.studio.ui.components.LanguagePickerOverlay;
import rkcc.studio.ui.components.QuickFileSearchOverlay;
import rkcc.studio.ui.components.SymbolPickerOverlay;
import rkcc.studio.ui.components.SnippetPickerOverlay;
import rkcc.studio.ui.components.StatusBar;
import rkcc.studio.ui.components.ToastNotificationPane;
import rkcc.studio.ui.editor.RichTextEditorSurface;
import rkcc.studio.ui.layout.ActivityRail;
import rkcc.studio.ui.layout.DeveloperDock;
import rkcc.studio.ui.layout.ExplorerTreeView;
import rkcc.studio.ui.layout.SidebarPane;
import rkcc.studio.ui.layout.StudioMenuBar;
import rkcc.studio.ui.layout.WorkspaceHeader;
import rkcc.studio.ui.layout.WorkspaceSearchPane;
import rkcc.studio.workspace.FileDocumentData;
import rkcc.studio.workspace.FileWatcherService;
import rkcc.studio.workspace.RecentEntry;
import rkcc.studio.workspace.WorkspaceModel;
import rkcc.studio.workspace.WorkspaceSummary;
import rkcc.studio.editor.NavigationHistory;
import rkcc.studio.search.WorkspaceSearchService;
import rkcc.studio.ui.components.KeyboardShortcutsOverlay;
import java.util.ArrayList;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import javafx.concurrent.Task;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.Region;

/**
 * Complete Midnight Violet IDE shell coordinating menus, activity rail, collapsible/resizable
 * sidebar & developer dock, multi-tab RichTextFX workspace, Command Palette, and StatusBar.
 */
public final class MainShell extends StackPane {

    private final Stage stage;
    private final ServiceRegistry services;
    private final DocumentManager documentManager;
    private final NotificationService notifications;

    private final StudioMenuBar menuBar;
    private final WorkspaceHeader header;
    private final CompilerToolbar compilerToolbar;
    private final ActivityRail activityRail;
    private final SidebarPane sidebarPane;
    private final DeveloperDock developerDock;
    private final DeveloperDockCompilerTabs dockCompilerTabs;
    private final CompilerExplorerPane compilerExplorerPane;
    private final CompilerDeveloperToolsPane compilerToolsPane;
    private final EditorWorkspacePane editorWorkspace;
    private final WelcomeView welcomeView;
    private final ExtensionsHubView extensionsHubView;
    private final SettingsView settingsView;
    private final StatusBar statusBar;
    private final BreadcrumbBar breadcrumbBar;
    private final ExplorerTreeView explorerTreeView;
    private final WorkspaceSearchPane workspaceSearchPane;
    private final CommandPaletteOverlay commandPalette;
    private final QuickFileSearchOverlay quickFileSearchOverlay;
    private final LanguagePickerOverlay languagePickerOverlay;
    private final SnippetPickerOverlay snippetPickerOverlay;
    private final SymbolPickerOverlay symbolPickerOverlay;
    private final KeyboardShortcutsOverlay shortcutsOverlay;
    private final FileWatcherService fileWatcherService;
    private final NavigationHistory navigationHistory = new NavigationHistory();

    private final ToastNotificationPane toastPane = new ToastNotificationPane();
    private boolean quietSave = false;

    private final Set<Path> suppressedWatchPaths = Collections.synchronizedSet(new HashSet<>());
    private final ScheduledExecutorService watchSuppressionScheduler = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "rkcc-watch-suppression");
        t.setDaemon(true);
        return t;
    });

    private final SplitPane horizontalSplit = new SplitPane();
    private final SplitPane verticalSplit = new SplitPane();
    private final SplitPane editorExplorerSplit = new SplitPane();

    private boolean sidebarVisible = true;
    private boolean dockVisible = false;
    private boolean compilerExplorerVisible = false;
    private double savedSidebarDivider = 0.23;
    private double savedDockDivider = 0.68;
    private double savedExplorerDivider = 0.64;
    private boolean navigatingFromHistory = false;
    private List<CompilerDiagnostic> latestDiagnostics = List.of();
    private Path latestCompiledFile;
    private static final long LARGE_FILE_BYTES = 2L * 1024 * 1024;
    private static final long SHOW_LOADING_BYTES = 256L * 1024; // smaller files load silently
    private final Set<Path> pendingLoads = new HashSet<>();
    private final ExecutorService fileLoadExecutor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "rkcc-file-loader");
        t.setDaemon(true);
        return t;
    });

    public MainShell(Stage stage, ServiceRegistry services) {
        this.stage = stage;
        this.services = services;
        this.documentManager = services.documentManager();
        this.notifications = services.notificationService();

        getStyleClass().add("studio-shell");

        this.statusBar = new StatusBar();
        this.statusBar.setOnLanguageClicked(this::openLanguagePicker);
        notifications.setStatusSink((level, msg) -> statusBar.setStatus(mapLevel(level), msg));

        notifications.setToastSink(toast -> {
        if (Platform.isFxApplicationThread()) {
            toastPane.show(toast);
        } else {
            Platform.runLater(() -> toastPane.show(toast));
        }
    });

        this.welcomeView = new WelcomeView(
            this::newFileAction,
            this::openFileAction,
            this::openFolderAction,
            this::closeActiveFolder,
            this::clearRecentProjects,
            this::openRecentEntry
        );
        this.extensionsHubView = new ExtensionsHubView(
            services.extensionCatalogService(),
            notifications,
            services.preferences()
        );
        this.settingsView = new SettingsView(services.preferences(), services.themeManager());
        this.settingsView.setCompilerSettingsAction(() -> openSidebarSection(ActivityRail.Section.COMPILER_TOOLS));

        this.editorWorkspace = new EditorWorkspacePane(
            documentManager,
            services.preferences(),
            services.commandRegistry(),
            services.languageDetector(),
            services.highlightingService(),
            services.snippetRegistry(),
            this::syncShellState,
            this::saveDocument,
            this::handleAutoSaveOnFocusLoss,
            msg -> notifications.notify(NotificationService.Level.INFO, msg)
        );

        this.sidebarPane = new SidebarPane(
            services.workspaceService(),
            documentManager,
            services.commandRegistry(),
            services.preferences(),
            editorWorkspace::openOrSelectDocument,
            this::openFilePath,
            this::toggleSidebar
        );
        this.breadcrumbBar = new BreadcrumbBar(
            this::openFilePath,
            path -> {
                openSidebarSection(ActivityRail.Section.EXPLORER);
                sidebarPane.revealInExplorer(path);
            }
        );
        this.editorWorkspace.attachBreadcrumbBar(breadcrumbBar);

        this.explorerTreeView = new ExplorerTreeView(
            services.workspaceManager(),
            services.fileOperationService(),
            services.preferences(),
            createExplorerHost()
        );
        this.workspaceSearchPane = new WorkspaceSearchPane(
            services.workspaceSearchService(),
            services.workspaceManager(),
            this::openSearchMatch
        );

        this.workspaceSearchPane.setOpenBufferAdapter(createOpenBufferAdapter());
        this.sidebarPane.attachWorkspaceViews(explorerTreeView, workspaceSearchPane);

        this.developerDock = new DeveloperDock(notifications, this::toggleDeveloperDock);
        this.dockCompilerTabs = new DeveloperDockCompilerTabs(
            services.compilerService(),
            notifications,
            this::currentWorkspaceRootOrNull,
            this::navigateToFileLocation
        );
        this.developerDock.attachCompilerTabs(dockCompilerTabs);
        dockCompilerTabs.setOnConfigureToolchain(() -> openSidebarSection(ActivityRail.Section.COMPILER_TOOLS));

        this.compilerExplorerPane = new CompilerExplorerPane(
            services.compilerService(),
            notifications,
            this::openFilePath,
            this::openTextInspectionTab,
            this::navigateToFileLocation,
            () -> setCompilerExplorerVisible(false)
        );

        this.compilerToolbar = new CompilerToolbar(services.compilerService(), services.commandRegistry());
        this.compilerToolsPane = new CompilerDeveloperToolsPane(
            services.compilerService(),
            notifications,
            () -> activeEditorDoc().map(DocumentModel::filePath).orElse(null),
            this::currentWorkspaceRootOrNull,
            () -> {
                compilerToolbar.refreshStates();
                syncShellState();
            }
        );
        this.sidebarPane.attachCompilerToolsPane(compilerToolsPane);
        this.welcomeView.setCompilerActions(
            this::newJavaProjectAction,
            () -> openSidebarSection(ActivityRail.Section.COMPILER_TOOLS)
        );
        this.welcomeView.setQuickStartActions(
            this::createJavaFileAction,
            this::openSampleJavaAction,
            this::openShortcutsOverlay
        );
        this.activityRail = new ActivityRail(this::handleActivityRailSelection);

        this.menuBar = new StudioMenuBar(
            services.commandRegistry(),
            services.shortcutManager(),
            services.workspaceService(),
            services.preferences(),
            this::openRecentEntry
        );
        this.header = new WorkspaceHeader(
            menuBar,
            this::openCommandPalette,
            this::toggleSidebar,
            this::toggleDeveloperDock,
            this::closeActiveFolder,
            () -> stage.setFullScreen(false)
        );
        this.commandPalette = new CommandPaletteOverlay(
            services.commandRegistry(),
            () -> editorWorkspace.activeEditorSurface().ifPresent(RichTextEditorSurface::requestEditorFocus)
        );
        this.quickFileSearchOverlay = new QuickFileSearchOverlay(
            services.quickFileSearchService(),
            () -> services.workspaceManager().currentWorkspace(),
            () -> services.preferences().isShowHiddenFiles(),
            this::openFilePath,
            () -> editorWorkspace.activeEditorSurface().ifPresent(RichTextEditorSurface::requestEditorFocus)
        );
        this.languagePickerOverlay = new LanguagePickerOverlay(
            services.languageRegistry(),
            () -> activeEditorDoc()
                .map(doc -> services.languageDetector().detect(doc.filePath(), doc.currentText(), null))
                .orElse(services.languageRegistry().plainText()),
            this::applySelectedLanguageOverride,
            () -> editorWorkspace.activeEditorSurface().ifPresent(RichTextEditorSurface::requestEditorFocus)
        );
        this.snippetPickerOverlay = new SnippetPickerOverlay(
            services.snippetRegistry(),
            () -> activeSurface().map(s -> s.activeLanguage().id()).orElse("plaintext"),
            snippet -> activeSurface().ifPresent(s -> s.insertSnippet(snippet)),
            () -> editorWorkspace.activeEditorSurface().ifPresent(RichTextEditorSurface::requestEditorFocus)
        );

        this.symbolPickerOverlay = new SymbolPickerOverlay(
            this::goToSymbol, // or your jump-to-symbol method
            () -> editorWorkspace.activeEditorSurface().ifPresent(RichTextEditorSurface::requestEditorFocus)
        );
        this.shortcutsOverlay = new KeyboardShortcutsOverlay(
            this::collectShortcutEntries,
            () -> editorWorkspace.activeEditorSurface().ifPresent(RichTextEditorSurface::requestEditorFocus)
        );
        this.fileWatcherService = createFileWatcher();

        stage.fullScreenProperty().addListener((obs, wasFull, isFull) -> {
            header.setFullScreen(isFull);
            syncShellState();
        });

        editorExplorerSplit.setOrientation(Orientation.HORIZONTAL);
        editorExplorerSplit.getStyleClass().add("studio-split-pane");
        editorExplorerSplit.getItems().add(editorWorkspace);

        verticalSplit.setOrientation(Orientation.VERTICAL);
        verticalSplit.getStyleClass().add("studio-split-pane");
        verticalSplit.getItems().add(editorExplorerSplit);

        horizontalSplit.setOrientation(Orientation.HORIZONTAL);
        horizontalSplit.getStyleClass().add("studio-split-pane");
        horizontalSplit.getItems().addAll(sidebarPane, verticalSplit);
        horizontalSplit.setDividerPositions(savedSidebarDivider);
        SplitPane.setResizableWithParent(sidebarPane, false);

        HBox workbenchRow = new HBox(activityRail, horizontalSplit);
        HBox.setHgrow(horizontalSplit, Priority.ALWAYS);

        ScrollPane toolbarScroll = new ScrollPane(compilerToolbar);

        toolbarScroll.setFitToWidth(true);
        toolbarScroll.setFitToHeight(false);

        toolbarScroll.setPrefViewportHeight(44);
        toolbarScroll.setMinHeight(Region.USE_PREF_SIZE);
        toolbarScroll.setMaxHeight(Region.USE_PREF_SIZE);

        toolbarScroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.AS_NEEDED);
        toolbarScroll.setVbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        toolbarScroll.getStyleClass().add("compiler-toolbar-scroll");

        VBox topHeaderStack = new VBox(header, toolbarScroll);
        topHeaderStack.setSpacing(0);

        BorderPane mainLayout = new BorderPane();
        mainLayout.setTop(topHeaderStack);
        mainLayout.setCenter(workbenchRow);
        mainLayout.setBottom(statusBar);

        getChildren().addAll(mainLayout, commandPalette, quickFileSearchOverlay, languagePickerOverlay, snippetPickerOverlay, symbolPickerOverlay, shortcutsOverlay, toastPane);

                
        // sceneProperty().addListener((obs, oldScene, newScene) -> {
        //     if (newScene != null) {
        //         newScene.addEventFilter(javafx.scene.input.KeyEvent.KEY_PRESSED, e -> {
        //             if (e.getCode() == javafx.scene.input.KeyCode.F11) {
        //                 stage.setFullScreen(!stage.isFullScreen());
        //                 e.consume();
        //             }
        //         });
        //     }
        // });

        configureExternalDropTarget();
        services.workspaceManager().addWorkspaceListener(this::onWorkspaceModelChanged);
        registerAllCommands();
        bindPreferenceListeners();
        editorWorkspace.attachSpecialViews(welcomeView, extensionsHubView, settingsView);
        services.extensionDiscoveryService().registry().addListener(inv ->
            Platform.runLater(this::updateExtensionsSidebarSummary));
        services.extensionDiscoveryService().installedRegistry().addListener(list ->
            Platform.runLater(() -> {
                updateExtensionsSidebarSummary();
                settingsView.refreshThemeChoices();
                syncShellState();
            }));
        services.languageRegistry().addChangeListener(() ->
            Platform.runLater(() -> {
                editorWorkspace.refreshLanguageModes();
                syncShellState();
            }));
        services.extensionDiscoveryService().restorePersistedInventoryIfPresent();
        List<String> initialRestoreWarnings = services.extensionDiscoveryService()
            .restoreInstalledExtensionsOnStartup(services.preferences().selectedThemeId());
        settingsView.refreshThemeChoices();
        updateExtensionsSidebarSummary();
        services.compilerService().addCompilationListener(res ->
            Platform.runLater(() -> {
                latestCompiledFile = res.sourceFile();
                latestDiagnostics = res.diagnostics();
                editorWorkspace.applyDiagnostics(res.sourceFile(), res.diagnostics());
                dockCompilerTabs.onCompilationCompleted(res);
                compilerExplorerPane.updateFromCompilation(res, services.compilerService().activeCapabilities());
                if (res.assemblyText() != null || !res.tokens().isEmpty() || res.astRoot() != null) {
                    setCompilerExplorerVisible(true);
                }
                if (!res.diagnostics().isEmpty()) {
                    openDockTab(DeveloperDock.DockTab.PROBLEMS);
                } else {
                    openDockTab(DeveloperDock.DockTab.DEBUG_CONSOLE);
                }
                notifications.notify(
                    res.success() ? NotificationService.Level.SUCCESS : NotificationService.Level.ERROR,
                    res.summaryMessage()
                );
                announceCompilation(res);
                compilerToolbar.refreshStates();
                syncShellState();
            }));
        services.compilerService().addExecutionListener(exec ->
            Platform.runLater(() -> {
                dockCompilerTabs.onExecutionCompleted(exec);
                openDockTab(DeveloperDock.DockTab.DEBUG_CONSOLE);
                notifications.notify(
                    exec.success() ? NotificationService.Level.SUCCESS : NotificationService.Level.ERROR,
                    exec.summaryMessage()
                );
                compilerToolbar.refreshStates();
                syncShellState();
            }));
        services.compilerService().addBenchmarkListener(bench ->
            Platform.runLater(() -> {
                dockCompilerTabs.onBenchmarkCompleted(bench);
                openDockTab(DeveloperDock.DockTab.BENCHMARKS);
                notifications.notify(
                    bench.success() ? NotificationService.Level.SUCCESS : NotificationService.Level.ERROR,
                    bench.statusMessage()
                );
                compilerToolbar.refreshStates();
                syncShellState();
            }));
        refreshRecentProjects();
        syncShellState();
        notifications.notify(
            NotificationService.Level.SUCCESS,
            StudioMetadata.APP_NAME + " " + StudioMetadata.APP_VERSION + " ready"
        );
        for (String warning : initialRestoreWarnings) {
            notifications.notify(NotificationService.Level.WARNING, warning);
        }
    }

    public ServiceRegistry services() {
        return services;
    }

    public boolean isEditorFocused() {
        return editorWorkspace.activeEditorSurface()
            .map(RichTextEditorSurface::isEditorFocused)
            .orElse(false);
    }

    public boolean isExplorerFocused() {
        return explorerTreeView != null && explorerTreeView.isTreeFocused();
    }

    public boolean confirmWindowClose() {
        SessionState snapshot = captureSessionState();
        if (!editorWorkspace.closeAllDocuments(stage)) {
            return false;
        }
        try {
            services.sessionPersistenceService().save(snapshot);
        } catch (IOException ignored) {
        }
        workspaceSearchPane.cancelActiveSearch();
        if (fileWatcherService != null) {
            fileWatcherService.close();
        }
        services.compilerService().shutdown();
        watchSuppressionScheduler.shutdownNow();
        fileLoadExecutor.shutdownNow();
        return true;
    }

    public void restoreSessionOnStartup(Stage targetStage, boolean restoreWorkspaceAndFiles) {
        SessionState state = services.sessionPersistenceService().load(StudioSettings.defaults());
        applyPersistedPreferences(state);
        List<String> restoreWarnings = services.extensionDiscoveryService()
            .restoreInstalledExtensionsOnStartup(state.editorPrefs().selectedThemeId());
        settingsView.refreshThemeChoices();
        updateExtensionsSidebarSummary();
        for (String warning : restoreWarnings) {
            notifications.notify(NotificationService.Level.WARNING, warning);
        }
        if (targetStage != null && state.windowWidth() >= 640 && state.windowHeight() >= 480) {
            targetStage.setWidth(state.windowWidth());
            targetStage.setHeight(state.windowHeight());
            targetStage.setMaximized(state.windowMaximized());
        }
        if (restoreWorkspaceAndFiles) {
            Platform.runLater(() -> restoreSessionWorkspaceIfIdle(state));
        }
    }

    public void onChordArmed() {
        statusBar.setStatus(StatusBar.StatusLevel.WARNING, "(Ctrl+K) was pressed. Waiting for second key of chord...");
    }

    public void onChordCleared() {
        statusBar.setStatus(StatusBar.StatusLevel.READY, "Ready");
    }

    private void bindPreferenceListeners() {
        services.preferences().focusModeProperty().addListener((obs, oldVal, focus) -> {
            if (Boolean.TRUE.equals(focus)) {
                setSidebarVisible(false);
                setDockVisible(false);
                notifications.notify(NotificationService.Level.INFO, "Focus Mode enabled");
            } else {
                setSidebarVisible(true);
                notifications.notify(NotificationService.Level.INFO, "Focus Mode disabled");
            }
            syncShellState();
        });
        services.preferences().tabWidthProperty().addListener((obs, o, n) -> syncShellState());
        services.preferences().insertSpacesProperty().addListener((obs, o, n) -> syncShellState());
        services.preferences().selectedThemeIdProperty().addListener((obs, oldId, newId) -> {
            if (getScene() != null) {
                services.themeManager().apply(getScene(), newId);
            } else {
                services.themeManager().setActiveThemeId(newId);
            }
        });
        services.themeManager().activeThemeIdProperty().addListener((obs, oldId, newId) -> {
            if (newId != null && !newId.equals(services.preferences().selectedThemeId())) {
                services.preferences().setSelectedThemeId(newId);
            }
            Platform.runLater(settingsView::refreshThemeChoices);
        });
    }

    private void registerAllCommands() {
        CommandRegistry reg = services.commandRegistry();
        var shortcuts = services.shortcutManager();

        // File commands
        reg.register(cmd(StudioCommands.NEW_FILE, "File", "New File", "Create a new untitled editing buffer",
            shortcuts.displayTextFor(StudioCommands.NEW_FILE), () -> true, this::newFileAction));
        reg.register(cmd(StudioCommands.NEW_WINDOW, "File", "New Window", "Open an additional RKCC Studio window",
            "", () -> true, StudioApplication::openNewWindow));
        reg.register(cmd(StudioCommands.OPEN_FILE, "File", "Open File...", "Open a UTF-8 file from disk",
            shortcuts.displayTextFor(StudioCommands.OPEN_FILE), () -> true, this::openFileAction));
        reg.register(cmd(StudioCommands.OPEN_FOLDER, "File", "Open Folder...", "Open a workspace directory",
            shortcuts.displayTextFor(StudioCommands.OPEN_FOLDER), () -> true, this::openFolderAction));
        reg.register(cmd(StudioCommands.ADD_FOLDER_TO_WORKSPACE, "File", "Add Folder to Workspace...",
            "Add an additional folder root to the active workspace",
            "", () -> true, this::addFolderAction));
        reg.register(cmd(StudioCommands.SAVE, "File", "Save", "Save the active document",
            shortcuts.displayTextFor(StudioCommands.SAVE),
            () -> activeEditorDoc().isPresent(), this::saveActiveDocument));
        reg.register(cmd(StudioCommands.SAVE_AS, "File", "Save As...", "Save the active document to a new path",
            shortcuts.displayTextFor(StudioCommands.SAVE_AS),
            () -> activeEditorDoc().isPresent(), this::saveActiveDocumentAs));
        reg.register(cmd(StudioCommands.SAVE_ALL, "File", "Save All", "Save all modified file-backed documents",
            "Ctrl+K, S",
            () -> documentManager.openDocuments().stream().anyMatch(DocumentModel::isDirty),
            this::saveAllDocuments));
        reg.register(cmd(StudioCommands.TOGGLE_AUTO_SAVE, "File", "Toggle Auto Save", "Automatically save file-backed buffers on focus loss",
            "", () -> true, () -> {
                services.preferences().setAutoSave(!services.preferences().isAutoSave());
                syncShellState();
            }));
        reg.register(cmd(StudioCommands.CLOSE_EDITOR, "File", "Close Editor", "Close the active editor tab",
            shortcuts.displayTextFor(StudioCommands.CLOSE_EDITOR),
            () -> activeEditorDoc().isPresent(),
            () -> activeEditorDoc().ifPresent(doc -> editorWorkspace.closeDocumentWithConfirmation(doc, stage))));
        reg.register(cmd(StudioCommands.CLOSE_FOLDER, "File", "Close Folder", "Close the active workspace folder",
            "", () -> !services.workspaceManager().currentWorkspace().isEmpty(), this::closeActiveFolder));
        reg.register(cmd(StudioCommands.EXIT, "File", "Exit", "Close RKCC Studio",
            "", () -> true, () -> {
                if (confirmWindowClose()) {
                    stage.close();
                }
            }));

        // Edit & Selection commands
        reg.register(cmd(StudioCommands.UNDO, "Edit", "Undo", "Undo the last text edit",
            shortcuts.displayTextFor(StudioCommands.UNDO),
            () -> activeSurface().map(RichTextEditorSurface::canUndo).orElse(false),
            () -> activeSurface().ifPresent(RichTextEditorSurface::undo)));
        reg.register(cmd(StudioCommands.REDO, "Edit", "Redo", "Redo the last undone edit",
            "Ctrl+Y",
            () -> activeSurface().map(RichTextEditorSurface::canRedo).orElse(false),
            () -> activeSurface().ifPresent(RichTextEditorSurface::redo)));
        reg.register(cmd(StudioCommands.CUT, "Edit", "Cut", "Cut selection to system clipboard",
            shortcuts.displayTextFor(StudioCommands.CUT),
            () -> activeSurface().map(RichTextEditorSurface::hasSelection).orElse(false),
            () -> activeSurface().ifPresent(RichTextEditorSurface::cut)));
        reg.register(cmd(StudioCommands.COPY, "Edit", "Copy", "Copy selection to system clipboard",
            shortcuts.displayTextFor(StudioCommands.COPY),
            () -> activeSurface().map(RichTextEditorSurface::hasSelection).orElse(false),
            () -> activeSurface().ifPresent(RichTextEditorSurface::copy)));
        reg.register(cmd(StudioCommands.PASTE, "Edit", "Paste", "Paste text from system clipboard",
            shortcuts.displayTextFor(StudioCommands.PASTE),
            () -> activeSurface().isPresent(),
            () -> activeSurface().ifPresent(RichTextEditorSurface::paste)));
        reg.register(cmd(StudioCommands.SELECT_ALL, "Edit", "Select All", "Select all text in active editor",
            shortcuts.displayTextFor(StudioCommands.SELECT_ALL),
            () -> activeSurface().isPresent(),
            () -> activeSurface().ifPresent(RichTextEditorSurface::selectAll)));
        reg.register(cmd(StudioCommands.FIND, "Edit", "Find", "Search within the active document",
            shortcuts.displayTextFor(StudioCommands.FIND),
            () -> activeSurface().isPresent(), () -> editorWorkspace.openFind(false)));
        reg.register(cmd(StudioCommands.REPLACE, "Edit", "Replace", "Find and replace within the active document",
            shortcuts.displayTextFor(StudioCommands.REPLACE),
            () -> activeSurface().isPresent(), () -> editorWorkspace.openFind(true)));
        reg.register(cmd(StudioCommands.FIND_IN_FILES, "Edit", "Find in Files...", "Search text across all workspace files",
            shortcuts.displayTextFor(StudioCommands.FIND_IN_FILES),
            () -> true, this::openWorkspaceSearch));

        reg.register(cmd(StudioCommands.REPLACE_IN_FILES, "Edit", "Replace in Files...", "Search and replace text across all workspace files",
            shortcuts.displayTextFor(StudioCommands.REPLACE_IN_FILES),
            () -> true, this::openWorkspaceReplace));
        reg.register(cmd(StudioCommands.EXPLORER_RENAME, "Explorer", "Rename Selected Item", "Rename selected file or folder in Explorer",
            "F2", this::isExplorerFocused, () -> explorerTreeView.renameSelected()));
        reg.register(cmd(StudioCommands.EXPLORER_DELETE, "Explorer", "Delete Selected Item", "Delete selected file or folder in Explorer",
            "Delete", this::isExplorerFocused, () -> explorerTreeView.deleteSelected()));
        reg.register(cmd(StudioCommands.EXPLORER_COPY, "Explorer", "Copy File or Folder", "Copy selected Explorer item",
            "Ctrl+C", this::isExplorerFocused, () -> explorerTreeView.copySelectedToClipboard()));
        reg.register(cmd(StudioCommands.EXPLORER_CUT, "Explorer", "Cut File or Folder", "Cut selected Explorer item",
            "Ctrl+X", this::isExplorerFocused, () -> explorerTreeView.cutSelectedToClipboard()));
        reg.register(cmd(StudioCommands.EXPLORER_PASTE, "Explorer", "Paste File or Folder", "Paste copied or cut item into Explorer folder",
            "Ctrl+V", this::isExplorerFocused, () -> explorerTreeView.pasteIntoSelected()));
        reg.register(cmd(StudioCommands.EXPLORER_REFRESH, "Explorer", "Refresh Explorer", "Reload workspace directory tree",
            "F5", () -> !services.workspaceManager().currentWorkspace().isEmpty(), () -> explorerTreeView.refreshTree()));
        reg.register(cmd(StudioCommands.TOGGLE_LINE_COMMENT, "Edit", "Toggle Line Comment", "Comment or uncomment selected lines",
            shortcuts.displayTextFor(StudioCommands.TOGGLE_LINE_COMMENT),
            () -> activeSurface().isPresent(),
            () -> activeSurface().ifPresent(RichTextEditorSurface::toggleLineComment)));
        reg.register(cmd(StudioCommands.TOGGLE_BLOCK_COMMENT, "Edit", "Toggle Block Comment", "Wrap or unwrap selection in block comment",
            shortcuts.displayTextFor(StudioCommands.TOGGLE_BLOCK_COMMENT),
            () -> activeSurface().map(s -> s.activeLanguage().commentConfiguration().supportsBlockComment()).orElse(false),
            () -> activeSurface().ifPresent(RichTextEditorSurface::toggleBlockComment)));
        reg.register(cmd(StudioCommands.DELETE_LINE, "Selection", "Delete Line", "Delete the active line or selection lines",
            shortcuts.displayTextFor(StudioCommands.DELETE_LINE),
            () -> activeSurface().isPresent(),
            () -> activeSurface().ifPresent(RichTextEditorSurface::deleteCurrentLine)));
        reg.register(cmd(StudioCommands.INSERT_LINE_ABOVE, "Selection", "Insert Line Above", "Insert an indented line above the caret",
            shortcuts.displayTextFor(StudioCommands.INSERT_LINE_ABOVE),
            () -> activeSurface().isPresent(),
            () -> activeSurface().ifPresent(RichTextEditorSurface::insertLineAbove)));
        reg.register(cmd(StudioCommands.INSERT_LINE_BELOW, "Selection", "Insert Line Below", "Insert an indented line below the caret",
            shortcuts.displayTextFor(StudioCommands.INSERT_LINE_BELOW),
            () -> activeSurface().isPresent(),
            () -> activeSurface().ifPresent(RichTextEditorSurface::insertLineBelow)));
        reg.register(cmd(StudioCommands.TRIM_TRAILING_WHITESPACE, "Edit", "Trim Trailing Whitespace", "Remove trailing spaces and tabs from lines",
            "", () -> activeSurface().isPresent(),
            () -> activeSurface().ifPresent(RichTextEditorSurface::trimTrailingWhitespace)));
        reg.register(cmd(StudioCommands.CONVERT_INDENT_SPACES, "Edit", "Convert Indentation to Spaces", "Convert leading tabs to spaces",
            "", () -> activeSurface().isPresent(),
            () -> activeSurface().ifPresent(RichTextEditorSurface::convertIndentationToSpaces)));
        reg.register(cmd(StudioCommands.CONVERT_INDENT_TABS, "Edit", "Convert Indentation to Tabs", "Convert leading spaces to tabs",
            "", () -> activeSurface().isPresent(),
            () -> activeSurface().ifPresent(RichTextEditorSurface::convertIndentationToTabs)));
        reg.register(cmd(StudioCommands.INSERT_SNIPPET, "Edit", "Insert Snippet...", "Open language-specific code snippet suggestions",
            shortcuts.displayTextFor(StudioCommands.INSERT_SNIPPET),
            () -> activeSurface().isPresent() && services.preferences().isSnippetSuggestionsEnabled(),
            this::openSnippetPicker));

        reg.register(cmd(StudioCommands.EXPAND_SELECTION, "Selection", "Expand Selection", "Expand selection to word, line, or document",
            "", () -> activeSurface().isPresent(),
            () -> activeSurface().ifPresent(RichTextEditorSurface::expandSelection)));
        reg.register(cmd(StudioCommands.SHRINK_SELECTION, "Selection", "Shrink Selection", "Shrink expanded selection",
            "", () -> activeSurface().isPresent(),
            () -> activeSurface().ifPresent(RichTextEditorSurface::shrinkSelection)));
        reg.register(cmd(StudioCommands.DUPLICATE_LINE, "Selection", "Duplicate Line", "Duplicate current line below",
            shortcuts.displayTextFor(StudioCommands.DUPLICATE_LINE),
            () -> activeSurface().isPresent(),
            () -> activeSurface().ifPresent(RichTextEditorSurface::duplicateCurrentLine)));
        reg.register(cmd(StudioCommands.MOVE_LINE_UP, "Selection", "Move Line Up", "Move current line up one row",
            shortcuts.displayTextFor(StudioCommands.MOVE_LINE_UP),
            () -> activeSurface().isPresent(),
            () -> activeSurface().ifPresent(RichTextEditorSurface::moveLineUp)));
        reg.register(cmd(StudioCommands.MOVE_LINE_DOWN, "Selection", "Move Line Down", "Move current line down one row",
            shortcuts.displayTextFor(StudioCommands.MOVE_LINE_DOWN),
            () -> activeSurface().isPresent(),
            () -> activeSurface().ifPresent(RichTextEditorSurface::moveLineDown)));

        reg.register(cmd(StudioCommands.JUMP_TO_BRACKET, "Go", "Jump to Matching Bracket", "Move caret to matching (, [, or {",
            shortcuts.displayTextFor(StudioCommands.JUMP_TO_BRACKET),
            () -> activeSurface().isPresent(),
            () -> activeSurface().ifPresent(RichTextEditorSurface::jumpToMatchingBracket)));
        reg.register(cmd(StudioCommands.FOLD_BLOCK, "View", "Fold Block", "Collapse code block at caret",
            "", () -> activeSurface().isPresent(),
            () -> activeSurface().ifPresent(RichTextEditorSurface::foldCurrentBlock)));
        reg.register(cmd(StudioCommands.UNFOLD_BLOCK, "View", "Unfold Block", "Expand code block at caret",
            "", () -> activeSurface().isPresent(),
            () -> activeSurface().ifPresent(RichTextEditorSurface::unfoldCurrentBlock)));
        reg.register(cmd(StudioCommands.FOLD_ALL, "View", "Fold All", "Collapse all foldable blocks in active file",
            "", () -> activeSurface().isPresent(),
            () -> activeSurface().ifPresent(RichTextEditorSurface::foldAll)));
        reg.register(cmd(StudioCommands.UNFOLD_ALL, "View", "Unfold All", "Expand all collapsed blocks in active file",
            "", () -> activeSurface().isPresent(),
            () -> activeSurface().ifPresent(RichTextEditorSurface::unfoldAll)));
        reg.register(cmd(StudioCommands.CHANGE_LANGUAGE_MODE, "View", "Change Language Mode...", "Override language detection for active document",
            "", () -> activeEditorDoc().isPresent(), this::openLanguagePicker));
        reg.register(cmd(StudioCommands.TOGGLE_MINIMAP, "View", "Toggle Minimap", "Show or hide interactive code minimap",
            "", () -> true, () -> services.preferences().setMinimapEnabled(!services.preferences().isMinimapEnabled())));
        reg.register(cmd(StudioCommands.TOGGLE_STICKY_SCROLL, "View", "Toggle Sticky Scroll", "Show or hide enclosing scope sticky header",
            "", () -> true, () -> services.preferences().setStickyScrollEnabled(!services.preferences().isStickyScrollEnabled())));
        reg.register(cmd(StudioCommands.TOGGLE_INDENT_GUIDES, "View", "Toggle Indentation Guides", "Show or hide vertical indentation guides",
            "", () -> true, () -> services.preferences().setIndentGuidesEnabled(!services.preferences().isIndentGuidesEnabled())));
        reg.register(cmd(StudioCommands.TOGGLE_WHITESPACE, "View", "Toggle Whitespace Rendering", "Cycle whitespace visibility (None -> Trailing -> All)",
            "", () -> true, () -> {
                var modes = EditorPreferences.WhitespaceMode.values();
                var next = modes[(services.preferences().whitespaceMode().ordinal() + 1) % modes.length];
                services.preferences().setWhitespaceMode(next);
                notifications.notify(NotificationService.Level.INFO, "Whitespace rendering: " + next.label());
            }));
        reg.register(cmd(StudioCommands.SPLIT_EDITOR_HORIZONTAL, "View", "Split Editor Right", "Split active editor horizontally side by side",
            shortcuts.displayTextFor(StudioCommands.SPLIT_EDITOR_HORIZONTAL),
            () -> true, () -> editorWorkspace.splitEditor(Orientation.HORIZONTAL, true)));
        reg.register(cmd(StudioCommands.SPLIT_EDITOR_VERTICAL, "View", "Split Editor Down", "Split active editor vertically",
            "", () -> true, () -> editorWorkspace.splitEditor(Orientation.VERTICAL, true)));
        reg.register(cmd(StudioCommands.OPEN_TO_SIDE, "View", "Open Active Document to Side", "Open active document in next editor group",
            "", () -> activeEditorDoc().isPresent(), editorWorkspace::openActiveDocumentToSide));
        reg.register(cmd(StudioCommands.MOVE_TO_NEXT_GROUP, "View", "Move Tab to Next Group", "Move active tab to the next editor group",
            "", () -> activeEditorDoc().isPresent(), editorWorkspace::moveActiveDocumentToNextGroup));
        reg.register(cmd(StudioCommands.CLOSE_EDITOR_GROUP, "View", "Close Editor Group", "Close the currently focused split group",
            "", () -> editorWorkspace.groupCount() > 1, editorWorkspace::closeActiveGroup));

        // View, Go & Layout commands
        reg.register(cmd(StudioCommands.COMMAND_PALETTE, "View", "Command Palette", "Search and execute Studio commands",
            shortcuts.displayTextFor(StudioCommands.COMMAND_PALETTE), () -> true, this::openCommandPalette));
        reg.register(cmd(StudioCommands.TOGGLE_SIDEBAR, "View", "Toggle Sidebar", "Show or hide the left sidebar",
            shortcuts.displayTextFor(StudioCommands.TOGGLE_SIDEBAR), () -> true, this::toggleSidebar));
        reg.register(cmd(StudioCommands.TOGGLE_DOCK, "View", "Toggle Developer Dock", "Show or hide the bottom developer dock",
            shortcuts.displayTextFor(StudioCommands.TOGGLE_DOCK), () -> true, this::toggleDeveloperDock));
        reg.register(cmd(StudioCommands.VIEW_EXPLORER, "View", "Show Explorer", "Focus Explorer in sidebar",
            "", () -> true, () -> openSidebarSection(ActivityRail.Section.EXPLORER)));
        reg.register(cmd(StudioCommands.VIEW_SEARCH, "View", "Show Search", "Focus Search in sidebar",
            "", () -> true, () -> openSidebarSection(ActivityRail.Section.SEARCH)));
        reg.register(cmd(StudioCommands.VIEW_SOURCE_CONTROL, "View", "Show Source Control", "Focus Source Control in sidebar",
            "", () -> true, () -> openSidebarSection(ActivityRail.Section.SOURCE_CONTROL)));
        reg.register(cmd(StudioCommands.VIEW_RUN_DEBUG, "View", "Show Run and Debug", "Focus Run and Debug in sidebar",
            "", () -> true, () -> openSidebarSection(ActivityRail.Section.RUN_DEBUG)));
        reg.register(cmd(StudioCommands.VIEW_COMPILER_TOOLS, "Compiler", "Compiler Developer Tools", "Open Compiler Toolchain, Acceleration & Benchmark Tools in sidebar",
            "", () -> true, () -> openSidebarSection(ActivityRail.Section.COMPILER_TOOLS)));
        reg.register(cmd(StudioCommands.TOGGLE_COMPILER_EXPLORER, "Compiler", "Toggle Compiler Explorer", "Show or hide Assembly, Tokens, AST, and Build Artifacts pane",
            shortcuts.displayTextFor(StudioCommands.TOGGLE_COMPILER_EXPLORER),
            () -> true, () -> setCompilerExplorerVisible(!compilerExplorerVisible)));
        reg.register(cmd(StudioCommands.OPEN_EXTENSIONS, "View", "Open Extensions", "Open the Extensions Hub",
            shortcuts.displayTextFor(StudioCommands.OPEN_EXTENSIONS), () -> true,
            () -> openExtensionsTab(ExtensionEntry.Status.AVAILABLE)));
        reg.register(cmd(StudioCommands.OPEN_SETTINGS, "View", "Open Settings", "Open RKCC Studio Settings",
            "", () -> true, () -> editorWorkspace.showSpecialView(EditorWorkspacePane.SpecialViewKind.SETTINGS)));
        reg.register(cmd(StudioCommands.DOCK_TERMINAL, "View", "Show Command Console", "Open Command Console tab in developer dock",
            "", () -> true, () -> openDockTab(DeveloperDock.DockTab.TERMINAL)));
        reg.register(cmd(StudioCommands.DOCK_PROBLEMS, "View", "Show Problems Panel", "Open Problems tab in developer dock",
            "", () -> true, () -> openDockTab(DeveloperDock.DockTab.PROBLEMS)));
        reg.register(cmd(StudioCommands.DOCK_OUTPUT, "View", "Show Output Panel", "Open Output tab in developer dock",
            "", () -> true, () -> openDockTab(DeveloperDock.DockTab.OUTPUT)));
        reg.register(cmd(StudioCommands.DOCK_DEBUG_CONSOLE, "View", "Show Compiler Output Panel", "Open Compiler Output tab in developer dock",
            "", () -> true, () -> openDockTab(DeveloperDock.DockTab.DEBUG_CONSOLE)));
        reg.register(cmd(StudioCommands.DOCK_PERFORMANCE, "View", "Show Performance Dashboard", "Open Compiler Performance Dashboard tab in developer dock",
            "", () -> true, () -> openDockTab(DeveloperDock.DockTab.PERFORMANCE)));
        reg.register(cmd(StudioCommands.DOCK_BENCHMARKS, "View", "Show Benchmarks Panel", "Open Compiler Benchmarks tab in developer dock",
            "", () -> true, () -> openDockTab(DeveloperDock.DockTab.BENCHMARKS)));
        reg.register(cmd(StudioCommands.FOCUS_MODE, "View", "Focus Mode", "Toggle distraction-free focus mode",
            "", () -> true, () -> services.preferences().setFocusMode(!services.preferences().isFocusMode())));
        reg.register(cmd(StudioCommands.FULL_SCREEN, "View", "Toggle Full Screen", "Toggle full screen window mode",
            "F11", () -> true, () -> {
                stage.setFullScreen(!stage.isFullScreen());
                syncShellState();
            }));
        reg.register(cmd(StudioCommands.TOGGLE_WORD_WRAP, "View", "Toggle Word Wrap", "Wrap or unwrap long lines in editor",
            "", () -> true, () -> {
                services.preferences().setWordWrap(!services.preferences().isWordWrap());
                notifications.notify(
                    NotificationService.Level.INFO,
                    "Word Wrap " + (services.preferences().isWordWrap() ? "enabled" : "disabled")
                );
            }));
        reg.register(cmd(StudioCommands.ZOOM_IN, "View", "Zoom In", "Increase editor font size",
            "Ctrl+=", () -> true, () -> {
                services.preferences().zoomIn();
                notifications.notify(NotificationService.Level.INFO, "Editor font size: " + (int) services.preferences().fontSize() + "px");
            }));
        reg.register(cmd(StudioCommands.ZOOM_OUT, "View", "Zoom Out", "Decrease editor font size",
            "Ctrl+-", () -> true, () -> {
                services.preferences().zoomOut();
                notifications.notify(NotificationService.Level.INFO, "Editor font size: " + (int) services.preferences().fontSize() + "px");
            }));
        reg.register(cmd(StudioCommands.ZOOM_RESET, "View", "Reset Zoom", "Reset editor font size to 14px",
            "Ctrl+0", () -> true, () -> {
                services.preferences().resetZoom();
                notifications.notify(NotificationService.Level.INFO, "Editor font size reset to 14px");
            }));

        reg.register(cmd(StudioCommands.GO_TO_FILE, "Go", "Go to File...", "Quickly open a file in the active workspace",
            shortcuts.displayTextFor(StudioCommands.GO_TO_FILE),
            () -> !services.workspaceManager().currentWorkspace().isEmpty(), this::openQuickFileSearch));
        reg.register(cmd(StudioCommands.GO_TO_LINE, "Go", "Go to Line...", "Jump cursor to a specific line number",
            shortcuts.displayTextFor(StudioCommands.GO_TO_LINE),
            () -> activeSurface().isPresent(), editorWorkspace::openGoToLine));

        reg.register(cmd(StudioCommands.GO_TO_SYMBOL,"Go","Go to Symbol...","Jump to a class, method, function, or heading in the active file",
            shortcuts.displayTextFor(StudioCommands.GO_TO_SYMBOL),
            () -> activeSurface().isPresent(),this::openSymbolPicker));
   
        reg.register(cmd(StudioCommands.NAVIGATE_BACK, "Go", "Navigate Back", "Return to the previous editor location",
            shortcuts.displayTextFor(StudioCommands.NAVIGATE_BACK),
            navigationHistory::canGoBack, () -> navigateHistory(true)));
        reg.register(cmd(StudioCommands.NAVIGATE_FORWARD, "Go", "Navigate Forward", "Move to the next editor location",
            shortcuts.displayTextFor(StudioCommands.NAVIGATE_FORWARD),
            navigationHistory::canGoForward, () -> navigateHistory(false)));

        reg.register(cmd(StudioCommands.SWITCH_DOCUMENT, "Go", "Switch Document", "Cycle to the next open document tab",
            "Ctrl+Tab", () -> documentManager.openDocuments().size() > 1, editorWorkspace::switchNextDocument));
        reg.register(cmd(StudioCommands.CLOSE_POPUP, "View", "Close Active Popup", "Close Command Palette or Find/Go to Line overlay",
            "Escape", this::hasActivePopup, this::closeActivePopups));

        // Extensions
        reg.register(cmd(StudioCommands.EXTENSIONS_DISCOVER, "Extensions", "Discover Local Extensions",
            "Run Python VS Code extension discovery and capture inventory",
            "", () -> true, () -> {
                openExtensionsTab(ExtensionEntry.Status.AVAILABLE);
                extensionsHubView.triggerDiscoverLocalExtensions();
            }));
        reg.register(cmd(StudioCommands.EXTENSIONS_REFRESH, "Extensions", "Refresh Extension Inventory",
            "Re-run extension discovery and refresh metadata",
            "", () -> true, () -> {
                openExtensionsTab(ExtensionEntry.Status.AVAILABLE);
                extensionsHubView.triggerRefreshDiscovery();
            }));
        reg.register(cmd(StudioCommands.EXTENSIONS_IMPORT_INVENTORY, "Extensions", "Import Extension Inventory...",
            "Load a structured JSON extension inventory file",
            "", () -> true, () -> {
                openExtensionsTab(ExtensionEntry.Status.AVAILABLE);
                extensionsHubView.triggerImportInventory();
            }));
        reg.register(cmd(StudioCommands.EXTENSIONS_COMPATIBILITY, "Extensions", "Show Extension Compatibility",
            "View preliminary compatibility breakdown across discovered extensions",
            "", () -> true, () -> openExtensionsTab(ExtensionEntry.Status.RECOMMENDED)));
        reg.register(cmd(StudioCommands.EXTENSIONS_OPEN_DIRECTORY, "Extensions", "Open Extensions Directory",
            "Open RKCC Studio's dedicated extension storage directory",
            "", () -> true, () -> extensionsHubView.openExtensionsStorageDirectory()));
        reg.register(cmd(StudioCommands.EXTENSIONS_SETTINGS, "Extensions", "Open Extension Settings",
            "Open Studio preferences and view extension storage configuration",
            "", () -> true, () -> {
                editorWorkspace.showSpecialView(EditorWorkspacePane.SpecialViewKind.SETTINGS);
                notifications.notify(
                    NotificationService.Level.INFO,
                    "Extension storage directory: "
                        + services.extensionDiscoveryService().storagePaths().rootDirectory()
                );
            }));
        reg.register(cmd(StudioCommands.EXTENSIONS_BROWSE, "Extensions", "Browse Captured Extensions", "Browse Extensions Hub",
            "", () -> true, () -> openExtensionsTab(ExtensionEntry.Status.AVAILABLE)));
        reg.register(cmd(StudioCommands.EXTENSIONS_INSTALLED, "Extensions", "Installed Extensions", "View extensions installed inside RKCC Studio",
            "", () -> true, () -> openExtensionsTab(ExtensionEntry.Status.INSTALLED)));
        reg.register(cmd(StudioCommands.EXTENSIONS_ENABLED, "Extensions", "Enabled Extensions", "View currently active installed extensions",
            "", () -> true, () -> openExtensionsSection(ExtensionsHubView.HubSection.ENABLED)));
        reg.register(cmd(StudioCommands.EXTENSIONS_DISABLED, "Extensions", "Disabled Extensions", "View disabled installed extensions",
            "", () -> true, () -> openExtensionsSection(ExtensionsHubView.HubSection.DISABLED)));
        reg.register(cmd(StudioCommands.EXTENSIONS_RECOMMENDED, "Extensions", "Recommended Extensions", "View declarative import candidate extensions",
            "", () -> true, () -> openExtensionsTab(ExtensionEntry.Status.RECOMMENDED)));
        reg.register(cmd(StudioCommands.EXTENSIONS_UPDATES, "Extensions", "Check Extension Updates", "Review captured extensions and compatibility status",
            "", () -> true, () -> openExtensionsTab(ExtensionEntry.Status.UPDATE_AVAILABLE)));
        reg.register(cmd(StudioCommands.EXTENSIONS_INSTALL_VSIX, "Extensions", "Install Extension from VSIX...",
            "Validate, preview, and install a local .vsix package",
            "", () -> true, () -> {
                openExtensionsSection(ExtensionsHubView.HubSection.INSTALLED);
                extensionsHubView.triggerInstallVsixDialog();
            }));
        reg.register(cmd(StudioCommands.EXTENSIONS_IMPORT_LOCAL, "Extensions", "Import Local Extension...",
            "Import selected local VS Code extension directory read-only",
            "", () -> true, () -> {
                openExtensionsSection(ExtensionsHubView.HubSection.LOCAL_VSCODE);
                extensionsHubView.triggerImportSelectedLocalExtension();
            }));
        reg.register(cmd(StudioCommands.EXTENSIONS_INSPECT_VSIX, "Extensions", "Inspect VSIX Package (Read-Only)...",
            "Inspect contents and manifest of a local .vsix package without installing",
            "", () -> true, () -> {
                openExtensionsSection(ExtensionsHubView.HubSection.CAPTURED);
                extensionsHubView.triggerInspectVsixReadOnly();
            }));
        reg.register(cmd(StudioCommands.EXTENSIONS_REFRESH_INSTALLED, "Extensions", "Refresh Installed Extensions",
            "Reload installed extension registry and re-validate active declarative resources",
            "", () -> true, () -> {
                List<String> warnings = services.extensionDiscoveryService()
                    .restoreInstalledExtensionsOnStartup(services.preferences().selectedThemeId());
                settingsView.refreshThemeChoices();
                updateExtensionsSidebarSummary();
                openExtensionsSection(ExtensionsHubView.HubSection.INSTALLED);
                notifications.notify(
                    warnings.isEmpty() ? NotificationService.Level.INFO : NotificationService.Level.WARNING,
                    warnings.isEmpty()
                        ? "Refreshed installed extensions (" + services.extensionDiscoveryService().installedRegistry().allInstalled().size() + ")."
                        : warnings.get(0)
                );
            }));
        reg.register(cmd(StudioCommands.EXTENSIONS_MANAGE_THEMES, "Extensions", "Manage Extension Themes...",
            "Switch active editor color theme or restore Midnight Violet",
            "", () -> true, this::manageExtensionThemesDialog));

        // Help
        reg.register(cmd(StudioCommands.HELP_WELCOME, "Help", "Welcome", "Open Welcome screen",
            "", () -> true, () -> editorWorkspace.showSpecialView(EditorWorkspacePane.SpecialViewKind.WELCOME)));
        reg.register(cmd(StudioCommands.HELP_GETTING_STARTED, "Help", "Getting Started", "Show RKCC Studio getting started guide",
            "", () -> true, this::showGettingStartedDialog));
        reg.register(cmd(StudioCommands.HELP_KEYBOARD_SHORTCUTS, "Help", "Keyboard Shortcuts", "View supported keyboard shortcuts",
            "", () -> true, this::openShortcutsOverlay));
        reg.register(cmd(StudioCommands.HELP_DOCUMENTATION, "Help", "Documentation", "Open studio documentation overview",
            "", () -> true, this::showDocumentationDialog));
        reg.register(cmd(StudioCommands.HELP_REPORT_ISSUE, "Help", "Report an Issue", "View RKCC repository issue reporting info",
            "", () -> true, this::showReportIssueDialog));
        reg.register(cmd(StudioCommands.HELP_ABOUT, "Help", "About RKCC Studio", "Show RKCC Studio version and environment info",
            "", () -> true, this::showAboutDialog));

        // Compiler, Execution, Acceleration, Optimization & Benchmarking (M06B)
        reg.register(cmd(StudioCommands.COMPILER_NEW_PROJECT, "Compiler", "New Java / RKCC Project...",
            "Create a new portable Java or RKCC compiler starter project", "", () -> true, this::newJavaProjectAction));
        reg.register(cmd(StudioCommands.COMPILER_COMPILE, "Compiler", "Compile Active File",
            "Compile the active Java file using the selected compiler backend",
            shortcuts.displayTextFor(StudioCommands.COMPILER_COMPILE),
            () -> activeEditorDoc().isPresent(), this::compileActiveAction));
        reg.register(cmd(StudioCommands.COMPILER_RUN, "Compiler", "Run Last Build",
            "Execute verified build artifact from latest successful compilation",
            shortcuts.displayTextFor(StudioCommands.COMPILER_RUN),
            () -> services.compilerService().latestCompilation().flatMap(CompilationResult::findRunnableArtifact).isPresent(),
            this::runLastBuildAction));
        reg.register(cmd(StudioCommands.COMPILER_COMPILE_AND_RUN, "Compiler", "Compile and Run",
            "Compile active file and run generated program",
            shortcuts.displayTextFor(StudioCommands.COMPILER_COMPILE_AND_RUN),
            () -> activeEditorDoc().isPresent(), this::compileAndRunAction));
        reg.register(cmd(StudioCommands.COMPILER_STOP, "Compiler", "Stop Active Compiler/Run Process",
            "Cancel currently running compilation, program execution, or benchmark",
            shortcuts.displayTextFor(StudioCommands.COMPILER_STOP),
            () -> services.compilerService().state().isBusy(),
            () -> services.compilerService().cancelCurrentOperation()));
        reg.register(cmd(StudioCommands.COMPILER_CLEAN, "Compiler", "Clean Build Artifacts",
            "Safely remove generated artifacts inside isolated build directory", "", () -> true, this::cleanCompilerAction));
        reg.register(cmd(StudioCommands.COMPILER_REBUILD, "Compiler", "Rebuild Active File",
            "Clean build output and recompile active file",
            "", () -> activeEditorDoc().isPresent(), this::rebuildCompilerAction));
        reg.register(cmd(StudioCommands.COMPILER_ACCELERATE, "Compiler", "Run Accelerated Compilation",
            "Invoke compiler acceleration options when supported by active backend",
            "", () -> activeEditorDoc().isPresent(), this::accelerateCompilerAction));
        reg.register(cmd(StudioCommands.COMPILER_OPTIMIZE, "Compiler", "Run Optimized Compilation",
            "Invoke compiler optimization passes when supported by active backend",
            "", () -> activeEditorDoc().isPresent(), this::optimizeCompilerAction));
        reg.register(cmd(StudioCommands.COMPILER_BENCHMARK, "Compiler", "Run Compiler Benchmark",
            "Run repeatable warm-up and iteration measurements on active file",
            shortcuts.displayTextFor(StudioCommands.COMPILER_BENCHMARK),
            () -> activeEditorDoc().isPresent(), this::benchmarkCompilerAction));
        reg.register(cmd(StudioCommands.COMPILER_TOOLCHAIN, "Compiler", "Detect Compiler Toolchain",
            "Probe Java, javac, RKCC compiler modules, NASM, GCC, ld, and WSL", "", () -> true, () -> {
                services.compilerService().refreshToolchainAndCapabilities(currentWorkspaceRootOrNull());
                openSidebarSection(ActivityRail.Section.COMPILER_TOOLS);
            }));
        reg.register(cmd(StudioCommands.COMPILER_SETTINGS, "Compiler", "Open Compiler Configuration",
            "Configure local RKCC compiler paths and developer tools",
            "", () -> true, () -> openSidebarSection(ActivityRail.Section.COMPILER_TOOLS)));

        // Documented pending commands for Command Palette visibility
        reg.register(pendingCmd("studio.git.clone", "Source Control", "Clone Git Repository", "Milestone 11"));
        reg.register(pendingCmd("studio.neovim.connect", "Editor", "Connect Neovim Runtime", "Milestone 09"));
    }

    private static StudioCommand cmd(
        String id,
        String category,
        String title,
        String description,
        String shortcutHint,
        java.util.function.BooleanSupplier enabledWhen,
        Runnable action
    ) {
        return new StudioCommand(id, category, title, description, shortcutHint, true, null, enabledWhen, action);
    }

    private static StudioCommand pendingCmd(String id, String category, String title, String milestone) {
        return new StudioCommand(id, category, title, "Planned for " + milestone, "", false, milestone, () -> false, null);
    }

    private Optional<DocumentModel> activeEditorDoc() {
        return editorWorkspace.activeSpecialView().isPresent()
            ? Optional.empty()
            : documentManager.activeDocument();
    }

    private Optional<RichTextEditorSurface> activeSurface() {
        return editorWorkspace.activeEditorSurface();
    }

    public void newFileAction() {
        DocumentModel doc = documentManager.createUntitled();
        editorWorkspace.openOrSelectDocument(doc);
        notifications.notify(NotificationService.Level.INFO, "Created new buffer: " + doc.displayName());
    }

    public void openFileAction() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Open File — " + StudioMetadata.APP_NAME);
        services.workspaceService().activeWorkspace()
            .map(WorkspaceSummary::rootPath)
            .map(Path::toFile)
            .filter(File::isDirectory)
            .ifPresent(chooser::setInitialDirectory);

        File selected = chooser.showOpenDialog(stage);
        if (selected != null) {
            openFilePath(selected.toPath());
        }
    }

    public void openFolderAction() {
        DirectoryChooser chooser = new DirectoryChooser();
        chooser.setTitle("Open Folder — " + StudioMetadata.APP_NAME);
        services.workspaceManager().currentWorkspace().primaryRoot()
            .map(Path::toFile)
            .filter(File::isDirectory)
            .ifPresent(chooser::setInitialDirectory);

        File selected = chooser.showDialog(stage);
        if (selected != null) {
            openFolderPath(selected.toPath());
        }
    }

    public void addFolderAction() {
        DirectoryChooser chooser = new DirectoryChooser();
        chooser.setTitle("Add Folder to Workspace — " + StudioMetadata.APP_NAME);
        services.workspaceManager().currentWorkspace().primaryRoot()
            .map(Path::toFile)
            .filter(File::isDirectory)
            .ifPresent(chooser::setInitialDirectory);

        File selected = chooser.showDialog(stage);
        if (selected != null) {
            addFolderPath(selected.toPath());
        }
    }

    public void openFilePath(Path filePath) {
    openFilePath(filePath, null);
}

/** Reads off the FX thread, then updates the UI. onFinished gets empty if loading failed or was skipped. */
public void openFilePath(Path filePath, Consumer<Optional<DocumentModel>> onFinished) {
    Path normalized = filePath.toAbsolutePath().normalize();
    String name = normalized.getFileName() != null ? normalized.getFileName().toString() : normalized.toString();

    Optional<DocumentModel> already = documentManager.findByPath(normalized);
    if (already.isPresent()) {
        saveCurrentPosition();
        finishOpen(already.get());
        if (onFinished != null) {
            onFinished.accept(already);
        }
        return;
    }
    if (!pendingLoads.add(normalized)) {
        notifications.notify(NotificationService.Level.INFO, "Already loading " + name);
        if (onFinished != null) {
            onFinished.accept(Optional.empty());
        }
        return;
    }
    saveCurrentPosition();

    long size = -1;
    try {
        size = Files.size(normalized);
    } catch (IOException ignored) {
    }
    if (size >= SHOW_LOADING_BYTES) {
        statusBar.showLoading(name, size, size >= LARGE_FILE_BYTES);
    }

    Task<FileDocumentData> task = new Task<>() {
        @Override
        protected FileDocumentData call() throws Exception {
            return services.workspaceService().readFileDocument(normalized);
        }
    };
    task.setOnSucceeded(e -> {
        pendingLoads.remove(normalized);
        statusBar.hideLoading();
        DocumentModel doc = documentManager.openLoaded(task.getValue());
        finishOpen(doc);
        if (onFinished != null) {
            onFinished.accept(Optional.of(doc));
        }
    });
    task.setOnFailed(e -> {
        pendingLoads.remove(normalized);
        Throwable ex = task.getException();
        statusBar.showLoadingError("Could not load " + name);
        reportError("Unable to open file", ex instanceof IOException io
            ? io
            : new IOException(ex != null && ex.getMessage() != null ? ex.getMessage() : "Unexpected error", ex));
        if (onFinished != null) {
            onFinished.accept(Optional.empty());
        }
    });
    fileLoadExecutor.execute(task);
}

private void finishOpen(DocumentModel doc) {
    editorWorkspace.openOrSelectDocument(doc);
    if (!latestDiagnostics.isEmpty()) {
        editorWorkspace.applyDiagnostics(latestCompiledFile, latestDiagnostics);
    }
    Platform.runLater(() -> recordLocation(true));
    if (fileWatcherService != null && doc.filePath() != null && doc.filePath().getParent() != null) {
        fileWatcherService.watchDirectory(doc.filePath().getParent());
    }
    refreshRecentProjects();
    notifications.notify(NotificationService.Level.INFO, "Opened file: " + doc.filePath());
}
    public void openFolderPath(Path folderPath) {
        Path normalized = folderPath.toAbsolutePath().normalize();
        WorkspaceModel current = services.workspaceManager().currentWorkspace();
        if (!current.isEmpty() && !current.rootFolders().contains(normalized)) {
            if (!confirmWorkspaceSwitch("Open folder '" + WorkspaceModel.folderName(normalized) + "'")) {
                return;
            }
        }
        try {
            services.workspaceManager().openFolder(normalized);
            notifications.notify(NotificationService.Level.INFO, "Opened workspace: " + normalized);
        } catch (IOException ex) {
            reportError("Unable to open folder", ex);
        }
    }

    public void addFolderPath(Path folderPath) {
        try {
            WorkspaceModel updated = services.workspaceManager().addFolder(folderPath);
            notifications.notify(NotificationService.Level.INFO, "Workspace roots: " + updated.displayName());
        } catch (IOException ex) {
            reportError("Unable to add folder to workspace", ex);
        }
    }

    private void removeRootFolder(Path rootFolder) {
        boolean dirtyInside = hasUnsavedDocumentsUnder(rootFolder);
        if (dirtyInside) {
            Alert confirm = new Alert(
                Alert.AlertType.CONFIRMATION,
                "Folder '" + WorkspaceModel.folderName(rootFolder) + "' has unsaved open documents. Remove it from the workspace anyway? (Files on disk will not be deleted.)",
                ButtonType.YES,
                ButtonType.NO
            );
            confirm.initOwner(stage);
            confirm.setTitle(StudioMetadata.APP_NAME);
            confirm.setHeaderText("Unsaved Changes in Workspace Folder");
            if (confirm.showAndWait().orElse(ButtonType.NO) != ButtonType.YES) {
                return;
            }
        }
        services.workspaceManager().removeFolder(rootFolder);
        notifications.notify(NotificationService.Level.INFO, "Removed folder from workspace: " + rootFolder.getFileName());
    }

    private boolean confirmWorkspaceSwitch(String actionDescription) {
        List<DocumentModel> dirty = documentManager.openDocuments().stream()
            .filter(DocumentModel::isDirty)
            .toList();
        if (dirty.isEmpty()) {
            return true;
        }
        ButtonType saveAllBtn = new ButtonType("Save All", ButtonBar.ButtonData.YES);
        ButtonType discardBtn = new ButtonType("Discard Unsaved", ButtonBar.ButtonData.NO);
        ButtonType cancelBtn = new ButtonType("Cancel", ButtonBar.ButtonData.CANCEL_CLOSE);

        Alert alert = new Alert(
            Alert.AlertType.CONFIRMATION,
            "There are " + dirty.size() + " unsaved document(s) open.\n"
                + actionDescription + " after saving or discarding unsaved changes?",
            saveAllBtn,
            discardBtn,
            cancelBtn
        );
        alert.initOwner(stage);
        alert.setTitle(StudioMetadata.APP_NAME);
        alert.setHeaderText("Unsaved Workspace Changes");
        Optional<ButtonType> choice = alert.showAndWait();
        if (choice.isEmpty() || choice.get() == cancelBtn) {
            return false;
        }
        if (choice.get() == saveAllBtn) {
            for (DocumentModel doc : dirty) {
                if (!saveDocument(doc)) {
                    return false;
                }
            }
        }
        return true;
    }

    public boolean saveActiveDocument() {
        Optional<DocumentModel> active = activeEditorDoc();
        return active.map(this::saveDocument).orElse(false);
    }

    public boolean saveActiveDocumentAs() {
        Optional<DocumentModel> active = activeEditorDoc();
        return active.map(this::saveDocumentAs).orElse(false);
    }

    private boolean saveDocument(DocumentModel doc) {
        if (doc.filePath() == null) {
            return saveDocumentAs(doc);
        }
        try {
            suppressWatchBriefly(doc.filePath());
            documentManager.saveDocument(doc);
            editorWorkspace.markDocumentSaved(doc);
            refreshRecentProjects();
            announceSaved(doc.displayName(), doc.filePath());
            return true;
        } catch (IOException ex) {
            reportError("Unable to save file", ex);
            return false;
        }
    }

    private boolean saveDocumentAs(DocumentModel doc) {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Save File As — " + StudioMetadata.APP_NAME);
        if (doc.filePath() != null && doc.filePath().getParent() != null) {
            chooser.setInitialDirectory(doc.filePath().getParent().toFile());
            chooser.setInitialFileName(doc.displayName());
        } else {
            services.workspaceService().activeWorkspace()
                .map(WorkspaceSummary::rootPath)
                .map(Path::toFile)
                .filter(File::isDirectory)
                .ifPresent(chooser::setInitialDirectory);
            chooser.setInitialFileName(doc.displayName() + ".txt");
        }

        File selected = chooser.showSaveDialog(stage);
        if (selected == null) {
            return false;
        }
        Path target = selected.toPath().toAbsolutePath().normalize();
        if (Files.exists(target) && !target.equals(doc.filePath())) {
            Alert confirm = new Alert(
                Alert.AlertType.CONFIRMATION,
                "Overwrite existing file " + target.getFileName() + "?",
                ButtonType.YES,
                ButtonType.NO
            );
            confirm.initOwner(stage);
            confirm.setTitle(StudioMetadata.APP_NAME);
            confirm.setHeaderText("Confirm Overwrite");
            if (confirm.showAndWait().orElse(ButtonType.NO) != ButtonType.YES) {
                return false;
            }
        }
        try {
            suppressWatchBriefly(target);
            documentManager.saveDocumentAs(doc, target);
            editorWorkspace.markDocumentSaved(doc);
            if (target.getParent() != null) {
                explorerTreeView.refreshDirectory(target.getParent());
                fileWatcherService.watchDirectory(target.getParent());
            }
            refreshRecentProjects();
           announceSaved(target.getFileName().toString(), target);
            return true;
        } catch (IOException ex) {
            reportError("Unable to save file", ex);
            return false;
        }
    }

    private void saveAllDocuments() {
        try {
            int savedCount = documentManager.saveAll().size();
            for (DocumentModel doc : documentManager.openDocuments()) {
                if (doc.isDirty() && doc.filePath() == null) {
                    if (saveDocumentAs(doc)) {
                        savedCount++;
                    }
                }
            }
            editorWorkspace.refreshTabs();
            syncShellState();
            notifications.notify(NotificationService.Level.SUCCESS, "Saved " + savedCount + " document(s)");
        } catch (IOException ex) {
            reportError("Unable to save all files", ex);
        }
    }

    private void handleAutoSaveOnFocusLoss() {
        if (!services.preferences().isAutoSave()) {
            return;
        }
        activeEditorDoc().ifPresent(doc -> {
            if (doc.isDirty() && doc.filePath() != null) {
                quietSave = true;
                try {
                    saveDocument(doc);
                } finally {
                    quietSave = false;
                }
            }
        });
    }

    private void openRecentEntry(RecentEntry entry) {
        System.out.println("openRecentEntry: " + entry.kind() + " " + entry.path());
        if (entry.kind() == RecentEntry.EntryKind.FOLDER) {
            openFolderPath(entry.path());
        } else {
            openFilePath(entry.path());
        }
    }

    private void closeActiveFolder() {
        if (services.workspaceManager().currentWorkspace().isEmpty()) {
            return;
        }
        if (!confirmWorkspaceSwitch("Close the active workspace")) {
            return;
        }
        services.workspaceManager().closeWorkspace();
        notifications.notify(NotificationService.Level.INFO, "Closed active workspace");
    }

    private void clearRecentProjects() {
        try {
            services.workspaceService().clearRecentEntries();
            refreshRecentProjects();
            notifications.notify(NotificationService.Level.INFO, "Cleared recent projects history");
        } catch (IOException ex) {
            reportError("Unable to clear recent projects", ex);
        }
    }

    private void refreshRecentProjects() {
        welcomeView.setRecentEntries(services.workspaceService().recentEntries());
    }

    private void handleActivityRailSelection(ActivityRail.Section section) {
        if (section == ActivityRail.Section.EXTENSIONS) {
            openExtensionsTab(ExtensionEntry.Status.AVAILABLE);
        } else if (section == ActivityRail.Section.SETTINGS) {
            editorWorkspace.showSpecialView(EditorWorkspacePane.SpecialViewKind.SETTINGS);
        }
        if (sidebarVisible && activityRail.activeSection() == section) {
            setSidebarVisible(false);
        } else {
            openSidebarSection(section);
        }
    }

    private void openSidebarSection(ActivityRail.Section section) {
        setSidebarVisible(true);
        sidebarPane.showSection(section);
        activityRail.setActiveSection(section, true);
    }

    private void toggleSidebar() {
        setSidebarVisible(!sidebarVisible);
    }

    private void setSidebarVisible(boolean visible) {
        if (visible == sidebarVisible) {
            return;
        }
        if (visible) {
            if (!horizontalSplit.getItems().contains(sidebarPane)) {
                horizontalSplit.getItems().add(0, sidebarPane);
                horizontalSplit.setDividerPositions(savedSidebarDivider);
            }
        } else {
            if (!horizontalSplit.getDividers().isEmpty()) {
                savedSidebarDivider = horizontalSplit.getDividers().get(0).getPosition();
            }
            horizontalSplit.getItems().remove(sidebarPane);
        }
        sidebarVisible = visible;
        activityRail.setActiveSection(activityRail.activeSection(), sidebarVisible);
    }

    private void toggleDeveloperDock() {
        setDockVisible(!dockVisible);
    }

    private void openDockTab(DeveloperDock.DockTab tab) {
        setDockVisible(true);
        developerDock.selectTab(tab);
    }

    private void setDockVisible(boolean visible) {
        if (visible == dockVisible) {
            return;
        }
        if (visible) {
            if (!verticalSplit.getItems().contains(developerDock)) {
                verticalSplit.getItems().add(developerDock);
                verticalSplit.setDividerPositions(savedDockDivider);
            }
        } else {
            if (!verticalSplit.getDividers().isEmpty()) {
                savedDockDivider = verticalSplit.getDividers().get(0).getPosition();
            }
            verticalSplit.getItems().remove(developerDock);
        }
        dockVisible = visible;
    }

    private void setCompilerExplorerVisible(boolean visible) {
        if (visible == compilerExplorerVisible) {
            return;
        }
        if (visible) {
            if (!editorExplorerSplit.getItems().contains(compilerExplorerPane)) {
                editorExplorerSplit.getItems().add(compilerExplorerPane);
                editorExplorerSplit.setDividerPositions(savedExplorerDivider);
            }
        } else {
            if (!editorExplorerSplit.getDividers().isEmpty()) {
                savedExplorerDivider = editorExplorerSplit.getDividers().get(0).getPosition();
            }
            editorExplorerSplit.getItems().remove(compilerExplorerPane);
        }
        compilerExplorerVisible = visible;
    }

    private void openExtensionsTab(ExtensionEntry.Status category) {
        extensionsHubView.selectCategory(category);
        showExtensionsWorkspacePane();
    }

    private void openExtensionsSection(ExtensionsHubView.HubSection section) {
        extensionsHubView.selectSection(section);
        showExtensionsWorkspacePane();
    }

    private void showExtensionsWorkspacePane() {
        editorWorkspace.showSpecialView(EditorWorkspacePane.SpecialViewKind.EXTENSIONS);
        if (sidebarVisible) {
            sidebarPane.showSection(ActivityRail.Section.EXTENSIONS);
        }
        activityRail.setActiveSection(ActivityRail.Section.EXTENSIONS, sidebarVisible);
    }

    private void updateExtensionsSidebarSummary() {
        var inv = services.extensionDiscoveryService().registry().currentInventory();
        var installed = services.extensionDiscoveryService().installedRegistry().allInstalled();
        long enabledCount = installed.stream().filter(ext -> ext.enabled()).count();
        sidebarPane.setExtensionsSummaryText(
            "Captured: " + inv.summary().totalDiscovered()
                + " (" + inv.summary().importCandidates() + " import candidates) · Installed: "
                + installed.size() + " · Enabled: " + enabledCount
        );
    }

    private void manageExtensionThemesDialog() {
        var themes = services.themeManager().availableThemes();
        var current = services.themeManager().findTheme(services.themeManager().activeThemeId())
            .orElse(themes.get(0));
        ChoiceDialog<rkcc.studio.ui.theme.ThemeManager.ThemeOption> dialog = new ChoiceDialog<>(current, themes);
        dialog.initOwner(stage);
        dialog.setTitle("Manage Extension Themes — " + StudioMetadata.APP_NAME);
        dialog.setHeaderText("Select Active Studio Color Theme");
        dialog.setContentText("Color Theme:");
        dialog.showAndWait().ifPresent(choice -> {
            services.preferences().setSelectedThemeId(choice.themeId());
            if (getScene() != null) {
                services.themeManager().apply(getScene(), choice.themeId());
            } else {
                services.themeManager().setActiveThemeId(choice.themeId());
            }
            settingsView.refreshThemeChoices();
            notifications.notify(
                NotificationService.Level.INFO,
                "Applied color theme: " + choice.displayName()
            );
        });
    }

    private void openCommandPalette() {
        quickFileSearchOverlay.hideOverlay();
        languagePickerOverlay.hideOverlay();
        snippetPickerOverlay.hideOverlay();
        commandPalette.openPalette();
    }

    private void openQuickFileSearch() {
        commandPalette.hidePalette();
        languagePickerOverlay.hideOverlay();
        snippetPickerOverlay.hideOverlay();
        quickFileSearchOverlay.openOverlay();
    }

    private void openLanguagePicker() {
        if (activeEditorDoc().isEmpty()) {
            return;
        }
        commandPalette.hidePalette();
        quickFileSearchOverlay.hideOverlay();
        snippetPickerOverlay.hideOverlay();
        languagePickerOverlay.openOverlay();
    }

    private void openSnippetPicker() {
        if (activeSurface().isEmpty()) {
            return;
        }
        commandPalette.hidePalette();
        quickFileSearchOverlay.hideOverlay();
        languagePickerOverlay.hideOverlay();
        snippetPickerOverlay.openOverlay();
    }

    private List<StructureNavigator.Symbol> extractSymbolsForActiveFile(RichTextEditorSurface surface) {
    String text = activeEditorDoc()
        .map(DocumentModel::currentText)
        .orElse("");
    var lang = surface.activeLanguage();
    return StructureNavigator.listSymbols(text, lang);
}

    private void openSymbolPicker() {
        activeSurface().ifPresent(surface -> {
            List<StructureNavigator.Symbol> symbols = extractSymbolsForActiveFile(surface);
            symbolPickerOverlay.openOverlay(symbols);
        });
    }

    private void goToSymbol(StructureNavigator.Symbol symbol) {
        if (symbol == null) {
            return;
        }
        int line = Math.max(0, symbol.lineNumber() - 1);
        activeSurface().ifPresent(surface -> surface.goToLine(line, 0));
    }

    private void applySelectedLanguageOverride(String languageId) {
        activeEditorDoc().ifPresent(doc -> {
            if (languageId == null) {
                doc.clearManualLanguageOverride();
            } else {
                doc.setManualLanguageId(languageId);
            }
            editorWorkspace.refreshLanguageForDocument(doc);
            String resolvedName = activeSurface()
                .map(s -> s.activeLanguage().displayName())
                .orElse(doc.languageMode().displayName());
            notifications.notify(NotificationService.Level.INFO, "Language mode set to " + resolvedName);
            syncShellState();
        });
    }

    private void openWorkspaceSearch() {
        openSidebarSection(ActivityRail.Section.SEARCH);
        sidebarPane.focusWorkspaceSearch();
    }

    private void openWorkspaceReplace() {
        openWorkspaceSearch();
        if (workspaceSearchPane != null) {
            workspaceSearchPane.focusReplaceInput();
        }
    }

    private boolean hasActivePopup() {
        return commandPalette.isVisible()
            || quickFileSearchOverlay.isVisible()
            || languagePickerOverlay.isVisible()
            || snippetPickerOverlay.isVisible()
            || editorWorkspace.activeEditorSurface().isPresent()
            || symbolPickerOverlay.isVisible()
            || shortcutsOverlay.isVisible();
    }

    private boolean closeActivePopups() {
        if (commandPalette.isVisible()) {
            commandPalette.hidePalette();
            return true;
        }
        if (quickFileSearchOverlay.isVisible()) {
            quickFileSearchOverlay.hideOverlay();
            return true;
        }
        if (languagePickerOverlay.isVisible()) {
            languagePickerOverlay.hideOverlay();
            return true;
        }
        if (snippetPickerOverlay.isVisible()) {
            snippetPickerOverlay.hideOverlay();
            return true;
        }
        if (symbolPickerOverlay.isVisible()) {
            symbolPickerOverlay.hideOverlay();
            return true;
        }
        if (shortcutsOverlay.isVisible()) {
            shortcutsOverlay.hideOverlay();
            return true;
        }
        return editorWorkspace.closeActivePopup();
    }

    private void syncShellState() {
        if (menuBar == null || sidebarPane == null) {
            return;
        }
        recordLocation(false);
        menuBar.syncStates(stage.isFullScreen());
        sidebarPane.refresh();

        WorkspaceModel workspace = services.workspaceManager().currentWorkspace();
        String workspaceTitle = workspace.isEmpty() ? null : workspace.displayName();
        header.setWorkspaceName(workspaceTitle);
        statusBar.setWorkspaceName(workspaceTitle);

        Optional<RichTextEditorSurface> activeSurface = editorWorkspace.activeEditorSurface();
        if (activeSurface.isPresent()) {
            RichTextEditorSurface surface = activeSurface.get();
            DocumentModel doc = surface.document();
            header.setActiveFile(doc.displayName());
            header.setDirty(doc.isDirty());
            breadcrumbBar.update(workspace, doc);
            statusBar.updateDocumentMetrics(
                doc,
                surface.activeLanguage().displayName(),
                surface.currentLine(),
                surface.currentColumn(),
                surface.selectedCharacterCount(),
                services.preferences().indentationSummary()
            );
            String dirtySuffix = doc.isDirty() ? " *" : "";
stage.setTitle(doc.displayName() + dirtySuffix + " — " + StudioMetadata.APP_NAME);
        } else {
            header.setActiveFile(null);
            header.setDirty(false);
            breadcrumbBar.clear();
            statusBar.clearDocumentMetrics();
            
            String context = editorWorkspace.activeSpecialView()
                .map(kind -> switch (kind) {
                    case WELCOME -> "Welcome";
                    case EXTENSIONS -> "Extensions Hub";
                    case SETTINGS -> "Settings";
                })
                .orElse(workspaceTitle);
            stage.setTitle(context != null ? context + " — " + StudioMetadata.APP_NAME : StudioMetadata.APP_NAME);
        }
        if (compilerToolbar != null) {
            compilerToolbar.setHasActiveSource(activeSurface.isPresent());
            compilerToolbar.refreshStates();
        }
        if (services.compilerService() != null) {
            CompilerCapabilities caps = services.compilerService().activeCapabilities();
            String backendName = caps != null
                ? caps.compilerName()
                : services.compilerService().configuration().activeProviderId();
            String durationText = services.compilerService().latestCompilation()
                .map(CompilationResult::metrics)
                .map(CompilationMetrics::editorMeasuredTotalMs)
                .filter(ms -> ms >= 0)
                .map(ms -> String.format(java.util.Locale.ROOT, "%.1f ms", ms))
                .orElse("--");
            statusBar.updateCompilerMetrics(backendName, durationText);
            settingsView.updateCompilerSummary(
                "Active Backend: " + backendName
                    + "  |  Target: " + services.compilerService().configuration().targetPlatform().displayName()
                    + "  |  Build Dir: " + services.compilerService().configuration().relativeBuildDir()
            );
        }
    }

    private void showGettingStartedDialog() {
        showInfoDialog(
            "Getting Started — " + StudioMetadata.APP_NAME,
            "1. Create a file with Ctrl+N or open one with Ctrl+O.\n"
                + "2. Open a workspace folder with Ctrl+Shift+O to browse root entries in Explorer.\n"
                + "3. Use Ctrl+F / Ctrl+H for Find & Replace and Ctrl+G for Go to Line.\n"
                + "4. Press Ctrl+Shift+P anytime to open the Command Palette."
        );
    }

    private void showShortcutsDialog() {
        showInfoDialog(
            "Keyboard Shortcuts — " + StudioMetadata.APP_NAME,
            "Ctrl+N / Ctrl+O: New File / Open File\n"
                + "Ctrl+Shift+O / Ctrl+K, Ctrl+O: Open Folder\n"
                + "Ctrl+P / Ctrl+Shift+F: Quick File Search / Find in Files\n"
                + "Ctrl+S / Ctrl+Shift+S / Ctrl+K, S: Save / Save As / Save All\n"
                + "Ctrl+W / Ctrl+Tab: Close / Switch Document\n"
                + "Ctrl+F / Ctrl+H / Ctrl+G: Find / Replace / Go to Line\n"
                + "Ctrl+B / Ctrl+J: Toggle Sidebar / Developer Dock\n"
                + "Ctrl+Shift+P / Ctrl+Shift+X: Command Palette / Extensions Hub\n"
                + "Explorer (when focused): F2 Rename, Delete Trash, Ctrl+C/X/V, F5 Refresh\n"
                + "Escape: Close Active Popup"
        );
    }

    private void showDocumentationDialog() {
        Path docsPath = Path.of("modules/studio/README.md").toAbsolutePath().normalize();
        if (Files.isRegularFile(docsPath)) {
            openFilePath(docsPath);
        } else {
            showInfoDialog(
                "Documentation",
                "Module documentation is located under modules/studio/docs/ (ARCHITECTURE.md, UI_DESIGN_SYSTEM.md, FEATURE_MATRIX.md, ROADMAP.md)."
            );
        }
    }

    private void showReportIssueDialog() {
        showInfoDialog(
            "Report an Issue",
            "Track RKCC Studio issues on your repository remotes:\n"
                + "• Origin: https://github.com/Krishna2132/RKCC.git\n"
                + "• Upstream: https://github.com/RKCC-Red-King-Technology/RKCC.git"
        );
    }

    private void showAboutDialog() {
        showInfoDialog(
            "About " + StudioMetadata.APP_NAME,
            StudioMetadata.APP_NAME + " v" + StudioMetadata.APP_VERSION + "\n"
                + "Theme: " + StudioMetadata.THEME_NAME + "\n"
                + "Stack: Java 21, JavaFX 21.0.8, RichTextFX 0.11.7, Ikonli 12.4.0\n"
                + "Milestone 04: Advanced Code Editing, Syntax Highlighting & Extensible Language Support"
        );
    }

    private ExplorerTreeView.Host createExplorerHost() {
        return new ExplorerTreeView.Host() {
            @Override
            public void onOpenFile(Path file) {
                openFilePath(file);
            }

            @Override
            public void onOpenFolderRequested() {
                openFolderAction();
            }

            @Override
            public void onAddFolderRequested() {
                addFolderAction();
            }

            @Override
            public void onRemoveRootRequested(Path root) {
                removeRootFolder(root);
            }

            @Override
            public boolean hasUnsavedChangesUnder(Path path) {
                return hasUnsavedDocumentsUnder(path);
            }

            @Override
            public void onPathRebased(Path oldPath, Path newPath) {
                documentManager.rebaseOpenDocuments(oldPath, newPath);
                if (newPath != null && newPath.getParent() != null && fileWatcherService != null) {
                    fileWatcherService.watchDirectory(newPath.getParent());
                }
                editorWorkspace.refreshTabs();
                syncShellState();
            }

            @Override
            public void onPathDeleted(Path deletedPath) {
                editorWorkspace.closeDeletedDocumentsUnder(deletedPath);
                syncShellState();
            }

            @Override
            public void onExternalDropOnEmpty(List<Path> externalPaths) {
                handleExternalDrop(externalPaths);
            }

            @Override
            public void onStatusMessage(String message) {
                notifications.notify(NotificationService.Level.INFO, message);
            }

            @Override
            public void onError(String title, String message) {
                notifications.notify(NotificationService.Level.ERROR, title + ": " + message);
                Alert alert = new Alert(Alert.AlertType.ERROR);
                alert.initOwner(stage);
                alert.setTitle(StudioMetadata.APP_NAME);
                alert.setHeaderText(title);
                alert.setContentText(message);
                alert.showAndWait();
            }
        };
    }

    private void onWorkspaceModelChanged(WorkspaceModel workspace) {
        if (Platform.isFxApplicationThread()) {
            applyWorkspaceModelChanged(workspace);
        } else {
            Platform.runLater(() -> applyWorkspaceModelChanged(workspace));
        }
    }

    private void applyWorkspaceModelChanged(WorkspaceModel workspace) {
        if (fileWatcherService != null) {
            fileWatcherService.clearWatches();
            for (Path root : workspace.rootFolders()) {
                watchWorkspaceTreeSample(root);
            }
        }
        if (workspace.isEmpty()) {
            services.workspaceService().closeWorkspace();
            welcomeView.setActiveWorkspace(null);
        } else {
            services.workspaceService().activeWorkspace().ifPresent(welcomeView::setActiveWorkspace);
            openSidebarSection(ActivityRail.Section.EXPLORER);
        }
        refreshRecentProjects();
        Path workspaceRoot = currentWorkspaceRootOrNull();
        if (services.compilerService() != null) {
            services.compilerService().onWorkspaceChanged(workspaceRoot);
        }
        if (compilerToolsPane != null) {
            compilerToolsPane.refreshAll();
        }
        syncShellState();
    }

    private void watchWorkspaceTreeSample(Path root) {
        if (fileWatcherService == null || !Files.isDirectory(root)) {
            return;
        }
        fileWatcherService.watchDirectory(root);
        try (var stream = Files.list(root)) {
            stream.filter(Files::isDirectory).limit(32).forEach(fileWatcherService::watchDirectory);
        } catch (IOException ignored) {
        }
    }

    private FileWatcherService createFileWatcher() {
        try {
            return new FileWatcherService(this::handleWatchBatch);
        } catch (IOException ex) {
            notifications.notify(NotificationService.Level.WARNING, "File watcher unavailable: " + ex.getMessage());
            return null;
        }
    }

    private void suppressWatchBriefly(Path filePath) {
        if (filePath == null) {
            return;
        }
        Path normalized = filePath.toAbsolutePath().normalize();
        suppressedWatchPaths.add(normalized);
        watchSuppressionScheduler.schedule(
            () -> suppressedWatchPaths.remove(normalized),
            1200,
            TimeUnit.MILLISECONDS
        );
    }

    private void handleWatchBatch(FileWatcherService.WatchBatch batch) {
        Platform.runLater(() -> {
            for (Path dir : batch.affectedDirectories()) {
                explorerTreeView.refreshDirectory(dir);
            }
            for (Path changed : batch.modifiedFiles()) {
                Path normalized = changed.toAbsolutePath().normalize();
                if (suppressedWatchPaths.contains(normalized)) {
                    continue;
                }
                documentManager.findByPath(normalized).ifPresent(doc -> handleExternalFileUpdate(doc, normalized));
            }
            for (Path structPath : batch.structuralChanges()) {
                Path normalized = structPath.toAbsolutePath().normalize();
                if (!Files.exists(normalized)) {
                    documentManager.findByPath(normalized).ifPresent(doc -> {
                        if (!doc.isDirty()) {
                            editorWorkspace.closeDeletedDocumentsUnder(normalized);
                            notifications.notify(NotificationService.Level.INFO,
                                "Closed deleted file: " + doc.displayName());
                        } else {
                            notifications.notify(NotificationService.Level.WARNING,
                                "File deleted on disk (unsaved edits preserved): " + doc.displayName());
                        }
                    });
                }
            }
        });
    }

    private void handleExternalFileUpdate(DocumentModel doc, Path filePath) {
        if (!Files.isRegularFile(filePath)) {
            return;
        }
        try {
            FileDocumentData fresh = services.workspaceService().readFileDocument(filePath);
            if (fresh.normalizedText().equals(doc.currentText())) {
                return;
            }
            if (!doc.isDirty()) {
                doc.reloadFromDisk(fresh.normalizedText(), fresh.lineEnding());
                editorWorkspace.reloadDocumentSurface(doc);
                notifications.notify(NotificationService.Level.INFO, "Reloaded modified file: " + doc.displayName());
            } else {
                ButtonType reloadBtn = new ButtonType("Reload from Disk", ButtonBar.ButtonData.YES);
                ButtonType keepBtn = new ButtonType("Keep Local Edits", ButtonBar.ButtonData.NO);
                Alert alert = new Alert(
                    Alert.AlertType.CONFIRMATION,
                    "'" + doc.displayName() + "' changed on disk and also has unsaved edits in RKCC Studio.",
                    reloadBtn,
                    keepBtn
                );
                alert.initOwner(stage);
                alert.setTitle(StudioMetadata.APP_NAME);
                alert.setHeaderText("External File Modification Conflict");
                if (alert.showAndWait().orElse(keepBtn) == reloadBtn) {
                    doc.reloadFromDisk(fresh.normalizedText(), fresh.lineEnding());
                    editorWorkspace.reloadDocumentSurface(doc);
                    notifications.notify(NotificationService.Level.WARNING, "Reloaded from disk: " + doc.displayName());
                }
            }
        } catch (IOException ignored) {
        }
    }

    private void openSearchMatch(Path file, int oneBasedLine, int oneBasedColumn, int matchLength) {
        try {
            saveCurrentPosition();
            DocumentModel doc = documentManager.openFile(file);
            editorWorkspace.jumpToLocation(doc, oneBasedLine, oneBasedColumn, matchLength);
            Platform.runLater(() -> recordLocation(true));
            if (doc.filePath() != null && doc.filePath().getParent() != null && fileWatcherService != null) {
                fileWatcherService.watchDirectory(doc.filePath().getParent());
            }
            refreshRecentProjects();
            notifications.notify(NotificationService.Level.INFO,
                "Match in " + doc.displayName() + " (Ln " + oneBasedLine + ", Col " + oneBasedColumn + ")");
        } catch (IOException ex) {
            reportError("Unable to open search result", ex);
        }
    }

    private WorkspaceSearchService.OpenBufferAdapter createOpenBufferAdapter() {
        return new WorkspaceSearchService.OpenBufferAdapter() {
            @Override
            public Optional<String> readOpenBuffer(Path file) {
                if (Platform.isFxApplicationThread()) {
                    return documentManager.findByPath(file).map(DocumentModel::currentText);
                }
                java.util.concurrent.CompletableFuture<Optional<String>> future =
                    new java.util.concurrent.CompletableFuture<>();
                Platform.runLater(() -> {
                    try {
                        future.complete(documentManager.findByPath(file).map(DocumentModel::currentText));
                    } catch (Throwable ex) {
                        future.completeExceptionally(ex);
                    }
                });
                return future.join();
            }

            @Override
            public boolean applyToOpenBuffer(Path file, String updatedLfText, int replacementsInFile) {
                Runnable applyTask = () -> documentManager.findByPath(file).ifPresent(doc -> {
                    doc.updateText(updatedLfText, "replaceInFiles");
                    syncShellState();
                });
                if (Platform.isFxApplicationThread()) {
                    boolean exists = documentManager.findByPath(file).isPresent();
                    if (exists) {
                        applyTask.run();
                    }
                    return exists;
                }
                java.util.concurrent.CompletableFuture<Boolean> future =
                    new java.util.concurrent.CompletableFuture<>();
                Platform.runLater(() -> {
                    try {
                        boolean exists = documentManager.findByPath(file).isPresent();
                        if (exists) {
                            applyTask.run();
                        }
                        future.complete(exists);
                    } catch (Throwable ex) {
                        future.completeExceptionally(ex);
                    }
                });
                return future.join();
            }
        };
    }

    private boolean hasUnsavedDocumentsUnder(Path target) {
        if (target == null) {
            return false;
        }
        Path normalized = target.toAbsolutePath().normalize();
        return documentManager.openDocuments().stream()
            .filter(DocumentModel::isDirty)
            .anyMatch(doc -> doc.filePath() != null && doc.filePath().startsWith(normalized));
    }

    private void configureExternalDropTarget() {
        setOnDragOver(event -> {
            if (event.getGestureSource() == null && event.getDragboard().hasFiles()) {
                event.acceptTransferModes(TransferMode.COPY);
                event.consume();
            }
        });
        setOnDragDropped(event -> {
            if (!event.isConsumed() && event.getGestureSource() == null && event.getDragboard().hasFiles()) {
                List<Path> paths = event.getDragboard().getFiles().stream().map(File::toPath).toList();
                handleExternalDrop(paths);
                event.setDropCompleted(true);
                event.consume();
            }
        });
    }

    private void handleExternalDrop(List<Path> externalPaths) {
        if (externalPaths == null || externalPaths.isEmpty()) {
            return;
        }
        for (Path dropped : externalPaths) {
            Path normalized = dropped.toAbsolutePath().normalize();
            if (Files.isDirectory(normalized)) {
                if (services.workspaceManager().currentWorkspace().isEmpty()) {
                    openFolderPath(normalized);
                } else {
                    addFolderPath(normalized);
                }
            } else if (Files.isRegularFile(normalized)) {
                openFilePath(normalized);
            }
        }
    }

    private SessionState captureSessionState() {
        WorkspaceModel workspace = services.workspaceManager().currentWorkspace();
        List<Path> openFiles = documentManager.openDocuments().stream()
            .map(DocumentModel::filePath)
            .filter(java.util.Objects::nonNull)
            .toList();
        Path activeFile = documentManager.activeDocument().map(DocumentModel::filePath).orElse(null);

        Map<String, Integer> cursors = new HashMap<>();
        for (DocumentModel doc : documentManager.openDocuments()) {
            if (doc.filePath() != null) {
                cursors.put(doc.filePath().toString(), doc.caretOffset());
            }
        }

        double sidebarWidth = sidebarVisible && sidebarPane.getWidth() >= 180.0
            ? sidebarPane.getWidth()
            : 270.0;
        var prefs = services.preferences();
        return new SessionState(
            workspace.rootFolders(),
            openFiles,
            activeFile,
            cursors,
            sidebarVisible,
            sidebarWidth,
            dockVisible,
            stage.getWidth(),
            stage.getHeight(),
            stage.isMaximized(),
            prefs.fontSize(),
            prefs.isWordWrap(),
            prefs.tabWidth(),
            prefs.isInsertSpaces(),
            prefs.isAutoSave(),
            prefs.isShowHiddenFiles(),
            SessionState.EditorPreferenceSnapshot.from(prefs)
        );
    }

    private void applyPersistedPreferences(SessionState state) {
        var prefs = services.preferences();
        prefs.setFontSize(state.fontSize());
        prefs.setWordWrap(state.wordWrap());
        prefs.setTabWidth(state.tabWidth());
        prefs.setInsertSpaces(state.insertSpaces());
        prefs.setAutoSave(state.autoSave());
        prefs.setShowHiddenFiles(state.showHiddenFiles());

        var adv = state.editorPrefs();
        prefs.setFontFamily(adv.fontFamily());
        prefs.setLineSpacing(adv.lineSpacing());
        prefs.setShowLineNumbers(adv.showLineNumbers());
        prefs.setRelativeLineNumbers(adv.relativeLineNumbers());
        prefs.setHighlightCurrentLine(adv.highlightCurrentLine());
        prefs.setColumnRuler(adv.columnRuler());
        prefs.setMinimapEnabled(adv.minimapEnabled());
        prefs.setMinimapWidth(adv.minimapWidth());
        prefs.setCodeFoldingEnabled(adv.codeFoldingEnabled());
        prefs.setBracketMatchingEnabled(adv.bracketMatchingEnabled());
        prefs.setBracketColorizationEnabled(adv.bracketColorizationEnabled());
        prefs.setAutoCloseBracketsEnabled(adv.autoCloseBracketsEnabled());
        prefs.setAutoIndentEnabled(adv.autoIndentEnabled());
        prefs.setWhitespaceMode(adv.whitespaceMode());
        prefs.setIndentGuidesEnabled(adv.indentGuidesEnabled());
        prefs.setStickyScrollEnabled(adv.stickyScrollEnabled());
        prefs.setSnippetSuggestionsEnabled(adv.snippetSuggestionsEnabled());
        prefs.setSelectedThemeId(adv.selectedThemeId());
        prefs.setExtensionNotificationsEnabled(adv.extensionNotificationsEnabled());
        prefs.setExtensionCompatibilityWarningsEnabled(adv.extensionCompatibilityWarningsEnabled());
    }

    private void restoreSessionWorkspaceIfIdle(SessionState state) {
        if (!services.workspaceManager().currentWorkspace().isEmpty()
            || !documentManager.openDocuments().isEmpty()) {
            return;
        }
        try {
            if (!state.workspaceFolders().isEmpty()) {
                services.workspaceManager().openFolders(state.workspaceFolders());
            }
            List<Path> toOpen = state.openFiles().stream().filter(Files::isRegularFile).toList();
    Runnable selectActive = () -> {
        if (state.activeFile() != null && Files.isRegularFile(state.activeFile())) {
            documentManager.findByPath(state.activeFile()).ifPresent(editorWorkspace::openOrSelectDocument);
        }
    };
    if (toOpen.isEmpty()) {
        selectActive.run();
    }
    AtomicInteger remaining = new AtomicInteger(toOpen.size());
    for (Path file : toOpen) {
        openFilePath(file, result -> {
            result.ifPresent(doc -> {
                Integer savedOffset = state.cursorOffsets().get(file.toString());
                if (savedOffset != null && savedOffset > 0) {
                    editorWorkspace.activeEditorSurface().ifPresent(s -> s.selectRange(savedOffset, savedOffset));
                }
            });
            if (remaining.decrementAndGet() == 0) {
                selectActive.run();
            }
        });
}
            setSidebarVisible(state.sidebarVisible());
            if (state.sidebarVisible() && stage.getWidth() > 0) {
                double ratio = Math.max(0.14, Math.min(0.45, state.sidebarWidth() / stage.getWidth()));
                horizontalSplit.setDividerPositions(ratio);
            }
            setDockVisible(state.dockVisible());
        } catch (IOException ignored) {
        }
    }

    private void showInfoDialog(String headerText, String bodyText) {
        Alert alert = new Alert(Alert.AlertType.INFORMATION);
        alert.initOwner(stage);
        alert.setTitle(StudioMetadata.APP_NAME);
        alert.setHeaderText(headerText);
        alert.setContentText(bodyText);
        alert.showAndWait();
    }

    private void reportError(String heading, IOException ex) {
        String detail = ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName();
        notifications.notify(NotificationService.Level.ERROR, heading + ": " + detail);
        Alert alert = new Alert(Alert.AlertType.ERROR);
        alert.initOwner(stage);
        alert.setTitle(StudioMetadata.APP_NAME);
        alert.setHeaderText(heading);
        alert.setContentText(detail);
        alert.showAndWait();
    }

    private Path currentWorkspaceRootOrNull() {
        return services.workspaceManager().currentWorkspace().rootFolders().stream()
            .findFirst()
            .orElse(null);
    }

    private void openTextInspectionTab(String title, String content) {
        String safeTitle = (title == null || title.isBlank()) ? "compiler-inspection.txt" : title;
        DocumentModel scratch = new DocumentModel(null, safeTitle, content != null ? content : "", LineEnding.LF);
        editorWorkspace.openOrSelectDocument(scratch);
    }

    private void navigateToFileLocation(Path filePath, int line, int col) {
        if (filePath == null) {
            return;
        }
        try {
            saveCurrentPosition();
            DocumentModel doc = documentManager.openFile(filePath);
            if (line > 0) {
                editorWorkspace.jumpToLocation(doc, line, Math.max(1, col), 0);
            } else {
                editorWorkspace.openOrSelectDocument(doc);
            }
            Platform.runLater(() -> recordLocation(true));
            refreshRecentProjects();
        } catch (IOException ex) {
            reportError("Unable to open diagnostic location", ex);
        }
    }

    private Optional<NavigationHistory.Location> currentLocation() {
    return activeSurface()
        .filter(s -> s.document().filePath() != null)
        .map(s -> new NavigationHistory.Location(
            s.document().filePath(), s.currentLine(), s.currentColumn()));
}

/** Records the caret position. Small moves in the same file only update the current entry. */
    private void recordLocation(boolean force) {
        if (navigatingFromHistory) {
            return;
        }
        currentLocation().ifPresent(loc -> {
            var cur = navigationHistory.current();
            if (force || cur.isEmpty()
                || !cur.get().file().equals(loc.file())
                || Math.abs(cur.get().line() - loc.line()) >= 10) {
                navigationHistory.record(loc);
            } else {
                navigationHistory.updateCurrent(loc);
            }
        });
    }

    /** Saves where the user is right now, so Back/Forward can return here. */
    private void saveCurrentPosition() {
        if (!navigatingFromHistory) {
            currentLocation().ifPresent(navigationHistory::updateCurrent);
        }
    }

    private void navigateHistory(boolean back) {
        saveCurrentPosition();
        Optional<NavigationHistory.Location> target =
            back ? navigationHistory.back() : navigationHistory.forward();
        target.ifPresent(loc -> {
            navigatingFromHistory = true;
            try {
                if (!Files.isRegularFile(loc.file())) {
                    notifications.notify(NotificationService.Level.WARNING,
                        "File no longer exists: " + loc.file().getFileName());
                    return;
                }
                DocumentModel doc = documentManager.openFile(loc.file());
                editorWorkspace.jumpToLocation(doc, loc.line(), Math.max(1, loc.column()), 0);
            } catch (IOException ex) {
                reportError("Unable to navigate", ex);
            } finally {
                Platform.runLater(() -> navigatingFromHistory = false);
            }
        });
        syncShellState();
    }

        private void newJavaProjectAction() {
            NewJavaProjectDialog.showAndCreate(stage, services.compilerService())
                .ifPresent(created -> {
                    openFolderPath(created.projectDirectory());
                    openFilePath(created.mainSourceFile());
                    notifications.notify(
                        NotificationService.Level.SUCCESS,
                        "Created project '" + created.projectDirectory().getFileName() + "'"
                    );
                });
        }

    private Optional<Path> prepareActiveSourceForBuild() {
        Optional<DocumentModel> docOpt = activeEditorDoc();
        if (docOpt.isEmpty()) {
            notifications.notify(NotificationService.Level.WARNING, "Open a Java or RKCC source file before compiling.");
            return Optional.empty();
        }
        DocumentModel doc = docOpt.get();
        if (doc.filePath() == null) {
            if (!saveDocumentAs(doc)) {
                return Optional.empty();
            }
        } else if (doc.isDirty()) {
            if (!saveDocument(doc)) {
                return Optional.empty();
            }
        }
        return Optional.ofNullable(doc.filePath());
    }

    private void compileActiveAction() {
        prepareActiveSourceForBuild().ifPresent(source -> {
            notifications.notify(NotificationService.Level.INFO, "Compiling " + source.getFileName() + "...");
            services.compilerService().compileAsync(source, null, null);
        });
    }

    private void runLastBuildAction() {
        Optional<CompilationResult> latest = services.compilerService().latestCompilation();
        if (latest.isEmpty() || !latest.get().success() || latest.get().findRunnableArtifact().isEmpty()) {
            notifications.notify(NotificationService.Level.WARNING, "No runnable build artifact found. Compiling active file first...");
            compileAndRunAction();
            return;
        }
        services.compilerService().runLastSuccessfulBuildAsync(List.of(), "");
    }

    private void compileAndRunAction() {
        prepareActiveSourceForBuild().ifPresent(source -> {
            notifications.notify(NotificationService.Level.INFO, "Compiling & running " + source.getFileName() + "...");
            services.compilerService().compileAndRunAsync(source, List.of(), "");
        });
    }

    private void cleanCompilerAction() {
        Path anchor = activeEditorDoc().map(DocumentModel::filePath).orElse(currentWorkspaceRootOrNull());
        if (anchor == null) {
            notifications.notify(NotificationService.Level.WARNING, "Open a file or workspace folder before cleaning build artifacts.");
            return;
        }
        services.compilerService().cleanBuildAsync(anchor).thenAccept(res ->
            Platform.runLater(() -> {
                latestDiagnostics = List.of();
                latestCompiledFile = null;
                editorWorkspace.clearDiagnostics();
                notifications.notify(
                    res.success() ? NotificationService.Level.SUCCESS : NotificationService.Level.WARNING,
                    res.summary()
                );
                syncShellState();
            }));
    }

    private void rebuildCompilerAction() {
        prepareActiveSourceForBuild().ifPresent(source -> {
            notifications.notify(NotificationService.Level.INFO, "Rebuilding " + source.getFileName() + "...");
            services.compilerService().rebuildAsync(source);
        });
    }

    private void accelerateCompilerAction() {
        CompilerCapabilities caps = services.compilerService().activeCapabilities();
        if (caps == null || !caps.acceleration().supported()) {
            notifications.notify(
                NotificationService.Level.WARNING,
                "Acceleration options are disabled: active compiler backend does not report acceleration support."
            );
            openSidebarSection(ActivityRail.Section.COMPILER_TOOLS);
            return;
        }
        prepareActiveSourceForBuild().ifPresent(source -> {
            AccelerationConfiguration accel = new AccelerationConfiguration(true, true, true, false, 0, null, true);
            services.compilerService().compileAsync(source, accel, null);
        });
    }

    private void optimizeCompilerAction() {
        CompilerCapabilities caps = services.compilerService().activeCapabilities();
        if (caps == null || !caps.optimization().supported()) {
            notifications.notify(
                NotificationService.Level.WARNING,
                "Optimization passes are disabled: active compiler backend does not report optimization support."
            );
            openSidebarSection(ActivityRail.Section.COMPILER_TOOLS);
            return;
        }
        prepareActiveSourceForBuild().ifPresent(source -> {
            OptimizationConfiguration opt = new OptimizationConfiguration(true, OptimizationLevel.STANDARD, List.of(), true);
            services.compilerService().compareOptimizationAssemblyAsync(source, OptimizationConfiguration.disabled(), opt);
        });
    }

    private void benchmarkCompilerAction() {
        prepareActiveSourceForBuild().ifPresent(source -> {
            var cfg = services.compilerService().configuration();
            BenchmarkRequest req = new BenchmarkRequest(
                source,
                currentWorkspaceRootOrNull(),
                cfg.activeProviderId(),
                cfg.targetPlatform(),
                BenchmarkRequest.BenchmarkMode.COMPILE_BENCHMARK,
                1,
                5,
                cfg,
                cfg.acceleration(),
                cfg.optimization(),
                List.of()
            );
            notifications.notify(NotificationService.Level.INFO, "Running compiler benchmark (1 warm-up, 5 iterations)...");
            services.compilerService().runBenchmarkAsync(req);
        });
    }

    private static StatusBar.StatusLevel mapLevel(NotificationService.Level level) {
        return switch (level) {
            case ERROR -> StatusBar.StatusLevel.ERROR;
            case WARNING -> StatusBar.StatusLevel.WARNING;
            case INFO, SUCCESS -> StatusBar.StatusLevel.READY;
        };
    }

    private void announceSaved(String fileName, Path path) {
        if (quietSave) {
            notifications.notify(NotificationService.Level.SUCCESS, "Saved file: " + path);
        } else {
            notifications.showSuccess("File saved successfully", fileName + " has been saved.");
        }
    }

    private void announceCompilation(CompilationResult res) {
        if (res.success()) {
            notifications.showSuccess("Build completed successfully", "Your project was compiled successfully.");
            return;
        }
        Optional<String> missing = DeveloperDockCompilerTabs.detectMissingTool(res);
        if (missing.isPresent()) {
            notifications.showError(
                "Toolchain not configured",
                DeveloperDockCompilerTabs.toolchainHintText(missing.get()),
                new NotificationService.ToastAction("Configure Toolchain",
                    () -> openSidebarSection(ActivityRail.Section.COMPILER_TOOLS)));
            return;
        }
        notifications.showError(
            "Compilation failed",
            "There are errors in your source code. Check the Problems panel.",
            new NotificationService.ToastAction("Open Problems",
                () -> openDockTab(DeveloperDock.DockTab.PROBLEMS)));
    }

    private void openShortcutsOverlay() {
    commandPalette.hidePalette();
    quickFileSearchOverlay.hideOverlay();
    languagePickerOverlay.hideOverlay();
    snippetPickerOverlay.hideOverlay();
    symbolPickerOverlay.hideOverlay();
    shortcutsOverlay.openOverlay();
}

private List<KeyboardShortcutsOverlay.Entry> collectShortcutEntries() {
    CommandRegistry reg = services.commandRegistry();
    List<KeyboardShortcutsOverlay.Entry> out = new ArrayList<>();
    for (var e : services.shortcutManager().allBindings().entrySet()) {
        String id = e.getKey();
        if (StudioCommands.REDO_ALT.equals(id)) {
            continue; // alias of Redo
        }
        // Open Folder lost Ctrl+Shift+O to Go to Symbol; the chord still works.
        String keys = StudioCommands.OPEN_FOLDER.equals(id) ? "Ctrl+K, O" : e.getValue().getDisplayText();
        out.add(shortcutEntry(reg, id, keys));
    }
    out.add(shortcutEntry(reg, StudioCommands.SAVE_ALL, "Ctrl+K, S"));
    return out;
}

private static KeyboardShortcutsOverlay.Entry shortcutEntry(CommandRegistry reg, String id, String keys) {
    var cmd = reg.find(id);
    String title = cmd.map(StudioCommand::title).orElseGet(() -> humanizeCommandId(id));
    String category = cmd.map(StudioCommand::category).orElse("General");
    return new KeyboardShortcutsOverlay.Entry(title, category, keys);
}

private static String humanizeCommandId(String id) {
    String last = id.substring(id.lastIndexOf('.') + 1);
    return Character.toUpperCase(last.charAt(0)) + last.substring(1).replaceAll("([A-Z])", " $1");
}

private static final String JAVA_TEMPLATE = """
    public class %s {
        public static void main(String[] args) {
            System.out.println("Hello, RKCC Studio!");
        }
    }
    """;

private static final String SAMPLE_JAVA = """
    public class HelloWorld {
        public static void main(String[] args) {
            String name = "RKCC Studio";
            System.out.println("Hello, " + name + "!");
            for (int i = 1; i <= 3; i++) {
                System.out.println("Count: " + i);
            }
        }
    }
    """;

public void createJavaFileAction() {
    FileChooser chooser = new FileChooser();
    chooser.setTitle("Create Java File — " + StudioMetadata.APP_NAME);
    chooser.setInitialFileName("Main.java");
    chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("Java source (*.java)", "*.java"));
    services.workspaceService().activeWorkspace()
        .map(WorkspaceSummary::rootPath)
        .map(Path::toFile)
        .filter(File::isDirectory)
        .ifPresent(chooser::setInitialDirectory);

    File selected = chooser.showSaveDialog(stage);
    if (selected == null) {
        return;
    }
    Path target = selected.toPath().toAbsolutePath().normalize();
    String fileName = target.getFileName().toString();
    if (!fileName.toLowerCase(java.util.Locale.ROOT).endsWith(".java")) {
        target = target.resolveSibling(fileName + ".java");
    }
    if (Files.exists(target)) {
        notifications.notify(NotificationService.Level.WARNING,
            target.getFileName() + " already exists. Opening it without changes.");
        openFilePath(target);
        return;
    }
    try {
        Files.writeString(target, JAVA_TEMPLATE.formatted(javaClassNameFor(target)));
        if (target.getParent() != null) {
            explorerTreeView.refreshDirectory(target.getParent());
        }
        openFilePath(target);
    } catch (IOException ex) {
        reportError("Unable to create Java file", ex);
    }
}

private static String javaClassNameFor(Path file) {
    String base = file.getFileName().toString().replaceFirst("(?i)\\.java$", "");
    base = base.replaceAll("[^A-Za-z0-9_$]", "_");
    if (base.isEmpty() || Character.isDigit(base.charAt(0))) {
        base = "_" + base;
    }
    return base;
}

public void openSampleJavaAction() {
    try {
        Path dir = Path.of(System.getProperty("user.home"), ".rkcc-studio", "samples");
        Files.createDirectories(dir);
        Path sample = dir.resolve("HelloWorld.java");
        if (!Files.exists(sample)) {
            Files.writeString(sample, SAMPLE_JAVA); // never overwrite the user's edits
        }
        openFilePath(sample);
    } catch (IOException ex) {
        reportError("Unable to open sample file", ex);
    }
}
}
