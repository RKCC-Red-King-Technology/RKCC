package rkcc.studio.ui;

import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.DirectoryChooser;
import javafx.stage.FileChooser;
import javafx.stage.Window;
import javafx.util.StringConverter;
import org.kordamp.ikonli.codicons.Codicons;
import org.kordamp.ikonli.javafx.FontIcon;
import rkcc.studio.app.StudioMetadata;
import rkcc.studio.extensions.ExtensionCatalogService;
import rkcc.studio.extensions.ExtensionDescriptor;
import rkcc.studio.extensions.ExtensionDiscoveryService;
import rkcc.studio.extensions.ExtensionEntry;
import rkcc.studio.extensions.ExtensionInstallationPlan;
import rkcc.studio.extensions.ExtensionInstallationResult;
import rkcc.studio.extensions.ExtensionInventory;
import rkcc.studio.extensions.ExtensionOperationException;
import rkcc.studio.extensions.ExtensionSearchService;
import rkcc.studio.extensions.ExtensionSource;
import rkcc.studio.extensions.InstalledExtension;
import rkcc.studio.extensions.VsixInspectionService;
import rkcc.studio.services.NotificationService;
import rkcc.studio.settings.EditorPreferences;
import rkcc.studio.ui.extensions.ExtensionCardListCell;
import rkcc.studio.ui.extensions.ExtensionDetailsPane;
import rkcc.studio.ui.extensions.ExtensionInstallationPreviewDialog;

import java.awt.Desktop;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

/**
 * Functional Midnight Violet Extensions Hub supporting local VSIX installation, local extension
 * import, transactional lifecycle management (enable, disable, uninstall, version switch),
 * discovery, compatibility analysis, and safe archive inspection.
 */
public final class ExtensionsHubView extends BorderPane {

    public enum HubSection {
        CAPTURED("All Extensions"),
        INSTALLED("Installed"),
        ENABLED("Enabled"),
        DISABLED("Disabled"),
        DISCOVER("Discover Sources"),
        LOCAL_VSCODE("Local VS Code"),
        COMPATIBILITY("Compatibility");

        private final String label;

        HubSection(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    private final ExtensionCatalogService catalogService;
    private final ExtensionDiscoveryService discoveryService;
    private final NotificationService notificationService;
    private final EditorPreferences preferences;

    private final TextField searchField = new TextField();
    private final ComboBox<ExtensionSearchService.Filter> filterCombo = new ComboBox<>();
    private final ComboBox<String> sourceCombo = new ComboBox<>();
    private final ComboBox<ExtensionSearchService.SortOrder> sortCombo = new ComboBox<>();
    private final Label resultCountLabel = new Label("Showing 0 of 0");
    private final Label statusSummaryLabel = new Label("Ready.");
    private final Label countersBadge = new Label("Installed: 0  ·  Enabled: 0");
    private final ProgressBar operationProgress = new ProgressBar();

    private final Button installVsixBtn = new Button("Install from VSIX...");
    private final Button importLocalSelectedBtn = new Button("Import Selected");
    private final Button discoverBtn = new Button("Discover Local Extensions");
    private final Button refreshBtn = new Button("Refresh Discovery");
    private final Button importInventoryBtn = new Button("Import Inventory...");
    private final Button inspectVsixBtn = new Button("Inspect VSIX...");
    private final Button scanFolderBtn = new Button("Scan Folder...");
    private final Button cancelBtn = new Button("Cancel");
    private final Button clearFiltersBtn = new Button("Clear Filters");

    private final ToggleGroup sectionGroup = new ToggleGroup();
    private final Map<HubSection, ToggleButton> sectionButtons = new LinkedHashMap<>();
    private final ObservableList<ExtensionDescriptor> displayedItems = FXCollections.observableArrayList();
    private final ListView<ExtensionDescriptor> extensionListView = new ListView<>(displayedItems);
    private final StackPane listHolder = new StackPane();
    private final VBox rightOverviewContainer = new VBox(12);
    private final ExtensionDetailsPane detailsPane;

    private HubSection activeSection = HubSection.CAPTURED;
    private VsixInspectionService.VsixInspectionReport latestVsixReport;

    public ExtensionsHubView(
        ExtensionCatalogService catalogService,
        NotificationService notificationService
    ) {
        this(catalogService, notificationService, null);
    }

    public ExtensionsHubView(
        ExtensionCatalogService catalogService,
        NotificationService notificationService,
        EditorPreferences preferences
    ) {
        this.catalogService = Objects.requireNonNull(catalogService, "catalogService must not be null");
        this.discoveryService = catalogService.discoveryService();
        this.notificationService = Objects.requireNonNull(
            notificationService, "notificationService must not be null");
        this.preferences = preferences;

        this.detailsPane = new ExtensionDetailsPane(
            notificationService,
            discoveryService,
            new ExtensionDetailsPane.DetailsActionHandler() {
                @Override
                public void onInstallOrImport(ExtensionDescriptor descriptor) {
                    promptAndInstallOrImportDescriptor(descriptor);
                }

                @Override
                public void onEnable(InstalledExtension extension) {
                    enableExtensionDirect(extension.extensionId());
                }

                @Override
                public void onDisable(InstalledExtension extension) {
                    disableExtensionDirect(extension.extensionId());
                }

                @Override
                public void onUninstall(InstalledExtension extension) {
                    confirmAndUninstall(extension);
                }

                @Override
                public void onReinstall(ExtensionDescriptor descriptor, InstalledExtension extension) {
                    promptAndInstallOrImportDescriptor(descriptor);
                }

                @Override
                public void onSwitchVersion(InstalledExtension extension, String targetVersion) {
                    switchVersionDirect(extension.extensionId(), targetVersion);
                }

                @Override
                public void onApplyTheme(String themeId) {
                    applyThemeDirect(themeId);
                }

                @Override
                public void onRefreshMetadata() {
                    triggerRefreshDiscovery();
                }
            }
        );

        getStyleClass().add("hub-view");
        setTop(buildHeader());
        setCenter(buildBody());

        discoveryService.registry().addListener(inv -> runOnFx(() -> refreshListAndOverview(true)));
        discoveryService.installedRegistry().addListener(list -> runOnFx(() -> refreshListAndOverview(true)));
        discoveryService.discoveringProperty().addListener((obs, oldV, running) -> runOnFx(this::updateBusyUi));
        discoveryService.operatingProperty().addListener((obs, oldV, running) -> runOnFx(this::updateBusyUi));
        discoveryService.statusMessageProperty().addListener((obs, o, msg) -> runOnFx(() -> statusSummaryLabel.setText(msg)));

        selectSection(HubSection.CAPTURED);
        updateBusyUi();
        refreshListAndOverview(true);
    }

    public ExtensionDiscoveryService discoveryService() {
        return discoveryService;
    }

    public List<ExtensionDescriptor> displayedExtensions() {
        return List.copyOf(displayedItems);
    }

    public void selectCategory(ExtensionEntry.Status category) {
        Objects.requireNonNull(category, "category must not be null");
        switch (category) {
            case INSTALLED -> selectSection(HubSection.INSTALLED);
            case RECOMMENDED -> {
                filterCombo.getSelectionModel().select(ExtensionSearchService.Filter.IMPORT_CANDIDATES);
                selectSection(HubSection.COMPATIBILITY);
            }
            case UPDATE_AVAILABLE, AVAILABLE -> selectSection(HubSection.CAPTURED);
        }
    }

    public void selectSection(HubSection section) {
        this.activeSection = Objects.requireNonNull(section, "section must not be null");
        ToggleButton btn = sectionButtons.get(section);
        if (btn != null) {
            btn.setSelected(true);
        }
        refreshListAndOverview(false);
    }

    public void setSearchQuery(String query) {
        searchField.setText(query == null ? "" : query);
    }

    public void setFilter(ExtensionSearchService.Filter filter) {
        filterCombo.getSelectionModel().select(
            filter == null ? ExtensionSearchService.Filter.ALL : filter);
        refreshListAndOverview(false);
    }

    public void setSortOrder(ExtensionSearchService.SortOrder sortOrder) {
        sortCombo.getSelectionModel().select(
            sortOrder == null ? ExtensionSearchService.SortOrder.NAME : sortOrder);
        refreshListAndOverview(false);
    }

    public void clearFilters() {
        searchField.clear();
        filterCombo.getSelectionModel().select(ExtensionSearchService.Filter.ALL);
        sourceCombo.getSelectionModel().select("All Sources");
        sortCombo.getSelectionModel().select(ExtensionSearchService.SortOrder.NAME);
        if (activeSection == HubSection.INSTALLED
            || activeSection == HubSection.ENABLED
            || activeSection == HubSection.DISABLED
            || activeSection == HubSection.LOCAL_VSCODE) {
            selectSection(HubSection.CAPTURED);
        } else {
            refreshListAndOverview(false);
        }
    }

    public void triggerDiscoverLocalExtensions() {
        if (discoveryService.isDiscovering()) {
            notificationService.notify(
                NotificationService.Level.INFO,
                "Extension discovery is already running."
            );
            return;
        }
        selectSection(HubSection.CAPTURED);
        discoveryService.discoverLocalExtensionsAsync().thenAccept(result -> runOnFx(() -> {
            if (result.cancelled()) {
                notificationService.notify(NotificationService.Level.WARNING, result.statusMessage());
            } else if (result.success()) {
                NotificationService.Level lvl = result.usedFallback()
                    ? NotificationService.Level.WARNING : NotificationService.Level.INFO;
                notificationService.notify(lvl, result.statusMessage());
                if (!displayedItems.isEmpty() && extensionListView.getSelectionModel().getSelectedItem() == null) {
                    extensionListView.getSelectionModel().selectFirst();
                }
            } else {
                notificationService.notify(NotificationService.Level.ERROR, result.statusMessage());
            }
            refreshListAndOverview(true);
        }));
    }

    public void triggerRefreshDiscovery() {
        triggerDiscoverLocalExtensions();
    }

    public void triggerInstallVsixDialog() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Install Extension from VSIX — " + StudioMetadata.APP_NAME);
        chooser.getExtensionFilters().add(
            new FileChooser.ExtensionFilter("VSIX Extension Package (*.vsix)", "*.vsix"));
        File selected = chooser.showOpenDialog(windowOwner());
        if (selected == null) {
            return;
        }
        promptAndInstallVsixFile(selected.toPath());
    }

    public void triggerImportSelectedLocalExtension() {
        ExtensionDescriptor selected = extensionListView.getSelectionModel().getSelectedItem();
        if (selected == null || selected.localPath() == null || !Files.exists(selected.localPath())) {
            notificationService.notify(
                NotificationService.Level.WARNING,
                "Select a discovered local extension with an available folder path first."
            );
            return;
        }
        promptAndInstallOrImportDescriptor(selected);
    }

    public void triggerInspectVsixReadOnly() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Inspect VSIX Package (Read-Only) — " + StudioMetadata.APP_NAME);
        chooser.getExtensionFilters().add(
            new FileChooser.ExtensionFilter("VSIX Extension Package (*.vsix)", "*.vsix"));
        File selected = chooser.showOpenDialog(windowOwner());
        if (selected == null) {
            return;
        }
        inspectVsixPath(selected.toPath());
    }

    /**
     * Legacy alias invoked by menu/sidebar command: inspects or offers installation from VSIX.
     */
    public void triggerInstallFromVsix() {
        triggerInstallVsixDialog();
    }

    public void triggerDiscoverCustomFolder() {
        DirectoryChooser chooser = new DirectoryChooser();
        chooser.setTitle("Scan Extension Directory — " + StudioMetadata.APP_NAME);
        File selected = chooser.showDialog(windowOwner());
        if (selected == null) {
            return;
        }
        selectSection(HubSection.CAPTURED);
        discoveryService.discoverFromDirectoryAsync(selected.toPath()).thenAccept(result -> runOnFx(() -> {
            notificationService.notify(
                result.success() ? NotificationService.Level.INFO : NotificationService.Level.ERROR,
                result.statusMessage()
            );
            refreshListAndOverview(true);
        }));
    }

    public void triggerImportInventory() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Import Extension Inventory JSON — " + StudioMetadata.APP_NAME);
        chooser.getExtensionFilters().add(
            new FileChooser.ExtensionFilter("Extension Inventory JSON (*.json)", "*.json"));
        File selected = chooser.showOpenDialog(windowOwner());
        if (selected == null) {
            return;
        }
        importInventoryPath(selected.toPath());
    }

    public void importInventoryPath(Path inventoryFile) {
        try {
            ExtensionInventory inv = discoveryService.importInventoryFile(inventoryFile);
            latestVsixReport = null;
            selectSection(HubSection.CAPTURED);
            notificationService.notify(
                NotificationService.Level.INFO,
                "Imported " + inv.summary().totalDiscovered() + " extensions from " + inventoryFile.getFileName()
            );
            refreshListAndOverview(true);
        } catch (IOException ex) {
            notificationService.notify(
                NotificationService.Level.ERROR,
                "Failed to import inventory: " + ex.getMessage()
            );
        }
    }

    public void inspectVsixPath(Path vsixFile) {
        try {
            var inspected = catalogService.inspectVsixArchive(vsixFile);
            latestVsixReport = inspected.report();
            if (latestVsixReport != null) {
                detailsPane.showDescriptor(latestVsixReport.extensionDescriptor(), latestVsixReport);
            }
            notificationService.notify(
                NotificationService.Level.INFO,
                "Safely inspected VSIX: " + inspected.name() + " (" + inspected.version() + ")"
            );
            refreshOverviewBannerOnly();
        } catch (IOException ex) {
            notificationService.notify(
                NotificationService.Level.ERROR,
                "Rejected or failed VSIX inspection: " + ex.getMessage()
            );
        }
    }

    public CompletableFuture<ExtensionInstallationResult> installVsixDirect(
        Path vsixFile,
        boolean allowOverwriteOrDowngrade
    ) {
        return discoveryService.installVsixAsync(vsixFile, allowOverwriteOrDowngrade)
            .whenComplete((result, err) -> runOnFx(() -> handleInstallationCompletion(result, err)));
    }

    public CompletableFuture<ExtensionInstallationResult> importLocalDirectoryDirect(
        Path directory,
        boolean allowOverwriteOrDowngrade
    ) {
        return discoveryService.importLocalDirectoryAsync(directory, allowOverwriteOrDowngrade)
            .whenComplete((result, err) -> runOnFx(() -> handleInstallationCompletion(result, err)));
    }

    public void enableExtensionDirect(String extensionId) {
        try {
            InstalledExtension updated = discoveryService.lifecycleService().enableExtension(extensionId);
            notificationService.notify(
                NotificationService.Level.SUCCESS,
                "Enabled " + updated.displayName() + " v" + updated.activeVersion()
                    + " [" + updated.activationStatus().displayLabel() + "]"
            );
            refreshListAndOverview(false);
        } catch (ExtensionOperationException ex) {
            notificationService.notify(
                NotificationService.Level.ERROR,
                "Unable to enable extension: " + ex.getMessage()
            );
        }
    }

    public void disableExtensionDirect(String extensionId) {
        try {
            InstalledExtension updated = discoveryService.lifecycleService().disableExtension(extensionId);
            if (preferences != null) {
                preferences.setSelectedThemeId(discoveryService.themeManager().activeThemeId());
            }
            notificationService.notify(
                NotificationService.Level.INFO,
                "Disabled " + updated.displayName() + " (contributions deactivated; package preserved)."
            );
            refreshListAndOverview(false);
        } catch (ExtensionOperationException ex) {
            notificationService.notify(
                NotificationService.Level.ERROR,
                "Unable to disable extension: " + ex.getMessage()
            );
        }
    }

    public void uninstallExtensionDirect(String extensionId) {
        try {
            discoveryService.lifecycleService().uninstallExtension(extensionId);
            if (preferences != null) {
                preferences.setSelectedThemeId(discoveryService.themeManager().activeThemeId());
            }
            notificationService.notify(
                NotificationService.Level.INFO,
                "Uninstalled extension: " + extensionId
            );
            refreshListAndOverview(true);
        } catch (ExtensionOperationException ex) {
            notificationService.notify(
                NotificationService.Level.ERROR,
                "Uninstall failed: " + ex.getMessage()
            );
        }
    }

    public void switchVersionDirect(String extensionId, String targetVersion) {
        try {
            InstalledExtension updated = discoveryService.lifecycleService()
                .switchActiveVersion(extensionId, targetVersion);
            notificationService.notify(
                NotificationService.Level.SUCCESS,
                "Switched " + updated.displayName() + " active version to v" + updated.activeVersion()
            );
            refreshListAndOverview(false);
        } catch (ExtensionOperationException ex) {
            notificationService.notify(
                NotificationService.Level.ERROR,
                "Version switch failed: " + ex.getMessage()
            );
        }
    }

    public void applyThemeDirect(String themeId) {
        boolean applied = discoveryService.themeManager().setActiveThemeId(themeId);
        if (applied) {
            if (preferences != null) {
                preferences.setSelectedThemeId(discoveryService.themeManager().activeThemeId());
            }
            String label = discoveryService.themeManager().findTheme(themeId)
                .map(t -> t.displayName())
                .orElse(themeId);
            notificationService.notify(NotificationService.Level.SUCCESS, "Applied theme: " + label);
            detailsPane.render();
        } else {
            notificationService.notify(
                NotificationService.Level.WARNING,
                "Theme unavailable; restored Midnight Violet."
            );
        }
    }

    public void triggerCancelDiscovery() {
        boolean stopped = discoveryService.cancelDiscovery();
        notificationService.notify(
            NotificationService.Level.WARNING,
            stopped ? "Cancelled running extension operation." : "Cancellation signal sent."
        );
    }

    public void openExtensionsStorageDirectory() {
        Path root = discoveryService.storagePaths().rootDirectory();
        try {
            discoveryService.storagePaths().ensureDirectoriesExist();
            if (Desktop.isDesktopSupported()) {
                Desktop.getDesktop().open(root.toFile());
            } else {
                notificationService.notify(NotificationService.Level.INFO, "Storage directory: " + root);
            }
        } catch (IOException | UnsupportedOperationException ex) {
            notificationService.notify(
                NotificationService.Level.INFO,
                "RKCC Extensions Storage: " + root
            );
        }
    }

    private void promptAndInstallVsixFile(Path vsixFile) {
        try {
            ExtensionInstallationPlan plan = discoveryService.installationService().prepareVsixInstallPlan(vsixFile);
            if (!ExtensionInstallationPreviewDialog.showAndConfirm(plan, windowOwner())) {
                return;
            }
            boolean allowOverwrite = plan.operationKind() == ExtensionInstallationPlan.OperationKind.REINSTALL
                || plan.operationKind() == ExtensionInstallationPlan.OperationKind.DOWNGRADE;
            installVsixDirect(vsixFile, allowOverwrite);
        } catch (ExtensionOperationException ex) {
            notificationService.notify(
                NotificationService.Level.ERROR,
                "Package validation rejected VSIX: " + ex.getMessage()
            );
        }
    }

    private void promptAndInstallOrImportDescriptor(ExtensionDescriptor descriptor) {
        if (descriptor == null || descriptor.localPath() == null) {
            return;
        }
        Path path = descriptor.localPath();
        if (Files.isRegularFile(path)) {
            promptAndInstallVsixFile(path);
            return;
        }
        if (!Files.isDirectory(path)) {
            notificationService.notify(
                NotificationService.Level.ERROR,
                "Local extension directory does not exist: " + path
            );
            return;
        }
        try {
            ExtensionInstallationPlan plan =
                discoveryService.installationService().prepareLocalDirectoryImportPlan(path);
            if (!ExtensionInstallationPreviewDialog.showAndConfirm(plan, windowOwner())) {
                return;
            }
            boolean allowOverwrite = plan.operationKind() == ExtensionInstallationPlan.OperationKind.REINSTALL
                || plan.operationKind() == ExtensionInstallationPlan.OperationKind.DOWNGRADE;
            importLocalDirectoryDirect(path, allowOverwrite);
        } catch (ExtensionOperationException ex) {
            notificationService.notify(
                NotificationService.Level.ERROR,
                "Local extension import rejected: " + ex.getMessage()
            );
        }
    }

    private void confirmAndUninstall(InstalledExtension extension) {
        ButtonType uninstallType = new ButtonType("Uninstall", ButtonBar.ButtonData.OK_DONE);
        ButtonType cancelType = new ButtonType("Cancel", ButtonBar.ButtonData.CANCEL_CLOSE);
        Alert alert = new Alert(
            Alert.AlertType.CONFIRMATION,
            "Remove " + extension.displayName() + " (" + extension.extensionId()
                + ") and its active declarative contributions from RKCC Studio storage?",
            uninstallType,
            cancelType
        );
        if (windowOwner() != null) {
            alert.initOwner(windowOwner());
        }
        alert.setTitle("Uninstall Extension — " + StudioMetadata.APP_NAME);
        alert.setHeaderText("Confirm Extension Uninstallation");
        if (alert.showAndWait().orElse(cancelType) == uninstallType) {
            uninstallExtensionDirect(extension.extensionId());
        }
    }

    private void handleInstallationCompletion(ExtensionInstallationResult result, Throwable err) {
        if (err != null) {
            notificationService.notify(
                NotificationService.Level.ERROR,
                "Installation failed: " + err.getMessage()
            );
            refreshListAndOverview(false);
            return;
        }
        if (result == null) {
            return;
        }
        if (result.success()) {
            notificationService.notify(
                NotificationService.Level.SUCCESS,
                "Installed " + result.displayName() + " v" + result.version()
                    + " [" + result.activationStatus().displayLabel() + "]"
            );
            selectSection(HubSection.INSTALLED);
            selectExtensionById(result.extensionId());
        } else if (result.cancelled()) {
            notificationService.notify(
                NotificationService.Level.WARNING,
                "Extension installation cancelled cleanly."
            );
        } else {
            notificationService.notify(
                NotificationService.Level.ERROR,
                "Installation rejected: " + result.failureReason()
            );
        }
        refreshListAndOverview(false);
    }

    private void selectExtensionById(String extensionId) {
        for (ExtensionDescriptor item : displayedItems) {
            if (item.extensionId().equalsIgnoreCase(extensionId)) {
                extensionListView.getSelectionModel().select(item);
                extensionListView.scrollTo(item);
                break;
            }
        }
    }

    private VBox buildHeader() {
        FontIcon icon = new FontIcon(Codicons.EXTENSIONS);
        icon.getStyleClass().add("action-row-icon");

        Label title = new Label("Extensions Hub");
        title.getStyleClass().add("welcome-title");
        title.setStyle("-fx-font-size: 20px;");

        Label subtitle = new Label(
            "Local VSIX installation, declarative resource activation & VS Code capture · Storage: "
                + discoveryService.storagePaths().rootDirectory()
        );
        subtitle.getStyleClass().add("welcome-subtitle");
        subtitle.setWrapText(true);

        VBox titleBox = new VBox(2, title, subtitle);
        HBox.setHgrow(titleBox, Priority.ALWAYS);

        countersBadge.getStyleClass().addAll("ext-pill", "ext-badge-manifest");
        countersBadge.setMinWidth(Region.USE_PREF_SIZE);

        HBox titleRow = new HBox(12, icon, titleBox, countersBadge);
        titleRow.setAlignment(Pos.CENTER_LEFT);

        installVsixBtn.setGraphic(new FontIcon(Codicons.CLOUD_DOWNLOAD));
        installVsixBtn.getStyleClass().add("primary-button");
        installVsixBtn.setOnAction(e -> triggerInstallVsixDialog());

        importLocalSelectedBtn.setGraphic(new FontIcon(Codicons.PACKAGE));
        importLocalSelectedBtn.getStyleClass().add("secondary-button");
        importLocalSelectedBtn.setOnAction(e -> triggerImportSelectedLocalExtension());

        discoverBtn.setGraphic(new FontIcon(Codicons.SEARCH));
        discoverBtn.getStyleClass().add("secondary-button");
        discoverBtn.setOnAction(e -> triggerDiscoverLocalExtensions());

        refreshBtn.setGraphic(new FontIcon(Codicons.REFRESH));
        refreshBtn.getStyleClass().add("secondary-button");
        refreshBtn.setOnAction(e -> triggerRefreshDiscovery());

        importInventoryBtn.setGraphic(new FontIcon(Codicons.NEW_FILE));
        importInventoryBtn.getStyleClass().add("secondary-button");
        importInventoryBtn.setOnAction(e -> triggerImportInventory());

        inspectVsixBtn.setGraphic(new FontIcon(Codicons.ARCHIVE));
        inspectVsixBtn.getStyleClass().add("secondary-button");
        inspectVsixBtn.setOnAction(e -> triggerInspectVsixReadOnly());

        scanFolderBtn.setGraphic(new FontIcon(Codicons.FOLDER_OPENED));
        scanFolderBtn.getStyleClass().add("secondary-button");
        scanFolderBtn.setOnAction(e -> triggerDiscoverCustomFolder());

        cancelBtn.setGraphic(new FontIcon(Codicons.DEBUG_STOP));
        cancelBtn.getStyleClass().add("secondary-button");
        cancelBtn.setOnAction(e -> triggerCancelDiscovery());

        FlowPane actionsPane = new FlowPane(8, 6,
            installVsixBtn, importLocalSelectedBtn, discoverBtn, refreshBtn,
            importInventoryBtn, inspectVsixBtn, scanFolderBtn, cancelBtn);
        actionsPane.setAlignment(Pos.CENTER_LEFT);

        searchField.setPromptText("Search by extension name, ID, publisher, category, or contribution point...");
        searchField.getStyleClass().add("studio-input");
        searchField.setPrefWidth(260);
        searchField.setMinWidth(180);
        searchField.textProperty().addListener((obs, o, n) -> refreshListAndOverview(false));

        configureFilterControls();

        clearFiltersBtn.getStyleClass().add("secondary-button");
        clearFiltersBtn.setOnAction(e -> clearFilters());

        resultCountLabel.getStyleClass().add("status-item-accent");

        FlowPane searchAndFilters = new FlowPane(8, 6,
            searchField, filterCombo, sourceCombo, sortCombo, clearFiltersBtn, resultCountLabel);
        searchAndFilters.setAlignment(Pos.CENTER_LEFT);

        operationProgress.getStyleClass().add("ext-progress-bar");
        operationProgress.setPrefWidth(120);
        operationProgress.setProgress(ProgressBar.INDETERMINATE_PROGRESS);

        statusSummaryLabel.getStyleClass().add("ext-card-meta");
        statusSummaryLabel.setMinWidth(Region.USE_PREF_SIZE);

        FlowPane tabsRow = new FlowPane(
            6, 6,
            sectionTab(HubSection.CAPTURED),
            sectionTab(HubSection.INSTALLED),
            sectionTab(HubSection.ENABLED),
            sectionTab(HubSection.DISABLED),
            sectionTab(HubSection.LOCAL_VSCODE),
            sectionTab(HubSection.DISCOVER),
            sectionTab(HubSection.COMPATIBILITY),
            operationProgress,
            statusSummaryLabel
        );
        tabsRow.setAlignment(Pos.CENTER_LEFT);

        VBox header = new VBox(10, titleRow, actionsPane, searchAndFilters, tabsRow);
        header.getStyleClass().add("hub-header");
        header.setPadding(new Insets(16, 20, 12, 20));
        return header;
    }

    private void configureFilterControls() {
        filterCombo.setItems(FXCollections.observableArrayList(ExtensionSearchService.Filter.values()));
        filterCombo.setConverter(new StringConverter<>() {
            @Override
            public String toString(ExtensionSearchService.Filter f) {
                return f == null ? "" : "Filter: " + f.displayLabel();
            }

            @Override
            public ExtensionSearchService.Filter fromString(String s) {
                return ExtensionSearchService.Filter.ALL;
            }
        });
        filterCombo.getStyleClass().add("studio-combo");
        filterCombo.getSelectionModel().select(ExtensionSearchService.Filter.ALL);
        filterCombo.setOnAction(e -> refreshListAndOverview(false));

        sourceCombo.setItems(FXCollections.observableArrayList(
            "All Sources",
            ExtensionSource.Kind.VSIX_PACKAGE.displayLabel(),
            ExtensionSource.Kind.VSCODE_DEFAULT_DIR.displayLabel(),
            ExtensionSource.Kind.VSCODE_CLI.displayLabel(),
            ExtensionSource.Kind.VSCODE_INSIDERS_DIR.displayLabel(),
            ExtensionSource.Kind.USER_EXTENSIONS_DIR.displayLabel(),
            ExtensionSource.Kind.IMPORTED_INVENTORY.displayLabel()
        ));
        sourceCombo.getStyleClass().add("studio-combo");
        sourceCombo.getSelectionModel().selectFirst();
        sourceCombo.setOnAction(e -> refreshListAndOverview(false));

        sortCombo.setItems(FXCollections.observableArrayList(ExtensionSearchService.SortOrder.values()));
        sortCombo.setConverter(new StringConverter<>() {
            @Override
            public String toString(ExtensionSearchService.SortOrder s) {
                return s == null ? "" : "Sort: " + s.displayLabel();
            }

            @Override
            public ExtensionSearchService.SortOrder fromString(String string) {
                return ExtensionSearchService.SortOrder.NAME;
            }
        });
        sortCombo.getStyleClass().add("studio-combo");
        sortCombo.getSelectionModel().select(ExtensionSearchService.SortOrder.NAME);
        sortCombo.setOnAction(e -> refreshListAndOverview(false));
    }

    private SplitPane buildBody() {
        extensionListView.getStyleClass().add("ext-list-view");
        extensionListView.setCellFactory(lv -> new ExtensionCardListCell(
            searchField::getText,
            id -> discoveryService.installedRegistry().findById(id),
            new ExtensionCardListCell.CardActionHandler() {
                @Override
                public void onInstallOrImport(ExtensionDescriptor descriptor) {
                    promptAndInstallOrImportDescriptor(descriptor);
                }

                @Override
                public void onEnable(InstalledExtension extension) {
                    enableExtensionDirect(extension.extensionId());
                }

                @Override
                public void onDisable(InstalledExtension extension) {
                    disableExtensionDirect(extension.extensionId());
                }

                @Override
                public void onUninstall(InstalledExtension extension) {
                    confirmAndUninstall(extension);
                }
            }
        ));
        extensionListView.getSelectionModel().selectedItemProperty().addListener((obs, oldSel, newSel) -> {
            updateImportSelectedButtonState(newSel);
            detailsPane.showDescriptor(newSel, latestVsixReport);
        });

        listHolder.getChildren().add(extensionListView);
        listHolder.setMinWidth(320);

        VBox rightRoot = new VBox(12, rightOverviewContainer, detailsPane);
        rightRoot.setPadding(new Insets(14, 20, 16, 16));

        ScrollPane detailsScroll = new ScrollPane(rightRoot);
        detailsScroll.getStyleClass().add("welcome-scroll");
        detailsScroll.setFitToWidth(true);
        detailsScroll.setMinWidth(340);

        SplitPane split = new SplitPane(listHolder, detailsScroll);
        split.getStyleClass().add("editor-group-split");
        split.setDividerPositions(0.45);
        return split;
    }

    private ToggleButton sectionTab(HubSection section) {
        ToggleButton btn = new ToggleButton(section.label());
        btn.setToggleGroup(sectionGroup);
        btn.setUserData(section);
        btn.getStyleClass().add("hub-category-tab");
        btn.setOnAction(e -> selectSection(section));
        sectionButtons.put(section, btn);
        return btn;
    }

    private void updateBusyUi() {
        boolean busy = discoveryService.isDiscovering() || discoveryService.isOperating();
        operationProgress.setVisible(busy);
        operationProgress.setManaged(busy);
        cancelBtn.setDisable(!busy);
        discoverBtn.setDisable(busy);
        refreshBtn.setDisable(busy);
        installVsixBtn.setDisable(busy);
        updateImportSelectedButtonState(extensionListView.getSelectionModel().getSelectedItem());
    }

    private void updateImportSelectedButtonState(ExtensionDescriptor selected) {
        boolean busy = discoveryService.isDiscovering() || discoveryService.isOperating();
        boolean canImport = !busy
            && selected != null
            && selected.localPath() != null
            && Files.exists(selected.localPath());
        importLocalSelectedBtn.setDisable(!canImport);
    }

    private List<ExtensionDescriptor> mergedAllPool() {
        Map<String, ExtensionDescriptor> byInstanceOrId = new LinkedHashMap<>();
        List<ExtensionDescriptor> merged = new ArrayList<>();

        for (ExtensionDescriptor inst : discoveryService.installedRegistry().toDescriptors()) {
            byInstanceOrId.put(inst.extensionId().toLowerCase(Locale.ROOT), inst);
            merged.add(inst);
        }
        for (ExtensionDescriptor disc : discoveryService.registry().allExtensions()) {
            if (!byInstanceOrId.containsKey(disc.extensionId().toLowerCase(Locale.ROOT))
                || disc.duplicateVersion()) {
                merged.add(disc);
            }
        }
        return merged;
    }

    private void refreshListAndOverview(boolean resetSelectionIfMissing) {
        var installedList = discoveryService.installedRegistry().allInstalled();
        var enabledList = discoveryService.installedRegistry().enabledExtensions();
        countersBadge.setText("Installed: " + installedList.size() + "  ·  Enabled: " + enabledList.size());

        ToggleButton instBtn = sectionButtons.get(HubSection.INSTALLED);
        if (instBtn != null) {
            instBtn.setText("Installed (" + installedList.size() + ")");
        }
        ToggleButton enBtn = sectionButtons.get(HubSection.ENABLED);
        if (enBtn != null) {
            enBtn.setText("Enabled (" + enabledList.size() + ")");
        }

        List<ExtensionDescriptor> basePool = switch (activeSection) {
            case INSTALLED -> discoveryService.installedRegistry().toDescriptors();
            case ENABLED -> discoveryService.installedRegistry().enabledExtensions().stream()
                .map(InstalledExtension::toDescriptor)
                .toList();
            case DISABLED -> discoveryService.installedRegistry().disabledExtensions().stream()
                .map(InstalledExtension::toDescriptor)
                .toList();
            case LOCAL_VSCODE -> discoveryService.registry().allExtensions().stream()
                .filter(d -> d.installationSource() == ExtensionSource.Kind.VSCODE_DEFAULT_DIR
                    || d.installationSource() == ExtensionSource.Kind.VSCODE_INSIDERS_DIR
                    || d.installationSource() == ExtensionSource.Kind.VSCODE_CLI)
                .toList();
            case CAPTURED, DISCOVER, COMPATIBILITY -> mergedAllPool();
        };

        ExtensionSource.Kind explicitSource = resolveSelectedSourceFilter();
        ExtensionSearchService.Filter activeFilter = filterCombo.getValue();
        ExtensionSearchService.SortOrder activeSort = sortCombo.getValue();

        List<ExtensionDescriptor> filtered = discoveryService.searchService().query(
            basePool,
            searchField.getText(),
            activeFilter,
            explicitSource,
            activeSort,
            discoveryService.installedRegistry()
        );

        ExtensionDescriptor previouslySelected = extensionListView.getSelectionModel().getSelectedItem();
        displayedItems.setAll(filtered);
        extensionListView.refresh();

        resultCountLabel.setText("Showing " + filtered.size() + " of " + basePool.size());

        if (filtered.isEmpty()) {
            listHolder.getChildren().setAll(buildEmptyListState(basePool.isEmpty()));
            updateImportSelectedButtonState(null);
            if (resetSelectionIfMissing) {
                detailsPane.showDescriptor(null, latestVsixReport);
            }
        } else {
            listHolder.getChildren().setAll(extensionListView);
            if (previouslySelected != null) {
                filtered.stream()
                    .filter(d -> d.extensionId().equalsIgnoreCase(previouslySelected.extensionId()))
                    .findFirst()
                    .ifPresentOrElse(
                        match -> {
                            extensionListView.getSelectionModel().select(match);
                            detailsPane.showDescriptor(match, latestVsixReport);
                        },
                        () -> extensionListView.getSelectionModel().selectFirst()
                    );
            } else if (resetSelectionIfMissing || detailsPane.getChildren().isEmpty()) {
                extensionListView.getSelectionModel().selectFirst();
            }
        }

        refreshOverviewBannerOnly();
    }

    private void refreshOverviewBannerOnly() {
        rightOverviewContainer.getChildren().clear();
        ExtensionInventory inv = discoveryService.registry().currentInventory();

        if (activeSection == HubSection.DISCOVER) {
            rightOverviewContainer.getChildren().add(buildDiscoverSourcesPanel(inv));
        } else if (activeSection == HubSection.COMPATIBILITY) {
            rightOverviewContainer.getChildren().add(buildCompatibilitySummaryPanel(inv));
        }
    }

    private VBox buildDiscoverSourcesPanel(ExtensionInventory inv) {
        VBox panel = new VBox(8);
        panel.getStyleClass().add("surface-panel");

        Label title = new Label("Discovery Sources & Extension Storage");
        title.getStyleClass().add("section-heading");

        StringBuilder sb = new StringBuilder();
        sb.append("Last Capture Timestamp: ")
            .append(inv.captureTimestamp().isBlank() ? "Not run yet" : inv.captureTimestamp())
            .append("\nSchema Version: ").append(inv.schemaVersion())
            .append("  ·  Installed Extensions Storage: ").append(discoveryService.storagePaths().installedDirectory())
            .append("  ·  Inventory File: ").append(discoveryService.storagePaths().defaultInventoryFile())
            .append("\n\nActive & Inspected Sources:\n");
        if (inv.discoverySources().isEmpty()) {
            sb.append("  • No capture executed yet. Click \"Discover Local Extensions\" to inspect VS Code CLI & local folders read-only.");
        } else {
            for (var src : inv.discoverySources()) {
                sb.append("  • [").append(src.available() ? "OK" : "UNAVAILABLE").append("] ")
                    .append(src.sourceType().displayLabel())
                    .append(" — ").append(src.location())
                    .append(" (").append(src.discoveredCount()).append(" entries)");
                if (!src.notes().isBlank()) {
                    sb.append(" · ").append(src.notes());
                }
                sb.append('\n');
            }
        }

        Label body = new Label(sb.toString().trim());
        body.getStyleClass().add("recent-entry-path");
        body.setWrapText(true);

        Button openDirBtn = new Button("Open RKCC Extensions Storage Directory");
        openDirBtn.setGraphic(new FontIcon(Codicons.FOLDER_OPENED));
        openDirBtn.getStyleClass().add("secondary-button");
        openDirBtn.setOnAction(e -> openExtensionsStorageDirectory());

        panel.getChildren().addAll(title, body, openDirBtn);
        return panel;
    }

    private VBox buildCompatibilitySummaryPanel(ExtensionInventory inv) {
        VBox panel = new VBox(8);
        panel.getStyleClass().add("surface-panel");

        Label title = new Label("Compatibility Breakdown");
        title.getStyleClass().add("section-heading");

        var s = inv.summary();
        int installedCount = discoveryService.installedRegistry().allInstalled().size();
        int enabledCount = discoveryService.installedRegistry().enabledExtensions().size();
        Label stats = new Label(
            "Discovered: " + s.totalDiscovered()
                + "  ·  Installed: " + installedCount
                + "  ·  Enabled: " + enabledCount
                + "  ·  Import Candidates: " + s.importCandidates()
                + "  ·  Requires Host: " + s.requiresHostCount()
                + "  ·  Invalid: " + s.invalidManifests()
        );
        stats.getStyleClass().add("empty-state-body");
        stats.setWrapText(true);

        FlowPane quickFilters = new FlowPane(8, 8);
        quickFilters.getChildren().addAll(
            quickFilterChip("Installed Extensions", ExtensionSearchService.Filter.INSTALLED),
            quickFilterChip("Enabled Extensions", ExtensionSearchService.Filter.ENABLED),
            quickFilterChip("Import Candidates", ExtensionSearchService.Filter.IMPORT_CANDIDATES),
            quickFilterChip("Themes", ExtensionSearchService.Filter.THEMES),
            quickFilterChip("Snippets", ExtensionSearchService.Filter.SNIPPETS),
            quickFilterChip("Language Support", ExtensionSearchService.Filter.LANGUAGES),
            quickFilterChip("Syntax Grammars", ExtensionSearchService.Filter.GRAMMARS),
            quickFilterChip("Requires Host", ExtensionSearchService.Filter.REQUIRES_HOST),
            quickFilterChip("Invalid Manifests", ExtensionSearchService.Filter.INVALID)
        );

        panel.getChildren().addAll(title, stats, quickFilters);
        return panel;
    }

    private Button quickFilterChip(String label, ExtensionSearchService.Filter filter) {
        Button chip = new Button(label);
        chip.getStyleClass().add("secondary-button");
        chip.setOnAction(e -> {
            filterCombo.getSelectionModel().select(filter);
            selectSection(HubSection.CAPTURED);
        });
        return chip;
    }

    private VBox buildEmptyListState(boolean poolEmpty) {
        VBox box = new VBox(10);
        box.getStyleClass().add("surface-panel");
        box.setPadding(new Insets(18));

        String heading;
        String message;
        if (activeSection == HubSection.INSTALLED && poolEmpty) {
            heading = "No Extensions Installed Yet";
            message = "Use \"Install from VSIX...\" to install a validated local .vsix package, or discover "
                + "local VS Code extensions and click \"Import\" on a compatible declarative extension.";
        } else if (activeSection == HubSection.ENABLED && poolEmpty) {
            heading = "No Enabled Extensions";
            message = "Install or enable an extension to activate its compatible themes, snippets, or language configurations.";
        } else if (activeSection == HubSection.DISABLED && poolEmpty) {
            heading = "No Disabled Extensions";
            message = "Extensions disabled via lifecycle controls retain their installed files and appear here.";
        } else if (poolEmpty) {
            heading = "No Extensions Available Yet";
            message = "Click \"Install from VSIX...\", \"Discover Local Extensions\", or \"Import Inventory...\".";
        } else {
            heading = "No Matching Extensions";
            message = "No extensions match your current search query or filter criteria.";
        }

        Label title = new Label(heading);
        title.getStyleClass().add("empty-state-title");

        Label body = new Label(message);
        body.getStyleClass().add("empty-state-body");
        body.setWrapText(true);

        HBox buttons = new HBox(8);
        if (poolEmpty) {
            Button vsixCta = new Button("Install from VSIX...");
            vsixCta.getStyleClass().add("primary-button");
            vsixCta.setOnAction(e -> triggerInstallVsixDialog());
            Button discCta = new Button("Discover Local Extensions");
            discCta.getStyleClass().add("secondary-button");
            discCta.setOnAction(e -> triggerDiscoverLocalExtensions());
            buttons.getChildren().addAll(vsixCta, discCta);
        } else {
            Button resetBtn = new Button("Clear Filters");
            resetBtn.getStyleClass().add("secondary-button");
            resetBtn.setOnAction(e -> clearFilters());
            buttons.getChildren().add(resetBtn);
        }

        box.getChildren().addAll(title, body, buttons);
        VBox wrapper = new VBox(box);
        wrapper.setPadding(new Insets(14, 14, 14, 18));
        return wrapper;
    }

    private ExtensionSource.Kind resolveSelectedSourceFilter() {
        String selected = sourceCombo.getValue();
        if (selected == null || "All Sources".equals(selected)) {
            return null;
        }
        for (ExtensionSource.Kind kind : ExtensionSource.Kind.values()) {
            if (kind.displayLabel().equals(selected)) {
                return kind;
            }
        }
        return null;
    }

    private Window windowOwner() {
        return getScene() != null ? getScene().getWindow() : null;
    }

    private static void runOnFx(Runnable action) {
        if (Platform.isFxApplicationThread()) {
            action.run();
        } else {
            Platform.runLater(action);
        }
    }
}
