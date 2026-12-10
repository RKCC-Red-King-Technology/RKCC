package rkcc.studio.extensions;

import javafx.application.Platform;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.ReadOnlyStringProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;
import rkcc.studio.language.LanguageRegistry;
import rkcc.studio.language.SnippetRegistry;
import rkcc.studio.ui.theme.ThemeManager;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Unified coordinator for extension discovery, persisted inventory import, VSIX inspection,
 * transactional installation/import, declarative resource activation, lifecycle state changes,
 * and search/filtering.
 */
public final class ExtensionDiscoveryService {

    private final ExtensionStoragePaths storagePaths;
    private final ExtensionRegistry registry;
    private final ExtensionInventoryRepository repository;
    private final ExtensionCaptureService captureService;
    private final ExtensionCompatibilityAnalyzer analyzer;
    private final VsixInspectionService vsixInspectionService;
    private final ExtensionSearchService searchService;
    private final ExtensionPackageValidator packageValidator;
    private final ExtensionDependencyResolver dependencyResolver;
    private final ExtensionTransactionManager transactionManager;
    private final InstalledExtensionRegistry installedRegistry;
    private final InstalledExtensionRepository installedRepository;
    private final ExtensionActivationService activationService;
    private final ExtensionInstallationService installationService;
    private final ExtensionLifecycleService lifecycleService;
    private final ThemeManager themeManager;

    private final List<ExtensionSource.ExtensionSourceProvider> sourceProviders = new CopyOnWriteArrayList<>();

    private final BooleanProperty discovering = new SimpleBooleanProperty(false);
    private final BooleanProperty operating = new SimpleBooleanProperty(false);
    private final StringProperty statusMessage = new SimpleStringProperty("No discovery run yet.");
    private final AtomicBoolean installCancelRequested = new AtomicBoolean(false);
    private volatile ExtensionCaptureService.CaptureResult lastCaptureResult;

    public ExtensionDiscoveryService() {
        this(ExtensionStoragePaths.defaultPaths());
    }

    public ExtensionDiscoveryService(ExtensionStoragePaths storagePaths) {
        this(storagePaths, new ThemeManager(), new SnippetRegistry(), new LanguageRegistry());
    }

    public ExtensionDiscoveryService(
        ExtensionStoragePaths storagePaths,
        ThemeManager themeManager,
        SnippetRegistry snippetRegistry,
        LanguageRegistry languageRegistry
    ) {
        this.storagePaths = Objects.requireNonNull(storagePaths, "storagePaths must not be null");
        this.themeManager = Objects.requireNonNull(themeManager, "themeManager must not be null");
        this.analyzer = new ExtensionCompatibilityAnalyzer();
        this.repository = new ExtensionInventoryRepository(this.analyzer);
        this.registry = new ExtensionRegistry();
        this.captureService = new ExtensionCaptureService(
            this.storagePaths, this.repository, new PythonEnvironmentDetector(), this.analyzer);
        this.vsixInspectionService = new VsixInspectionService(
            this.analyzer,
            VsixInspectionService.DEFAULT_MAX_ARCHIVE_BYTES,
            VsixInspectionService.DEFAULT_MAX_ENTRY_COUNT,
            VsixInspectionService.DEFAULT_MAX_TOTAL_UNCOMPRESSED_BYTES,
            VsixInspectionService.DEFAULT_MAX_MANIFEST_BYTES,
            VsixInspectionService.DEFAULT_MAX_COMPRESSION_RATIO
        );
        this.searchService = new ExtensionSearchService();
        this.packageValidator = new ExtensionPackageValidator(this.analyzer);
        this.dependencyResolver = new ExtensionDependencyResolver();
        this.transactionManager = new ExtensionTransactionManager(this.storagePaths);
        this.installedRegistry = new InstalledExtensionRegistry();
        this.installedRepository = new InstalledExtensionRepository(
            this.storagePaths, this.analyzer, this.packageValidator);
        this.activationService = new ExtensionActivationService(
            this.storagePaths, this.themeManager, snippetRegistry, languageRegistry);
        this.installationService = new ExtensionInstallationService(
            this.storagePaths,
            this.analyzer,
            this.packageValidator,
            this.vsixInspectionService,
            this.dependencyResolver,
            this.transactionManager,
            this.installedRegistry,
            this.installedRepository,
            this.activationService
        );
        this.lifecycleService = new ExtensionLifecycleService(
            this.storagePaths,
            this.packageValidator,
            this.analyzer,
            this.transactionManager,
            this.installedRegistry,
            this.installedRepository,
            this.activationService,
            this.themeManager
        );
    }

    public ExtensionStoragePaths storagePaths() {
        return storagePaths;
    }

    public ExtensionRegistry registry() {
        return registry;
    }

    public ExtensionInventoryRepository repository() {
        return repository;
    }

    public ExtensionCompatibilityAnalyzer compatibilityAnalyzer() {
        return analyzer;
    }

    public VsixInspectionService vsixInspectionService() {
        return vsixInspectionService;
    }

    public ExtensionSearchService searchService() {
        return searchService;
    }

    public ExtensionPackageValidator packageValidator() {
        return packageValidator;
    }

    public ExtensionDependencyResolver dependencyResolver() {
        return dependencyResolver;
    }

    public InstalledExtensionRegistry installedRegistry() {
        return installedRegistry;
    }

    public InstalledExtensionRepository installedRepository() {
        return installedRepository;
    }

    public ExtensionActivationService activationService() {
        return activationService;
    }

    public ExtensionInstallationService installationService() {
        return installationService;
    }

    public ExtensionLifecycleService lifecycleService() {
        return lifecycleService;
    }

    public ThemeManager themeManager() {
        return themeManager;
    }

    public ReadOnlyBooleanProperty discoveringProperty() {
        return discovering;
    }

    public boolean isDiscovering() {
        return discovering.get();
    }

    public ReadOnlyBooleanProperty operatingProperty() {
        return operating;
    }

    public boolean isOperating() {
        return operating.get();
    }

    public ReadOnlyStringProperty statusMessageProperty() {
        return statusMessage;
    }

    public Optional<ExtensionCaptureService.CaptureResult> lastCaptureResult() {
        return Optional.ofNullable(lastCaptureResult);
    }

    public void registerSourceProvider(ExtensionSource.ExtensionSourceProvider provider) {
        Objects.requireNonNull(provider, "provider must not be null");
        sourceProviders.add(provider);
    }

    public List<ExtensionSource.ExtensionSourceProvider> sourceProviders() {
        return List.copyOf(sourceProviders);
    }

    public boolean restorePersistedInventoryIfPresent() {
        Path saved = storagePaths.defaultInventoryFile();
        if (!Files.isRegularFile(saved)) {
            return false;
        }
        try {
            ExtensionInventory loaded = repository.load(saved);
            registry.replaceInventory(loaded);
            updateUiState(false, "Loaded " + loaded.summary().totalDiscovered()
                + " captured extensions from persisted inventory.");
            return true;
        } catch (IOException ex) {
            updateUiState(false, "Persisted inventory could not be read: " + ex.getMessage());
            return false;
        }
    }

    public List<String> restoreInstalledExtensionsOnStartup(String persistedThemeId) {
        return lifecycleService.restoreOnStartup(persistedThemeId);
    }

    public CompletableFuture<ExtensionCaptureService.CaptureResult> discoverLocalExtensionsAsync() {
        return discoverAsync(new ExtensionCaptureService.CaptureRequest(
            "auto", List.of(), storagePaths.defaultInventoryFile(), Duration.ofSeconds(45)));
    }

    public CompletableFuture<ExtensionCaptureService.CaptureResult> discoverFromDirectoryAsync(Path customDir) {
        Objects.requireNonNull(customDir, "customDir must not be null");
        return discoverAsync(new ExtensionCaptureService.CaptureRequest(
            "dir", List.of(customDir), storagePaths.defaultInventoryFile(), Duration.ofSeconds(45)));
    }

    public CompletableFuture<ExtensionCaptureService.CaptureResult> discoverAsync(
        ExtensionCaptureService.CaptureRequest request
    ) {
        Objects.requireNonNull(request, "request must not be null");
        updateUiState(true, "Discovering local VS Code extensions...");
        return captureService.discoverAsync(request).whenComplete((result, throwable) -> {
            if (throwable != null) {
                updateUiState(false, "Extension discovery error: " + throwable.getMessage());
                return;
            }
            this.lastCaptureResult = result;
            if (result.success()) {
                ExtensionInventory enriched = mergeCustomSourceProviders(result.inventory());
                runOnUiOrCurrentThread(() -> {
                    registry.replaceInventory(enriched);
                    discovering.set(false);
                    statusMessage.set(result.statusMessage());
                });
            } else {
                updateUiState(false, result.statusMessage());
            }
        });
    }

    public boolean cancelDiscovery() {
        boolean terminated = captureService.cancelActiveCapture();
        installCancelRequested.set(true);
        updateUiState(false, "Extension operation cancellation requested.");
        return terminated;
    }

    public CompletableFuture<ExtensionInstallationResult> installVsixAsync(
        Path vsixFile,
        boolean allowOverwriteOrDowngrade
    ) {
        installCancelRequested.set(false);
        updateOperationState(true, "Validating & installing VSIX: " + vsixFile.getFileName() + "...");
        return installationService.installFromVsixAsync(
            vsixFile, allowOverwriteOrDowngrade, installCancelRequested::get
        ).whenComplete((res, err) -> {
            if (err != null) {
                updateOperationState(false, "Installation error: " + err.getMessage());
            } else if (res.success()) {
                updateOperationState(false, "Installed " + res.displayName() + " v" + res.version()
                    + " [" + res.activationStatus().displayLabel() + "]");
            } else {
                updateOperationState(false, res.failureReason());
            }
        });
    }

    public CompletableFuture<ExtensionInstallationResult> importLocalDirectoryAsync(
        Path localDir,
        boolean allowOverwriteOrDowngrade
    ) {
        installCancelRequested.set(false);
        updateOperationState(true, "Validating & importing local extension: " + localDir.getFileName() + "...");
        return installationService.importFromDirectoryAsync(
            localDir, allowOverwriteOrDowngrade, installCancelRequested::get
        ).whenComplete((res, err) -> {
            if (err != null) {
                updateOperationState(false, "Import error: " + err.getMessage());
            } else if (res.success()) {
                updateOperationState(false, "Imported " + res.displayName() + " v" + res.version()
                    + " [" + res.activationStatus().displayLabel() + "]");
            } else {
                updateOperationState(false, res.failureReason());
            }
        });
    }

    public ExtensionInventory importInventoryFile(Path inventoryJsonFile) throws IOException {
        Objects.requireNonNull(inventoryJsonFile, "inventoryJsonFile must not be null");
        ExtensionInventory imported = repository.load(inventoryJsonFile);
        storagePaths.ensureDirectoriesExist();
        repository.save(storagePaths.defaultInventoryFile(), imported);
        runOnUiOrCurrentThread(() -> {
            registry.replaceInventory(imported);
            statusMessage.set("Imported " + imported.summary().totalDiscovered()
                + " extension records from " + inventoryJsonFile.getFileName());
        });
        return imported;
    }

    public List<ExtensionDescriptor> searchAndFilter(
        String searchQuery,
        ExtensionSearchService.Filter filter,
        ExtensionSource.Kind sourceFilter,
        ExtensionSearchService.SortOrder sortOrder
    ) {
        return searchService.query(
            registry.allExtensions(),
            searchQuery,
            filter,
            sourceFilter,
            sortOrder
        );
    }

    public VsixInspectionService.VsixInspectionReport inspectVsixPackage(Path vsixFile) throws IOException {
        return vsixInspectionService.inspect(vsixFile);
    }

    private ExtensionInventory mergeCustomSourceProviders(ExtensionInventory base) {
        if (sourceProviders.isEmpty()) {
            return base;
        }
        List<ExtensionDescriptor> merged = new ArrayList<>(base.extensions());
        List<ExtensionSource.DiscoverySourceInfo> sources = new ArrayList<>(base.discoverySources());
        for (ExtensionSource.ExtensionSourceProvider provider : sourceProviders) {
            if (provider.isAvailable()) {
                List<ExtensionDescriptor> extra = provider.discover();
                merged.addAll(extra);
                sources.add(new ExtensionSource.DiscoverySourceInfo(
                    provider.sourceName(),
                    provider.sourceKind(),
                    provider.sourceName(),
                    true,
                    extra.size(),
                    "Discovered from registered provider."
                ));
            }
        }
        return new ExtensionInventory(
            base.schemaVersion(),
            base.captureTimestamp(),
            base.platform(),
            sources,
            base.summary(),
            base.warnings(),
            base.errors(),
            merged
        );
    }

    private void updateUiState(boolean isDiscovering, String message) {
        runOnUiOrCurrentThread(() -> {
            discovering.set(isDiscovering);
            statusMessage.set(message);
        });
    }

    private void updateOperationState(boolean isOperating, String message) {
        runOnUiOrCurrentThread(() -> {
            operating.set(isOperating);
            statusMessage.set(message);
        });
    }

    private static void runOnUiOrCurrentThread(Runnable action) {
        if (Platform.isFxApplicationThread()) {
            action.run();
        } else {
            try {
                Platform.runLater(action);
            } catch (IllegalStateException fxToolkitNotStarted) {
                action.run();
            }
        }
    }
}
