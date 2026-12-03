package rkcc.studio.ui;

import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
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
import javafx.util.StringConverter;
import org.kordamp.ikonli.codicons.Codicons;
import org.kordamp.ikonli.javafx.FontIcon;
import rkcc.studio.app.StudioMetadata;
import rkcc.studio.extensions.ExtensionCatalogService;
import rkcc.studio.extensions.ExtensionDescriptor;
import rkcc.studio.extensions.ExtensionDiscoveryService;
import rkcc.studio.extensions.ExtensionEntry;
import rkcc.studio.extensions.ExtensionInventory;
import rkcc.studio.extensions.ExtensionSearchService;
import rkcc.studio.extensions.ExtensionSource;
import rkcc.studio.extensions.ExtensionStatus;
import rkcc.studio.extensions.VsixInspectionService;
import rkcc.studio.services.NotificationService;
import rkcc.studio.ui.extensions.ExtensionCardListCell;
import rkcc.studio.ui.extensions.ExtensionDetailsPane;

import java.awt.Desktop;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

/**
 * Real VS Code extension capture, discovery, compatibility inspection, and VSIX analysis hub.
 * Preserves the Midnight Violet visual system while honestly separating captured extensions from
 * extensions installed or activated inside RKCC Studio.
 */
public final class ExtensionsHubView extends BorderPane {

    public enum HubSection {
        CAPTURED("Captured Extensions"),
        DISCOVER("Discover Extensions"),
        LOCAL_VSCODE("Local VS Code"),
        INSTALLED("Installed in RKCC"),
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

    private final TextField searchField = new TextField();
    private final ComboBox<ExtensionSearchService.Filter> filterCombo = new ComboBox<>();
    private final ComboBox<String> sourceCombo = new ComboBox<>();
    private final ComboBox<ExtensionSearchService.SortOrder> sortCombo = new ComboBox<>();
    private final Label resultCountLabel = new Label("Showing 0 of 0");
    private final Label statusSummaryLabel = new Label("Ready to discover local extensions.");
    private final ProgressBar discoveryProgress = new ProgressBar();

    private final Button discoverBtn = new Button("Discover Local Extensions");
    private final Button refreshBtn = new Button("Refresh Discovery");
    private final Button importBtn = new Button("Import Inventory...");
    private final Button vsixBtn = new Button("Inspect VSIX...");
    private final Button scanFolderBtn = new Button("Scan Folder...");
    private final Button cancelBtn = new Button("Cancel Discovery");
    private final Button clearFiltersBtn = new Button("Clear Filters");

    private final ToggleGroup sectionGroup = new ToggleGroup();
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
        this.catalogService = Objects.requireNonNull(catalogService, "catalogService must not be null");
        this.discoveryService = catalogService.discoveryService();
        this.notificationService = Objects.requireNonNull(
            notificationService, "notificationService must not be null");
        this.detailsPane = new ExtensionDetailsPane(notificationService, this::triggerRefreshDiscovery);

        getStyleClass().add("hub-view");
        setTop(buildHeader());
        setCenter(buildBody());

        discoveryService.registry().addListener(inv -> runOnFx(() -> refreshListAndOverview(true)));
        discoveryService.discoveringProperty().addListener((obs, oldV, running) -> runOnFx(() -> updateProgressUi(running)));
        discoveryService.statusMessageProperty().addListener((obs, o, msg) -> runOnFx(() -> statusSummaryLabel.setText(msg)));

        selectSection(HubSection.CAPTURED);
        updateProgressUi(discoveryService.isDiscovering());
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
        for (var toggle : sectionGroup.getToggles()) {
            if (toggle.getUserData() == section) {
                toggle.setSelected(true);
                break;
            }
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
        if (activeSection == HubSection.INSTALLED || activeSection == HubSection.LOCAL_VSCODE) {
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
                notificationService.notify(
                    NotificationService.Level.ERROR,
                    result.statusMessage()
                );
            }
            refreshListAndOverview(true);
        }));
    }

    public void triggerRefreshDiscovery() {
        triggerDiscoverLocalExtensions();
    }

    public void triggerDiscoverCustomFolder() {
        DirectoryChooser chooser = new DirectoryChooser();
        chooser.setTitle("Scan Extension Directory — " + StudioMetadata.APP_NAME);
        File selected = chooser.showDialog(getScene() != null ? getScene().getWindow() : null);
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
        File selected = chooser.showOpenDialog(getScene() != null ? getScene().getWindow() : null);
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

    public void triggerInstallFromVsix() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Inspect VSIX Package (Safe Read-Only) — " + StudioMetadata.APP_NAME);
        chooser.getExtensionFilters().add(
            new FileChooser.ExtensionFilter("VSIX Extension Package (*.vsix)", "*.vsix"));
        File selected = chooser.showOpenDialog(getScene() != null ? getScene().getWindow() : null);
        if (selected == null) {
            return;
        }
        inspectVsixPath(selected.toPath());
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

    public void triggerCancelDiscovery() {
        boolean stopped = discoveryService.cancelDiscovery();
        notificationService.notify(
            NotificationService.Level.WARNING,
            stopped ? "Cancelled running extension discovery process." : "No active discovery process running."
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

    private VBox buildHeader() {
        FontIcon icon = new FontIcon(Codicons.EXTENSIONS);
        icon.getStyleClass().add("action-row-icon");

        Label title = new Label("Extensions Hub");
        title.getStyleClass().add("welcome-title");
        title.setStyle("-fx-font-size: 20px;");

        Label subtitle = new Label(
            "VS Code extension capture, manifest inspection & compatibility foundation · Storage: "
                + discoveryService.storagePaths().rootDirectory()
        );
        subtitle.getStyleClass().add("welcome-subtitle");
        subtitle.setWrapText(true);

        VBox titleBox = new VBox(2, title, subtitle);
        HBox.setHgrow(titleBox, Priority.ALWAYS);

        discoveryProgress.getStyleClass().add("ext-progress-bar");
        discoveryProgress.setPrefWidth(120);
        discoveryProgress.setProgress(ProgressBar.INDETERMINATE_PROGRESS);

        statusSummaryLabel.getStyleClass().add("ext-card-meta");
        statusSummaryLabel.setMinWidth(Region.USE_PREF_SIZE);

        HBox titleRow = new HBox(12, icon, titleBox);
        titleRow.setAlignment(Pos.CENTER_LEFT);

        discoverBtn.setGraphic(new FontIcon(Codicons.SEARCH));
        discoverBtn.getStyleClass().add("primary-button");
        discoverBtn.setOnAction(e -> triggerDiscoverLocalExtensions());

        refreshBtn.setGraphic(new FontIcon(Codicons.REFRESH));
        refreshBtn.getStyleClass().add("secondary-button");
        refreshBtn.setOnAction(e -> triggerRefreshDiscovery());

        importBtn.setGraphic(new FontIcon(Codicons.NEW_FILE));
        importBtn.getStyleClass().add("secondary-button");
        importBtn.setOnAction(e -> triggerImportInventory());

        vsixBtn.setGraphic(new FontIcon(Codicons.ARCHIVE));
        vsixBtn.getStyleClass().add("secondary-button");
        vsixBtn.setOnAction(e -> triggerInstallFromVsix());

        scanFolderBtn.setGraphic(new FontIcon(Codicons.FOLDER_OPENED));
        scanFolderBtn.getStyleClass().add("secondary-button");
        scanFolderBtn.setOnAction(e -> triggerDiscoverCustomFolder());

        cancelBtn.setGraphic(new FontIcon(Codicons.DEBUG_STOP));
        cancelBtn.getStyleClass().add("secondary-button");
        cancelBtn.setOnAction(e -> triggerCancelDiscovery());

        FlowPane actionsPane = new FlowPane(8, 6,
            discoverBtn, refreshBtn, importBtn, vsixBtn, scanFolderBtn, cancelBtn);
        actionsPane.setAlignment(Pos.CENTER_LEFT);

        // Search, Filter, Source & Sort Controls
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

        // Sections strip (FlowPane prevents tab text truncation on narrow 1000x650 windows)
        FlowPane tabsRow = new FlowPane(
            6, 6,
            sectionTab(HubSection.CAPTURED),
            sectionTab(HubSection.DISCOVER),
            sectionTab(HubSection.LOCAL_VSCODE),
            sectionTab(HubSection.INSTALLED),
            sectionTab(HubSection.COMPATIBILITY),
            discoveryProgress,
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
            ExtensionSource.Kind.VSCODE_DEFAULT_DIR.displayLabel(),
            ExtensionSource.Kind.VSCODE_CLI.displayLabel(),
            ExtensionSource.Kind.VSCODE_INSIDERS_DIR.displayLabel(),
            ExtensionSource.Kind.USER_EXTENSIONS_DIR.displayLabel(),
            ExtensionSource.Kind.IMPORTED_INVENTORY.displayLabel(),
            ExtensionSource.Kind.VSIX_PACKAGE.displayLabel()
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
        extensionListView.setCellFactory(lv -> new ExtensionCardListCell(searchField::getText));
        extensionListView.getSelectionModel().selectedItemProperty().addListener((obs, oldSel, newSel) -> {
            if (newSel != null) {
                detailsPane.showDescriptor(newSel, latestVsixReport);
            } else {
                detailsPane.showDescriptor(null, latestVsixReport);
            }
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
        return btn;
    }

    private void updateProgressUi(boolean running) {
        discoveryProgress.setVisible(running);
        discoveryProgress.setManaged(running);
        cancelBtn.setDisable(!running);
        discoverBtn.setDisable(running);
        refreshBtn.setDisable(running);
    }

    private void refreshListAndOverview(boolean resetSelectionIfMissing) {
        List<ExtensionDescriptor> all = discoveryService.registry().allExtensions();
        ExtensionSource.Kind explicitSource = resolveSelectedSourceFilter();

        List<ExtensionDescriptor> basePool = switch (activeSection) {
            case INSTALLED -> all.stream().filter(ExtensionDescriptor::installedInRkcc).toList();
            case LOCAL_VSCODE -> all.stream()
                .filter(d -> d.installationSource() == ExtensionSource.Kind.VSCODE_DEFAULT_DIR
                    || d.installationSource() == ExtensionSource.Kind.VSCODE_INSIDERS_DIR
                    || d.installationSource() == ExtensionSource.Kind.VSCODE_CLI)
                .toList();
            case CAPTURED, DISCOVER, COMPATIBILITY -> all;
        };

        ExtensionSearchService.Filter activeFilter = filterCombo.getValue();
        ExtensionSearchService.SortOrder activeSort = sortCombo.getValue();

        List<ExtensionDescriptor> filtered = discoveryService.searchService().query(
            basePool,
            searchField.getText(),
            activeFilter,
            explicitSource,
            activeSort
        );

        ExtensionDescriptor previouslySelected = extensionListView.getSelectionModel().getSelectedItem();
        displayedItems.setAll(filtered);
        extensionListView.refresh();

        resultCountLabel.setText("Showing " + filtered.size() + " of " + basePool.size());

        if (filtered.isEmpty()) {
            listHolder.getChildren().setAll(buildEmptyListState(all.isEmpty()));
            if (resetSelectionIfMissing) {
                detailsPane.showDescriptor(null, latestVsixReport);
            }
        } else {
            listHolder.getChildren().setAll(extensionListView);
            if (previouslySelected != null) {
                filtered.stream()
                    .filter(d -> d.instanceKey().equals(previouslySelected.instanceKey()))
                    .findFirst()
                    .ifPresentOrElse(
                        match -> extensionListView.getSelectionModel().select(match),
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
        } else if (activeSection == HubSection.INSTALLED) {
            VBox installedNotice = new VBox(6);
            installedNotice.getStyleClass().add("surface-panel");
            Label t = new Label("Captured vs. Installed Extensions");
            t.getStyleClass().add("section-heading");
            Label b = new Label(
                "0 extensions are currently installed/activated inside RKCC Studio. Extensions found in "
                    + "\"Captured Extensions\" reflect VS Code metadata inventories only; declarative theme, "
                    + "language, and snippet import arrives in Milestone 06."
            );
            b.getStyleClass().add("empty-state-body");
            b.setWrapText(true);
            installedNotice.getChildren().addAll(t, b);
            rightOverviewContainer.getChildren().add(installedNotice);
        }
    }

    private VBox buildDiscoverSourcesPanel(ExtensionInventory inv) {
        VBox panel = new VBox(8);
        panel.getStyleClass().add("surface-panel");

        Label title = new Label("Discovery Sources & Capture Pipeline");
        title.getStyleClass().add("section-heading");

        StringBuilder sb = new StringBuilder();
        sb.append("Last Capture Timestamp: ")
            .append(inv.captureTimestamp().isBlank() ? "Not run yet" : inv.captureTimestamp())
            .append("\nSchema Version: ").append(inv.schemaVersion())
            .append("  ·  Inventory File: ").append(discoveryService.storagePaths().defaultInventoryFile())
            .append("\n\nActive & Inspected Sources:\n");
        if (inv.discoverySources().isEmpty()) {
            sb.append("  • No capture executed yet. Click \"Discover Local Extensions\" to inspect VS Code CLI & local extension folders read-only.");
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
        if (!inv.warnings().isEmpty()) {
            sb.append("\nCapture Warnings (").append(inv.warnings().size()).append("):\n");
            inv.warnings().stream().limit(6).forEach(w -> sb.append("  • ").append(w).append('\n'));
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

        Label title = new Label("Preliminary Compatibility Breakdown");
        title.getStyleClass().add("section-heading");

        var s = inv.summary();
        Label stats = new Label(
            "Discovered: " + s.totalDiscovered()
                + "  ·  Valid Manifests: " + s.validManifests()
                + "  ·  Invalid: " + s.invalidManifests()
                + "  ·  Duplicates Preserved: " + s.duplicateRecords()
                + "  ·  Import Candidates: " + s.importCandidates()
                + "  ·  Requires Host: " + s.requiresHostCount()
                + "  ·  Unknown: " + s.unknownCount()
        );
        stats.getStyleClass().add("empty-state-body");
        stats.setWrapText(true);

        FlowPane quickFilters = new FlowPane(8, 8);
        quickFilters.getChildren().addAll(
            quickFilterChip("Import Candidates", ExtensionSearchService.Filter.IMPORT_CANDIDATES),
            quickFilterChip("Themes", ExtensionSearchService.Filter.THEMES),
            quickFilterChip("Icon Themes", ExtensionSearchService.Filter.ICON_THEMES),
            quickFilterChip("Snippets", ExtensionSearchService.Filter.SNIPPETS),
            quickFilterChip("Language Support", ExtensionSearchService.Filter.LANGUAGES),
            quickFilterChip("Syntax Grammars", ExtensionSearchService.Filter.GRAMMARS),
            quickFilterChip("Requires Host", ExtensionSearchService.Filter.REQUIRES_HOST),
            quickFilterChip("Invalid Manifests", ExtensionSearchService.Filter.INVALID)
        );

        Label note = new Label(
            "A detected declarative contribution indicates candidate resources only and does NOT activate "
                + "or claim native execution inside RKCC Studio."
        );
        note.getStyleClass().add("recent-entry-path");
        note.setWrapText(true);

        panel.getChildren().addAll(title, stats, quickFilters, note);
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

    private VBox buildEmptyListState(boolean registryEmpty) {
        VBox box = new VBox(10);
        box.getStyleClass().add("surface-panel");
        box.setPadding(new Insets(18));

        Label title = new Label(
            activeSection == HubSection.INSTALLED
                ? "No Extensions Installed Inside RKCC Studio"
                : (registryEmpty ? "No Captured Extensions Yet" : "No Matching Extensions")
        );
        title.getStyleClass().add("empty-state-title");

        String message;
        if (activeSection == HubSection.INSTALLED) {
            message = "RKCC Studio cleanly separates discovered VS Code inventories from extensions installed inside RKCC Studio. "
                + "Declarative theme, language, and snippet installation arrives in Milestone 06.";
        } else if (registryEmpty) {
            message = "Click \"Discover Local Extensions\" to run the read-only VS Code capture pipeline, "
                + "\"Import Inventory...\" to load a structured JSON inventory, or \"Inspect VSIX...\" to examine an archive safely.";
        } else {
            message = "No captured extensions match your current section, search query, or compatibility filter.";
        }

        Label body = new Label(message);
        body.getStyleClass().add("empty-state-body");
        body.setWrapText(true);

        HBox buttons = new HBox(8);
        if (activeSection == HubSection.INSTALLED) {
            Button viewCapturedBtn = new Button("View Captured Extensions");
            viewCapturedBtn.getStyleClass().add("primary-button");
            viewCapturedBtn.setOnAction(e -> selectSection(HubSection.CAPTURED));
            buttons.getChildren().add(viewCapturedBtn);
        } else if (registryEmpty) {
            Button cta = new Button("Discover Local Extensions");
            cta.getStyleClass().add("primary-button");
            cta.setOnAction(e -> triggerDiscoverLocalExtensions());
            Button importCta = new Button("Import Inventory...");
            importCta.getStyleClass().add("secondary-button");
            importCta.setOnAction(e -> triggerImportInventory());
            buttons.getChildren().addAll(cta, importCta);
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

    private static void runOnFx(Runnable action) {
        if (Platform.isFxApplicationThread()) {
            action.run();
        } else {
            Platform.runLater(action);
        }
    }
}
