package rkcc.studio.ui;

import javafx.animation.PauseTransition;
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
import javafx.util.Duration;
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
import rkcc.studio.marketplace.MarketplaceCacheRepository;
import rkcc.studio.marketplace.MarketplaceHttpClient;
import rkcc.studio.marketplace.MarketplaceModels;
import rkcc.studio.marketplace.MarketplaceService;
import rkcc.studio.marketplace.MarketplaceTargetPlatform;
import rkcc.studio.marketplace.OpenVsxClient;
import rkcc.studio.marketplace.VsixDownloadService;
import rkcc.studio.services.NotificationService;
import rkcc.studio.settings.EditorPreferences;
import rkcc.studio.ui.extensions.ExtensionCardListCell;
import rkcc.studio.ui.extensions.ExtensionDetailsPane;
import rkcc.studio.ui.extensions.ExtensionInstallationPreviewDialog;
import rkcc.studio.ui.extensions.MarketplaceCardListCell;
import rkcc.studio.ui.extensions.MarketplaceDetailsPane;
import rkcc.studio.ui.extensions.MarketplaceIconLoader;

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
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Functional Midnight Violet Extensions Hub supporting local VSIX installation, local extension
 * import, transactional lifecycle management (enable, disable, uninstall, version switch),
 * discovery, compatibility analysis, and safe archive inspection.
 */
public final class ExtensionsHubView extends BorderPane {

    public enum HubSection {
        CAPTURED("All Extensions"),
        MARKETPLACE("Marketplace"),
        INSTALLED("Installed"),
        UPDATES("Updates"),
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
    private final MarketplaceService marketplaceService;
    private final NotificationService notificationService;
    private final EditorPreferences preferences;

    private final TextField searchField = new TextField();
    private final ComboBox<ExtensionSearchService.Filter> filterCombo = new ComboBox<>();
    private final ComboBox<String> sourceCombo = new ComboBox<>();
    private final ComboBox<ExtensionSearchService.SortOrder> sortCombo = new ComboBox<>();
    private final ComboBox<String> mktCategoryCombo = new ComboBox<>();
    private final ComboBox<MarketplaceModels.SortBy> mktSortCombo = new ComboBox<>();
    private final ComboBox<MarketplaceModels.SortDirection> mktDirectionCombo = new ComboBox<>();
    private final ComboBox<MarketplaceModels.CompatibilityFilter> mktCompatibilityCombo = new ComboBox<>();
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
    private final Button mktRefreshBtn = new Button("Refresh Marketplace");
    private final Button mktCheckUpdatesBtn = new Button("Check Updates");
    private final Button mktUpdateAllBtn = new Button("Update All (0)");
    private final Button mktLoadMoreBtn = new Button("Load More Results");

    private final ToggleGroup sectionGroup = new ToggleGroup();
    private final Map<HubSection, ToggleButton> sectionButtons = new LinkedHashMap<>();
    private final ObservableList<ExtensionDescriptor> displayedItems = FXCollections.observableArrayList();
    private final ListView<ExtensionDescriptor> extensionListView = new ListView<>(displayedItems);

    private final ObservableList<MarketplaceModels.ExtensionSummary> displayedMarketplaceItems =
        FXCollections.observableArrayList();
    private final ListView<MarketplaceModels.ExtensionSummary> marketplaceListView =
        new ListView<>(displayedMarketplaceItems);
    private final List<MarketplaceModels.ExtensionSummary> loadedMarketplaceResults = new ArrayList<>();
    private final Map<String, MarketplaceModels.ExtensionSummary> marketplaceSummaryById = new LinkedHashMap<>();
    private final Map<String, MarketplaceModels.CompatibilityAssessment> inspectedCompatibilityById =
        new ConcurrentHashMap<>();
    private final Map<String, AtomicBoolean> activeMarketplaceCancels = new ConcurrentHashMap<>();
    private final AtomicLong uiSearchSequence = new AtomicLong(0);
    private final AtomicLong uiDetailsSequence = new AtomicLong(0);
    private final PauseTransition marketplaceSearchDebounce = new PauseTransition(Duration.millis(320));

    private final HBox marketplaceStatusBanner = new HBox(10);
    private final Label marketplaceBannerLabel = new Label();
    private final Button marketplaceBannerActionBtn = new Button("Retry");
    private final StackPane marketplaceCenterHolder = new StackPane();
    private final VBox marketplaceListContainer = new VBox(6);
    private final HBox marketplacePaginationBar = new HBox(8);
    private final StackPane listHolder = new StackPane();
    private final VBox rightOverviewContainer = new VBox(12);
    private final ExtensionDetailsPane detailsPane;
    private final MarketplaceIconLoader iconLoader;
    private final MarketplaceDetailsPane marketplaceDetailsPane;

    private HubSection activeSection = HubSection.CAPTURED;
    private VsixInspectionService.VsixInspectionReport latestVsixReport;
    private MarketplaceModels.Pagination lastMarketplacePagination = new MarketplaceModels.Pagination(0, 20, 0);
    private boolean marketplaceInitialLoaded = false;
    private boolean marketplaceLoading = false;
    private boolean marketplaceHasMore = false;
    private MarketplaceModels.RegistryError lastMarketplaceError = null;
    private boolean lastMarketplaceFromCache = false;
    private boolean suppressSearchDebounce = false;

    public ExtensionsHubView(
        ExtensionCatalogService catalogService,
        NotificationService notificationService
    ) {
        this(catalogService, null, notificationService, null);
    }

    public ExtensionsHubView(
        ExtensionCatalogService catalogService,
        NotificationService notificationService,
        EditorPreferences preferences
    ) {
        this(catalogService, null, notificationService, preferences);
    }

    public ExtensionsHubView(
        ExtensionCatalogService catalogService,
        MarketplaceService marketplaceService,
        NotificationService notificationService,
        EditorPreferences preferences
    ) {
        this.catalogService = Objects.requireNonNull(catalogService, "catalogService must not be null");
        this.discoveryService = catalogService.discoveryService();
        this.notificationService = Objects.requireNonNull(
            notificationService, "notificationService must not be null");
        this.preferences = preferences;
        this.marketplaceService = marketplaceService != null
            ? marketplaceService
            : createDefaultMarketplaceService(discoveryService, preferences);
        this.iconLoader = new MarketplaceIconLoader(this.marketplaceService.httpClient());

        this.marketplaceDetailsPane = new MarketplaceDetailsPane(
            notificationService,
            iconLoader,
            new MarketplaceDetailsPane.ActionHandler() {
                @Override
                public void onVersionOrPlatformSelected(
                    MarketplaceModels.ExtensionId id,
                    String version,
                    MarketplaceTargetPlatform platform
                ) {
                    loadMarketplaceDetailsById(id, version, platform, true, false);
                }

                @Override
                public void onInstallOrUpdate(
                    MarketplaceModels.ExtensionSummary summary,
                    String version,
                    MarketplaceTargetPlatform platform
                ) {
                    startMarketplaceInstallFlow(summary.id(), version, platform);
                }

                @Override
                public void onCancelInstall(MarketplaceModels.ExtensionId id) {
                    cancelMarketplaceOperation(id.canonicalId());
                }

                @Override
                public void onEnable(InstalledExtension installed) {
                    enableExtensionDirect(installed.extensionId());
                }

                @Override
                public void onDisable(InstalledExtension installed) {
                    disableExtensionDirect(installed.extensionId());
                }

                @Override
                public void onUninstall(InstalledExtension installed) {
                    confirmAndUninstall(installed);
                }

                @Override
                public void onSwitchInstalledVersion(InstalledExtension installed, String version) {
                    switchVersionDirect(installed.extensionId(), version);
                }

                @Override
                public void onRetryDetails(MarketplaceModels.ExtensionId id) {
                    loadMarketplaceDetailsById(id, "", MarketplaceTargetPlatform.detectHostPlatform(), true, true);
                }
            }
        );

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

        marketplaceSearchDebounce.setOnFinished(e -> triggerMarketplaceSearch(true, false));

        selectSection(HubSection.CAPTURED);
        updateBusyUi();
        refreshListAndOverview(true);
    }

    private static MarketplaceService createDefaultMarketplaceService(
        ExtensionDiscoveryService discoveryService,
        EditorPreferences preferences
    ) {
        MarketplaceHttpClient http = new MarketplaceHttpClient();
        MarketplaceCacheRepository cache = new MarketplaceCacheRepository(discoveryService.storagePaths());
        java.util.function.Supplier<String> urlSup = preferences != null
            ? preferences::marketplaceRegistryUrl
            : () -> OpenVsxClient.DEFAULT_REGISTRY_URL;
        java.util.function.Supplier<java.time.Duration> ttlSup = preferences != null
            ? () -> java.time.Duration.ofHours(Math.max(1, preferences.marketplaceCacheTtlHours()))
            : () -> MarketplaceCacheRepository.DEFAULT_TTL;
        OpenVsxClient client = new OpenVsxClient(http, cache, urlSup, ttlSup);
        VsixDownloadService downloader = new VsixDownloadService(discoveryService.storagePaths(), http);
        return new MarketplaceService(discoveryService, http, cache, client, downloader);
    }

    public MarketplaceService marketplaceService() {
        return marketplaceService;
    }

    public void openMarketplaceSection() {
        selectSection(HubSection.MARKETPLACE);
    }

    public void openUpdatesSection() {
        selectSection(HubSection.UPDATES);
        triggerCheckForUpdates(false);
    }

    public void shutdownMarketplace() {
        marketplaceSearchDebounce.stop();
        for (AtomicBoolean cancel : activeMarketplaceCancels.values()) {
            cancel.set(true);
        }
        iconLoader.shutdown();
        marketplaceService.shutdown();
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
        updateModeVisibility();
        if (section == HubSection.MARKETPLACE && !marketplaceInitialLoaded && !marketplaceLoading) {
            triggerMarketplaceSearch(true, false);
        } else if (section == HubSection.UPDATES && marketplaceService.lastDiscoveredUpdates().isEmpty()) {
            refreshListAndOverview(false);
            triggerCheckForUpdates(false);
        } else {
            refreshListAndOverview(false);
        }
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
        suppressSearchDebounce = true;
        try {
            searchField.clear();
        } finally {
            suppressSearchDebounce = false;
        }
        if (isMarketplaceSection()) {
            mktCategoryCombo.getSelectionModel().select("All Categories");
            mktSortCombo.getSelectionModel().select(MarketplaceModels.SortBy.DOWNLOAD_COUNT);
            mktDirectionCombo.getSelectionModel().select(MarketplaceModels.SortDirection.DESC);
            mktCompatibilityCombo.getSelectionModel().select(MarketplaceModels.CompatibilityFilter.ALL);
            if (activeSection == HubSection.MARKETPLACE) {
                triggerMarketplaceSearch(true, false);
            } else {
                refreshMarketplaceView();
            }
            return;
        }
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
        cancelBtn.setOnAction(e -> {
            if (isMarketplaceSection()) {
                marketplaceService.cancelActiveSearch();
                for (AtomicBoolean cancel : activeMarketplaceCancels.values()) {
                    cancel.set(true);
                }
                marketplaceLoading = false;
                updateBusyUi();
            } else {
                triggerCancelDiscovery();
            }
        });

        mktRefreshBtn.setGraphic(new FontIcon(Codicons.REFRESH));
        mktRefreshBtn.getStyleClass().add("secondary-button");
        mktRefreshBtn.setOnAction(e -> {
            if (activeSection == HubSection.UPDATES) {
                triggerCheckForUpdates(true);
            } else {
                triggerMarketplaceSearch(true, true);
            }
        });

        mktCheckUpdatesBtn.setGraphic(new FontIcon(Codicons.SYNC));
        mktCheckUpdatesBtn.getStyleClass().add("secondary-button");
        mktCheckUpdatesBtn.setOnAction(e -> triggerCheckForUpdates(true));

        mktUpdateAllBtn.setGraphic(new FontIcon(Codicons.CLOUD_DOWNLOAD));
        mktUpdateAllBtn.getStyleClass().add("primary-button");
        mktUpdateAllBtn.setOnAction(e -> triggerUpdateAll());

        FlowPane actionsPane = new FlowPane(8, 6,
            installVsixBtn, importLocalSelectedBtn, discoverBtn, refreshBtn,
            importInventoryBtn, inspectVsixBtn, scanFolderBtn,
            mktRefreshBtn, mktCheckUpdatesBtn, mktUpdateAllBtn, cancelBtn);
        actionsPane.setAlignment(Pos.CENTER_LEFT);

        searchField.setPromptText("Search by extension name, ID, publisher, category, or contribution point...");
        searchField.getStyleClass().add("studio-input");
        searchField.setPrefWidth(260);
        searchField.setMinWidth(180);
        searchField.textProperty().addListener((obs, o, n) -> {
            if (suppressSearchDebounce) {
                return;
            }
            if (activeSection == HubSection.MARKETPLACE) {
                marketplaceSearchDebounce.playFromStart();
            } else if (activeSection == HubSection.UPDATES) {
                refreshMarketplaceView();
            } else {
                refreshListAndOverview(false);
            }
        });

        configureFilterControls();

        clearFiltersBtn.getStyleClass().add("secondary-button");
        clearFiltersBtn.setOnAction(e -> clearFilters());

        resultCountLabel.getStyleClass().add("status-item-accent");

        FlowPane searchAndFilters = new FlowPane(8, 6,
            searchField,
            filterCombo, sourceCombo, sortCombo,
            mktCategoryCombo, mktSortCombo, mktDirectionCombo, mktCompatibilityCombo,
            clearFiltersBtn, resultCountLabel);
        searchAndFilters.setAlignment(Pos.CENTER_LEFT);

        operationProgress.getStyleClass().add("ext-progress-bar");
        operationProgress.setPrefWidth(120);
        operationProgress.setProgress(ProgressBar.INDETERMINATE_PROGRESS);

        statusSummaryLabel.getStyleClass().add("ext-card-meta");
        statusSummaryLabel.setMinWidth(Region.USE_PREF_SIZE);

        FlowPane tabsRow = new FlowPane(
            6, 6,
            sectionTab(HubSection.MARKETPLACE),
            sectionTab(HubSection.CAPTURED),
            sectionTab(HubSection.INSTALLED),
            sectionTab(HubSection.UPDATES),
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

        mktCategoryCombo.setItems(FXCollections.observableArrayList(
            marketplaceService.registryProvider().supportedCategories()
        ));
        mktCategoryCombo.getStyleClass().add("studio-combo");
        mktCategoryCombo.getSelectionModel().selectFirst();
        mktCategoryCombo.setOnAction(e -> {
            if (activeSection == HubSection.MARKETPLACE) {
                triggerMarketplaceSearch(true, false);
            }
        });

        mktSortCombo.setItems(FXCollections.observableArrayList(MarketplaceModels.SortBy.values()));
        mktSortCombo.setConverter(new StringConverter<>() {
            @Override
            public String toString(MarketplaceModels.SortBy s) {
                return s == null ? "" : "Sort: " + s.label();
            }

            @Override
            public MarketplaceModels.SortBy fromString(String string) {
                return MarketplaceModels.SortBy.DOWNLOAD_COUNT;
            }
        });
        mktSortCombo.getStyleClass().add("studio-combo");
        mktSortCombo.getSelectionModel().select(MarketplaceModels.SortBy.DOWNLOAD_COUNT);
        mktSortCombo.setOnAction(e -> {
            if (activeSection == HubSection.MARKETPLACE) {
                triggerMarketplaceSearch(true, false);
            }
        });

        mktDirectionCombo.setItems(FXCollections.observableArrayList(MarketplaceModels.SortDirection.values()));
        mktDirectionCombo.getStyleClass().add("studio-combo");
        mktDirectionCombo.getSelectionModel().select(MarketplaceModels.SortDirection.DESC);
        mktDirectionCombo.setOnAction(e -> {
            if (activeSection == HubSection.MARKETPLACE) {
                triggerMarketplaceSearch(true, false);
            }
        });

        mktCompatibilityCombo.setItems(FXCollections.observableArrayList(
            MarketplaceModels.CompatibilityFilter.values()
        ));
        mktCompatibilityCombo.getStyleClass().add("studio-combo");
        mktCompatibilityCombo.getSelectionModel().select(MarketplaceModels.CompatibilityFilter.ALL);
        mktCompatibilityCombo.setOnAction(e -> {
            if (isMarketplaceSection()) {
                refreshMarketplaceView();
            }
        });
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

        marketplaceListView.getStyleClass().add("ext-list-view");
        marketplaceListView.setCellFactory(lv -> new MarketplaceCardListCell(
            searchField::getText,
            iconLoader,
            id -> discoveryService.installedRegistry().findById(id),
            id -> activeMarketplaceCancels.containsKey(id.toLowerCase(Locale.ROOT)),
            new MarketplaceCardListCell.CardActionHandler() {
                @Override
                public void onInstallOrUpdate(MarketplaceModels.ExtensionSummary item) {
                    String preferredVer = item.version();
                    if (activeSection == HubSection.UPDATES) {
                        for (var u : marketplaceService.lastDiscoveredUpdates()) {
                            if (u.id().canonicalId().equalsIgnoreCase(item.id().canonicalId())) {
                                preferredVer = u.availableVersion();
                                break;
                            }
                        }
                    }
                    startMarketplaceInstallFlow(item.id(), preferredVer, MarketplaceTargetPlatform.detectHostPlatform());
                }

                @Override
                public void onCancelInstall(MarketplaceModels.ExtensionSummary item) {
                    cancelMarketplaceOperation(item.id().canonicalId());
                }
            }
        ));
        marketplaceListView.getSelectionModel().selectedItemProperty().addListener((obs, oldSel, newSel) -> {
            if (newSel != null) {
                loadMarketplaceDetailsForSummary(newSel, false);
            } else {
                marketplaceDetailsPane.showEmpty();
            }
        });

        marketplaceBannerLabel.getStyleClass().add("empty-state-body");
        marketplaceBannerLabel.setWrapText(true);
        HBox.setHgrow(marketplaceBannerLabel, Priority.ALWAYS);
        marketplaceBannerActionBtn.getStyleClass().add("secondary-button");
        marketplaceStatusBanner.getStyleClass().add("ext-list-banner");
        marketplaceStatusBanner.setAlignment(Pos.CENTER_LEFT);
        marketplaceStatusBanner.setPadding(new Insets(8, 12, 8, 12));
        marketplaceStatusBanner.getChildren().setAll(marketplaceBannerLabel, marketplaceBannerActionBtn);
        marketplaceStatusBanner.setVisible(false);
        marketplaceStatusBanner.setManaged(false);

        mktLoadMoreBtn.getStyleClass().add("secondary-button");
        mktLoadMoreBtn.setMaxWidth(Double.MAX_VALUE);
        mktLoadMoreBtn.setOnAction(e -> triggerLoadMoreMarketplace());
        marketplacePaginationBar.getStyleClass().add("marketplace-pagination-bar");
        marketplacePaginationBar.setAlignment(Pos.CENTER);
        marketplacePaginationBar.setPadding(new Insets(8, 12, 10, 12));
        marketplacePaginationBar.getChildren().setAll(mktLoadMoreBtn);
        HBox.setHgrow(mktLoadMoreBtn, Priority.ALWAYS);
        marketplacePaginationBar.setVisible(false);
        marketplacePaginationBar.setManaged(false);

        VBox.setVgrow(marketplaceCenterHolder, Priority.ALWAYS);
        marketplaceCenterHolder.getChildren().setAll(marketplaceListView);
        marketplaceListContainer.getStyleClass().add("marketplace-list-container");
        marketplaceListContainer.getChildren().setAll(
            marketplaceStatusBanner, marketplaceCenterHolder, marketplacePaginationBar
        );

        listHolder.getChildren().add(extensionListView);
        listHolder.setMinWidth(320);

        VBox rightRoot = new VBox(12, rightOverviewContainer, detailsPane, marketplaceDetailsPane);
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

    private boolean isMarketplaceSection() {
        return activeSection == HubSection.MARKETPLACE || activeSection == HubSection.UPDATES;
    }

    private void updateModeVisibility() {
        boolean mkt = isMarketplaceSection();

        setVisibleManaged(filterCombo, !mkt);
        setVisibleManaged(sourceCombo, !mkt);
        setVisibleManaged(sortCombo, !mkt);
        setVisibleManaged(discoverBtn, !mkt);
        setVisibleManaged(refreshBtn, !mkt);
        setVisibleManaged(importInventoryBtn, !mkt);
        setVisibleManaged(scanFolderBtn, !mkt);
        setVisibleManaged(importLocalSelectedBtn, !mkt);

        setVisibleManaged(mktCategoryCombo, activeSection == HubSection.MARKETPLACE);
        setVisibleManaged(mktSortCombo, activeSection == HubSection.MARKETPLACE);
        setVisibleManaged(mktDirectionCombo, activeSection == HubSection.MARKETPLACE);
        setVisibleManaged(mktCompatibilityCombo, mkt);
        setVisibleManaged(mktRefreshBtn, mkt);
        setVisibleManaged(mktCheckUpdatesBtn, mkt);
        setVisibleManaged(mktUpdateAllBtn, activeSection == HubSection.UPDATES);

        setVisibleManaged(rightOverviewContainer, !mkt);
        setVisibleManaged(detailsPane, !mkt);
        setVisibleManaged(marketplaceDetailsPane, mkt);

        searchField.setPromptText(mkt
            ? "Search Open VSX Marketplace (name, publisher.name, category, keywords)..."
            : "Search by extension name, ID, publisher, category, or contribution point...");
    }

    private static void setVisibleManaged(javafx.scene.Node node, boolean visible) {
        node.setVisible(visible);
        node.setManaged(visible);
    }

    private void updateBusyUi() {
        boolean busy = discoveryService.isDiscovering()
            || discoveryService.isOperating()
            || marketplaceLoading
            || !activeMarketplaceCancels.isEmpty();
        operationProgress.setVisible(busy);
        operationProgress.setManaged(busy);
        cancelBtn.setDisable(!busy);
        discoverBtn.setDisable(busy);
        refreshBtn.setDisable(busy);
        installVsixBtn.setDisable(busy);
        mktRefreshBtn.setDisable(marketplaceLoading);
        mktCheckUpdatesBtn.setDisable(marketplaceLoading);
        mktUpdateAllBtn.setDisable(marketplaceLoading || marketplaceService.lastDiscoveredUpdates().isEmpty());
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
        int updateCount = marketplaceService.lastDiscoveredUpdates().size();
        countersBadge.setText("Installed: " + installedList.size()
            + "  ·  Enabled: " + enabledList.size()
            + (updateCount > 0 ? "  ·  Updates: " + updateCount : ""));

        ToggleButton instBtn = sectionButtons.get(HubSection.INSTALLED);
        if (instBtn != null) {
            instBtn.setText("Installed (" + installedList.size() + ")");
        }
        ToggleButton enBtn = sectionButtons.get(HubSection.ENABLED);
        if (enBtn != null) {
            enBtn.setText("Enabled (" + enabledList.size() + ")");
        }
        ToggleButton updBtn = sectionButtons.get(HubSection.UPDATES);
        if (updBtn != null) {
            updBtn.setText(updateCount > 0 ? "Updates (" + updateCount + ")" : "Updates");
        }
        mktUpdateAllBtn.setText("Update All (" + updateCount + ")");
        mktUpdateAllBtn.setDisable(marketplaceLoading || updateCount == 0);

        if (isMarketplaceSection()) {
            refreshMarketplaceView();
            return;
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
            case CAPTURED, DISCOVER, COMPATIBILITY, MARKETPLACE, UPDATES -> mergedAllPool();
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

    public void triggerMarketplaceSearch(boolean resetOffset, boolean forceRefresh) {
        String category = mktCategoryCombo.getValue();
        if (category == null || "All Categories".equalsIgnoreCase(category)) {
            category = "";
        }
        int offset = resetOffset ? 0 : loadedMarketplaceResults.size();
        MarketplaceModels.SearchRequest req = new MarketplaceModels.SearchRequest(
            searchField.getText(),
            category,
            mktSortCombo.getValue(),
            mktDirectionCombo.getValue(),
            MarketplaceTargetPlatform.detectHostPlatform(),
            offset,
            20,
            false
        );

        long seq = uiSearchSequence.incrementAndGet();
        marketplaceLoading = true;
        statusSummaryLabel.setText(resetOffset ? "Searching Open VSX Registry..." : "Loading more Open VSX results...");
        updateBusyUi();

        marketplaceService.searchAsync(req, forceRefresh).whenComplete((response, err) -> runOnFx(() -> {
            if (seq < uiSearchSequence.get() || seq < marketplaceService.latestSearchSequence()) {
                return;
            }
            marketplaceLoading = false;
            marketplaceInitialLoaded = true;
            updateBusyUi();

            if (err != null) {
                lastMarketplaceError = new MarketplaceModels.RegistryError(
                    MarketplaceModels.ErrorCategory.NETWORK, 0, 0, err.getMessage(), true);
                lastMarketplaceFromCache = false;
                statusSummaryLabel.setText("Marketplace search error: " + err.getMessage());
                if (activeSection == HubSection.MARKETPLACE) {
                    refreshMarketplaceView();
                }
                return;
            }
            if (response == null) {
                return;
            }

            if (resetOffset) {
                loadedMarketplaceResults.clear();
            }
            if (response.isSuccess() || !response.extensions().isEmpty()) {
                Map<String, MarketplaceModels.ExtensionSummary> merged = new LinkedHashMap<>();
                for (var ex : loadedMarketplaceResults) {
                    merged.put(ex.id().canonicalId().toLowerCase(Locale.ROOT), ex);
                }
                for (var item : response.extensions()) {
                    merged.put(item.id().canonicalId().toLowerCase(Locale.ROOT), item);
                    marketplaceSummaryById.put(item.id().canonicalId().toLowerCase(Locale.ROOT), item);
                }
                loadedMarketplaceResults.clear();
                loadedMarketplaceResults.addAll(merged.values());
            }

            lastMarketplacePagination = response.pagination();
            marketplaceHasMore = response.pagination().hasMore() && !response.extensions().isEmpty();
            lastMarketplaceError = response.error();
            lastMarketplaceFromCache = response.fromCache();

            if (response.error() != null) {
                statusSummaryLabel.setText(response.error().message());
            } else if (response.fromCache()) {
                statusSummaryLabel.setText("Loaded " + loadedMarketplaceResults.size() + " Open VSX results (cached).");
            } else {
                statusSummaryLabel.setText("Loaded " + loadedMarketplaceResults.size()
                    + " of " + Math.max(loadedMarketplaceResults.size(), response.pagination().totalSize())
                    + " Open VSX extensions.");
            }
            if (activeSection == HubSection.MARKETPLACE) {
                refreshMarketplaceView();
            }
        }));
    }

    private void triggerLoadMoreMarketplace() {
        if (!marketplaceLoading && marketplaceHasMore) {
            triggerMarketplaceSearch(false, false);
        }
    }

    public void triggerCheckForUpdates(boolean forceRefresh) {
        boolean includePreReleases = preferences != null && preferences.isMarketplaceIncludePreReleases();
        marketplaceLoading = true;
        statusSummaryLabel.setText("Checking installed extensions against Open VSX...");
        updateBusyUi();

        marketplaceService.checkForUpdatesAsync(includePreReleases, forceRefresh, () -> false)
            .whenComplete((updates, err) -> runOnFx(() -> {
                marketplaceLoading = false;
                updateBusyUi();
                if (err != null) {
                    notificationService.notify(
                        NotificationService.Level.WARNING,
                        "Update check failed cleanly: " + err.getMessage()
                    );
                } else {
                    int count = updates != null ? updates.size() : 0;
                    statusSummaryLabel.setText(count == 0
                        ? "All installed extensions match latest Open VSX releases."
                        : count + " extension update(s) available from Open VSX.");
                    if (activeSection == HubSection.UPDATES || count > 0) {
                        notificationService.notify(
                            count > 0 ? NotificationService.Level.INFO : NotificationService.Level.SUCCESS,
                            count > 0 ? count + " extension update(s) available." : "All extensions are up to date."
                        );
                    }
                }
                refreshListAndOverview(false);
            }));
    }

    private void triggerUpdateAll() {
        List<MarketplaceModels.UpdateCandidate> updates = new ArrayList<>(marketplaceService.lastDiscoveredUpdates());
        if (updates.isEmpty()) {
            notificationService.notify(NotificationService.Level.INFO, "No extension updates queued.");
            return;
        }
        startSequentialUpdateChain(updates, 0);
    }

    private void startSequentialUpdateChain(List<MarketplaceModels.UpdateCandidate> queue, int index) {
        if (index >= queue.size()) {
            triggerCheckForUpdates(true);
            notificationService.notify(NotificationService.Level.SUCCESS, "Completed batch extension updates.");
            return;
        }
        MarketplaceModels.UpdateCandidate candidate = queue.get(index);
        startMarketplaceInstallFlowInternal(
            candidate.id(),
            candidate.availableVersion(),
            candidate.targetPlatform(),
            () -> startSequentialUpdateChain(queue, index + 1)
        );
    }

    private void refreshMarketplaceView() {
        boolean updatesTab = activeSection == HubSection.UPDATES;
        List<MarketplaceModels.ExtensionSummary> sourceList;
        if (updatesTab) {
            sourceList = marketplaceService.lastDiscoveredUpdates().stream()
                .map(this::summaryFromUpdateCandidate)
                .toList();
        } else {
            sourceList = loadedMarketplaceResults;
        }

        String q = searchField.getText() == null ? "" : searchField.getText().trim().toLowerCase(Locale.ROOT);
        List<MarketplaceModels.ExtensionSummary> afterQuery = updatesTab && !q.isBlank()
            ? sourceList.stream()
                .filter(s -> s.id().canonicalId().toLowerCase(Locale.ROOT).contains(q)
                    || s.displayName().toLowerCase(Locale.ROOT).contains(q)
                    || s.description().toLowerCase(Locale.ROOT).contains(q))
                .toList()
            : sourceList;

        MarketplaceModels.CompatibilityFilter compatFilter = mktCompatibilityCombo.getValue();
        List<MarketplaceModels.ExtensionSummary> filtered = marketplaceService
            .applyLocalCompatibilityFilter(afterQuery, compatFilter);

        MarketplaceModels.ExtensionSummary prevSelected = marketplaceListView.getSelectionModel().getSelectedItem();
        displayedMarketplaceItems.setAll(filtered);
        marketplaceListView.refresh();

        if (updatesTab) {
            resultCountLabel.setText(filtered.size() + " update(s) available");
        } else if (compatFilter != null && compatFilter != MarketplaceModels.CompatibilityFilter.ALL) {
            resultCountLabel.setText("Showing " + filtered.size() + " of " + sourceList.size()
                + " loaded (filtered locally)");
        } else {
            int total = Math.max(sourceList.size(), lastMarketplacePagination.totalSize());
            resultCountLabel.setText("Showing " + filtered.size() + " of " + total);
        }

        updateMarketplaceStatusBanner(updatesTab);
        boolean showMore = !updatesTab && marketplaceHasMore;
        setVisibleManaged(marketplacePaginationBar, showMore);

        listHolder.getChildren().setAll(marketplaceListContainer);
        if (filtered.isEmpty()) {
            marketplaceCenterHolder.getChildren().setAll(buildMarketplaceEmptyState(updatesTab, sourceList.isEmpty()));
            if (lastMarketplaceError != null && !updatesTab) {
                marketplaceDetailsPane.showEmpty();
            }
        } else {
            marketplaceCenterHolder.getChildren().setAll(marketplaceListView);
            if (prevSelected != null) {
                filtered.stream()
                    .filter(s -> s.id().canonicalId().equalsIgnoreCase(prevSelected.id().canonicalId()))
                    .findFirst()
                    .ifPresentOrElse(
                        match -> marketplaceListView.getSelectionModel().select(match),
                        () -> marketplaceListView.getSelectionModel().selectFirst()
                    );
            } else {
                marketplaceListView.getSelectionModel().selectFirst();
            }
        }
    }

    private void updateMarketplaceStatusBanner(boolean updatesTab) {
        if (!updatesTab && lastMarketplaceError != null) {
            marketplaceBannerLabel.setText("Registry notice (" + lastMarketplaceError.category().label()
                + "): " + lastMarketplaceError.message());
            marketplaceBannerActionBtn.setText("Retry");
            marketplaceBannerActionBtn.setOnAction(e -> triggerMarketplaceSearch(true, true));
            setVisibleManaged(marketplaceStatusBanner, true);
        } else if (!updatesTab && lastMarketplaceFromCache) {
            marketplaceBannerLabel.setText("Showing cached Open VSX metadata (TTL cache or offline fallback).");
            marketplaceBannerActionBtn.setText("Refresh Live");
            marketplaceBannerActionBtn.setOnAction(e -> triggerMarketplaceSearch(true, true));
            setVisibleManaged(marketplaceStatusBanner, true);
        } else {
            setVisibleManaged(marketplaceStatusBanner, false);
        }
    }

    private VBox buildMarketplaceEmptyState(boolean updatesTab, boolean poolEmpty) {
        VBox box = new VBox(10);
        box.getStyleClass().add("surface-panel");
        box.setPadding(new Insets(18));

        String heading;
        String message;
        if (marketplaceLoading) {
            heading = updatesTab ? "Checking Open VSX for Updates..." : "Querying Open VSX Registry...";
            message = "Connecting to "
                + (preferences != null ? preferences.marketplaceRegistryUrl() : OpenVsxClient.DEFAULT_REGISTRY_URL)
                + ".";
        } else if (updatesTab) {
            heading = "All Installed Extensions Up to Date";
            message = "Click \"Check Updates\" to query Open VSX for newer releases compatible with your platform.";
        } else if (lastMarketplaceError != null && poolEmpty) {
            heading = "Open VSX Registry Unavailable";
            message = lastMarketplaceError.message() + " You can retry or install validated local .vsix packages offline.";
        } else {
            heading = "No Matching Marketplace Extensions";
            message = "No Open VSX extensions matched your search or local compatibility filter.";
        }

        Label title = new Label(heading);
        title.getStyleClass().add("empty-state-title");
        Label body = new Label(message);
        body.getStyleClass().add("empty-state-body");
        body.setWrapText(true);

        HBox buttons = new HBox(8);
        if (updatesTab) {
            Button checkBtn = new Button("Check Updates");
            checkBtn.getStyleClass().add("primary-button");
            checkBtn.setOnAction(e -> triggerCheckForUpdates(true));
            buttons.getChildren().add(checkBtn);
        } else if (lastMarketplaceError != null && poolEmpty) {
            Button retryBtn = new Button("Retry Search");
            retryBtn.getStyleClass().add("primary-button");
            retryBtn.setOnAction(e -> triggerMarketplaceSearch(true, true));
            Button offlineVsix = new Button("Install Local VSIX...");
            offlineVsix.getStyleClass().add("secondary-button");
            offlineVsix.setOnAction(e -> triggerInstallVsixDialog());
            buttons.getChildren().addAll(retryBtn, offlineVsix);
        } else if (!marketplaceLoading) {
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

    private MarketplaceModels.ExtensionSummary summaryFromUpdateCandidate(MarketplaceModels.UpdateCandidate upd) {
        MarketplaceModels.ExtensionSummary cached = marketplaceSummaryById.get(
            upd.id().canonicalId().toLowerCase(Locale.ROOT));
        if (cached != null) {
            return cached;
        }
        return new MarketplaceModels.ExtensionSummary(
            upd.id(),
            upd.displayName(),
            "Installed v" + upd.installedVersion() + " -> Update v" + upd.availableVersion(),
            upd.availableVersion(),
            upd.targetPlatform(),
            "",
            0,
            null,
            null,
            upd.releaseMetadata() != null ? upd.releaseMetadata().timestamp() : "",
            List.of(),
            false,
            false,
            "",
            Map.of(),
            upd.releaseMetadata() != null ? upd.releaseMetadata().assets() : null,
            null
        );
    }

    private void loadMarketplaceDetailsForSummary(MarketplaceModels.ExtensionSummary summary, boolean forceRefresh) {
        if (summary == null) {
            marketplaceDetailsPane.showEmpty();
            return;
        }
        loadMarketplaceDetailsById(
            summary.id(),
            summary.version(),
            summary.targetPlatform(),
            true,
            forceRefresh
        );
    }

    private void loadMarketplaceDetailsById(
        MarketplaceModels.ExtensionId id,
        String preferredVersion,
        MarketplaceTargetPlatform targetPlatform,
        boolean fetchDocs,
        boolean forceRefresh
    ) {
        long seq = uiDetailsSequence.incrementAndGet();
        MarketplaceModels.ExtensionSummary baseSummary = marketplaceSummaryById.get(
            id.canonicalId().toLowerCase(Locale.ROOT));
        Optional<InstalledExtension> installedOpt = discoveryService.installedRegistry().findById(id.canonicalId());
        if (baseSummary != null) {
            marketplaceDetailsPane.showLoading(baseSummary, installedOpt.orElse(null));
        }

        marketplaceService.fetchDetailsAsync(
            id, preferredVersion, targetPlatform, fetchDocs, forceRefresh, () -> seq < uiDetailsSequence.get()
        ).whenComplete((details, err) -> runOnFx(() -> {
            if (seq < uiDetailsSequence.get()) {
                return;
            }
            Optional<InstalledExtension> currentInst = discoveryService.installedRegistry().findById(id.canonicalId());
            if (err != null || details == null) {
                if (baseSummary != null) {
                    marketplaceDetailsPane.showError(
                        baseSummary,
                        err != null ? err.getMessage() : "Unable to load extension metadata.",
                        currentInst.orElse(null)
                    );
                }
                return;
            }
            marketplaceSummaryById.put(id.canonicalId().toLowerCase(Locale.ROOT), details.summary());
            MarketplaceModels.CompatibilityAssessment inspected =
                inspectedCompatibilityById.get(id.canonicalId().toLowerCase(Locale.ROOT));
            marketplaceDetailsPane.showDetails(details, currentInst.orElse(null), inspected);
        }));
    }

    private void startMarketplaceInstallFlow(
        MarketplaceModels.ExtensionId id,
        String version,
        MarketplaceTargetPlatform platform
    ) {
        startMarketplaceInstallFlowInternal(id, version, platform, null);
    }

    private void startMarketplaceInstallFlowInternal(
        MarketplaceModels.ExtensionId id,
        String version,
        MarketplaceTargetPlatform platform,
        Runnable afterSuccessCallback
    ) {
        String key = id.canonicalId().toLowerCase(Locale.ROOT);
        if (activeMarketplaceCancels.containsKey(key)) {
            notificationService.notify(
                NotificationService.Level.INFO,
                "Operation already active for " + id.canonicalId() + "."
            );
            return;
        }
        AtomicBoolean cancelFlag = new AtomicBoolean(false);
        activeMarketplaceCancels.put(key, cancelFlag);
        updateBusyUi();
        marketplaceListView.refresh();

        java.util.function.Consumer<MarketplaceModels.OperationProgress> progressSink = prog -> runOnFx(() -> {
            statusSummaryLabel.setText(prog.message());
            Optional<InstalledExtension> inst = discoveryService.installedRegistry().findById(id.canonicalId());
            marketplaceDetailsPane.updateProgress(prog, inst.orElse(null));
        });

        marketplaceService.prepareInstallAsync(id, version, platform, progressSink, cancelFlag::get)
            .whenComplete((prepared, err) -> runOnFx(() -> {
                if (err != null || prepared == null) {
                    cleanupActiveInstall(key, id);
                    String msg = err != null ? err.getMessage() : "Preparation failed.";
                    notificationService.notify(
                        cancelFlag.get() ? NotificationService.Level.WARNING : NotificationService.Level.ERROR,
                        "Marketplace preparation failed for " + id.canonicalId() + ": " + msg
                    );
                    return;
                }

                inspectedCompatibilityById.put(key, prepared.compatibility());
                if (prepared.installationPlan() == null) {
                    cleanupActiveInstall(key, id);
                    notificationService.notify(
                        NotificationService.Level.ERROR,
                        "Installation blocked: " + prepared.compatibility().summary()
                    );
                    return;
                }

                ExtensionInstallationPreviewDialog.MarketplaceConfirmationChoice choice =
                    ExtensionInstallationPreviewDialog.showAndConfirmMarketplace(prepared, windowOwner());
                if (!choice.confirmed()) {
                    cleanupTempSafely(prepared);
                    cleanupActiveInstall(key, id);
                    notificationService.notify(NotificationService.Level.INFO, "Installation cancelled by user.");
                    return;
                }

                marketplaceService.commitPreparedInstallAsync(
                    prepared, choice.installDependencies(), true, progressSink, cancelFlag::get
                ).whenComplete((outcome, commitErr) -> runOnFx(() -> {
                    cleanupActiveInstall(key, id);
                    if (commitErr != null || outcome == null) {
                        notificationService.notify(
                            NotificationService.Level.ERROR,
                            "Installation failed cleanly: " + (commitErr != null ? commitErr.getMessage() : "Unknown error")
                        );
                    } else if (outcome.cancelled()) {
                        notificationService.notify(NotificationService.Level.WARNING, outcome.message());
                    } else if (outcome.success()) {
                        if (preferences != null) {
                            preferences.setSelectedThemeId(discoveryService.themeManager().activeThemeId());
                        }
                        notificationService.notify(NotificationService.Level.SUCCESS, outcome.message());
                        MarketplaceModels.ExtensionSummary sel = marketplaceListView.getSelectionModel().getSelectedItem();
                        if (sel != null && sel.id().canonicalId().equalsIgnoreCase(id.canonicalId())) {
                            loadMarketplaceDetailsForSummary(sel, false);
                        }
                        if (afterSuccessCallback != null) {
                            afterSuccessCallback.run();
                        }
                    } else {
                        notificationService.notify(NotificationService.Level.ERROR, outcome.message());
                    }
                    refreshListAndOverview(false);
                }));
            }));
    }

    private void cleanupActiveInstall(String key, MarketplaceModels.ExtensionId id) {
        activeMarketplaceCancels.remove(key);
        updateBusyUi();
        marketplaceListView.refresh();
        Optional<InstalledExtension> inst = discoveryService.installedRegistry().findById(id.canonicalId());
        marketplaceDetailsPane.updateProgress(
            new MarketplaceModels.OperationProgress(
                MarketplaceModels.OperationState.IDLE, id.canonicalId(), "Ready.", 0, 0, false),
            inst.orElse(null)
        );
    }

    private static void cleanupTempSafely(MarketplaceService.PreparedInstall prepared) {
        try {
            if (prepared != null && prepared.downloadResult() != null
                && prepared.downloadResult().tempVsixFile() != null) {
                Files.deleteIfExists(prepared.downloadResult().tempVsixFile());
            }
        } catch (IOException ignored) {
        }
    }

    private void cancelMarketplaceOperation(String canonicalId) {
        AtomicBoolean flag = activeMarketplaceCancels.get(canonicalId.toLowerCase(Locale.ROOT));
        if (flag != null) {
            flag.set(true);
            statusSummaryLabel.setText("Cancelling operation for " + canonicalId + "...");
        }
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
