package rkcc.studio.marketplace;

import rkcc.studio.extensions.ExtensionDiscoveryService;
import rkcc.studio.extensions.ExtensionInstallationPlan;
import rkcc.studio.extensions.ExtensionInstallationResult;
import rkcc.studio.extensions.InstalledExtension;
import rkcc.studio.extensions.SemVerComparator;
import rkcc.studio.extensions.VsixInspectionService;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * Coordinates Open VSX registry search, stale-response protection, bounded dependency resolution,
 * streamed VSIX download, security inspection, existing transactional installation, and update
 * detection synchronized with InstalledExtensionRegistry.
 */
public final class MarketplaceService {

    public record PreparedInstall(
        MarketplaceModels.ExtensionId extensionId,
        MarketplaceModels.ExtensionVersion versionMeta,
        MarketplaceModels.DownloadResult downloadResult,
        VsixInspectionService.VsixInspectionReport inspectionReport,
        ExtensionInstallationPlan installationPlan,
        MarketplaceModels.CompatibilityAssessment compatibility,
        List<MarketplaceModels.DependencyPlanNode> dependencyNodes
    ) {
    }

    public record MarketplaceInstallOutcome(
        boolean success,
        boolean cancelled,
        MarketplaceModels.ExtensionId extensionId,
        String installedVersion,
        MarketplaceModels.DownloadResult downloadResult,
        ExtensionInstallationResult installationResult,
        MarketplaceModels.CompatibilityAssessment compatibility,
        String message
    ) {
    }

    private static final int MAX_DEPENDENCY_NODES = 12;

    private final ExtensionDiscoveryService discoveryService;
    private final MarketplaceHttpClient httpClient;
    private final MarketplaceCacheRepository cacheRepository;
    private final MarketplaceRegistryProvider registryProvider;
    private final VsixDownloadService downloadService;

    private final ExecutorService searchExecutor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "rkcc-marketplace-search");
        t.setDaemon(true);
        return t;
    });
    private final ExecutorService workExecutor = Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "rkcc-marketplace-worker");
        t.setDaemon(true);
        return t;
    });

    private final AtomicLong activeSearchSeq = new AtomicLong(0);
    private volatile AtomicBoolean activeSearchCancel = new AtomicBoolean(false);
    private final Set<String> activeInstalls = ConcurrentHashMap.newKeySet();
    private final List<MarketplaceModels.UpdateCandidate> cachedUpdates = new CopyOnWriteArrayList<>();

    public MarketplaceService(
        ExtensionDiscoveryService discoveryService,
        MarketplaceHttpClient httpClient,
        MarketplaceCacheRepository cacheRepository,
        MarketplaceRegistryProvider registryProvider,
        VsixDownloadService downloadService
    ) {
        this.discoveryService = Objects.requireNonNull(discoveryService, "discoveryService must not be null");
        this.httpClient = Objects.requireNonNull(httpClient, "httpClient must not be null");
        this.cacheRepository = Objects.requireNonNull(cacheRepository, "cacheRepository must not be null");
        this.registryProvider = Objects.requireNonNull(registryProvider, "registryProvider must not be null");
        this.downloadService = Objects.requireNonNull(downloadService, "downloadService must not be null");
        this.downloadService.sweepAbandonedDownloads();
    }

    public ExtensionDiscoveryService discoveryService() {
        return discoveryService;
    }

    public MarketplaceRegistryProvider registryProvider() {
        return registryProvider;
    }

    public MarketplaceHttpClient httpClient() {
        return httpClient;
    }

    public MarketplaceCacheRepository cacheRepository() {
        return cacheRepository;
    }

    public boolean isInstallActive(String extensionId) {
        return extensionId != null && activeInstalls.contains(extensionId.trim().toLowerCase(Locale.ROOT));
    }

    public List<MarketplaceModels.UpdateCandidate> lastDiscoveredUpdates() {
        return List.copyOf(cachedUpdates);
    }

    public long latestSearchSequence() {
        return activeSearchSeq.get();
    }

    public void cancelActiveSearch() {
        activeSearchSeq.incrementAndGet();
        activeSearchCancel.set(true);
    }

    public CompletableFuture<MarketplaceModels.SearchResponse> searchAsync(
        MarketplaceModels.SearchRequest request,
        boolean forceRefresh
    ) {
        long seq = activeSearchSeq.incrementAndGet();
        activeSearchCancel.set(true);
        AtomicBoolean myCancel = new AtomicBoolean(false);
        activeSearchCancel = myCancel;
        BooleanSupplier cancelCheck = () -> myCancel.get() || activeSearchSeq.get() != seq;

        return CompletableFuture.supplyAsync(
            () -> registryProvider.search(request, forceRefresh, cancelCheck),
            searchExecutor
        );
    }

    public List<MarketplaceModels.ExtensionSummary> applyLocalCompatibilityFilter(
        List<MarketplaceModels.ExtensionSummary> loaded,
        MarketplaceModels.CompatibilityFilter filter
    ) {
        if (loaded == null || loaded.isEmpty()) {
            return List.of();
        }
        if (filter == null || filter == MarketplaceModels.CompatibilityFilter.ALL) {
            return loaded;
        }
        Set<String> updateIds = cachedUpdates.stream()
            .map(u -> u.id().canonicalId())
            .collect(java.util.stream.Collectors.toSet());
        return loaded.stream()
            .filter(item -> {
                String canonical = item.id().canonicalId();
                boolean installed = discoveryService.installedRegistry().findById(canonical).isPresent();
                MarketplaceModels.CompatibilityLevel lvl = item.preliminaryCompatibility().level();
                return switch (filter) {
                    case ALL -> true;
                    case INSTALLED -> installed;
                    case UPDATES_AVAILABLE -> updateIds.contains(canonical);
                    case SUPPORTED_OR_PARTIAL ->
                        lvl == MarketplaceModels.CompatibilityLevel.SUPPORTED_DECLARATIVE
                            || lvl == MarketplaceModels.CompatibilityLevel.PARTIALLY_SUPPORTED;
                    case REQUIRES_HOST ->
                        lvl == MarketplaceModels.CompatibilityLevel.REQUIRES_JS_HOST
                            || lvl == MarketplaceModels.CompatibilityLevel.REQUIRES_LANGUAGE_SERVER
                            || lvl == MarketplaceModels.CompatibilityLevel.REQUIRES_DEBUGGER;
                    case UNSUPPORTED ->
                        lvl == MarketplaceModels.CompatibilityLevel.PLATFORM_INCOMPATIBLE
                            || lvl == MarketplaceModels.CompatibilityLevel.UNSUPPORTED;
                };
            })
            .toList();
    }

    public CompletableFuture<MarketplaceModels.ExtensionDetails> fetchDetailsAsync(
        MarketplaceModels.ExtensionId id,
        String preferredVersion,
        MarketplaceTargetPlatform targetPlatform,
        boolean fetchDocs,
        boolean forceRefresh,
        BooleanSupplier cancelRequested
    ) {
        return CompletableFuture.supplyAsync(
            () -> registryProvider.fetchDetails(id, preferredVersion, targetPlatform, fetchDocs, forceRefresh, cancelRequested),
            workExecutor
        );
    }

    public CompletableFuture<PreparedInstall> prepareInstallAsync(
        MarketplaceModels.ExtensionId id,
        String requestedVersion,
        MarketplaceTargetPlatform requestedPlatform,
        Consumer<MarketplaceModels.OperationProgress> progressListener,
        BooleanSupplier cancelRequested
    ) {
        return CompletableFuture.supplyAsync(
            () -> prepareInstallBlocking(id, requestedVersion, requestedPlatform, progressListener, cancelRequested),
            workExecutor
        );
    }

    public PreparedInstall prepareInstallBlocking(
        MarketplaceModels.ExtensionId id,
        String requestedVersion,
        MarketplaceTargetPlatform requestedPlatform,
        Consumer<MarketplaceModels.OperationProgress> progressListener,
        BooleanSupplier cancelRequested
    ) {
        Objects.requireNonNull(id, "id must not be null");
        String canonical = id.canonicalId();
        if (!activeInstalls.add(canonical)) {
            throw new IllegalStateException("An installation or update is already running for " + canonical);
        }

        Path tempVsix = null;
        try {
            emitProgress(progressListener, MarketplaceModels.OperationState.RESOLVING_METADATA, canonical,
                "Resolving package metadata from " + registryProvider.displayName() + "...", 0, -1, true);
            checkNotCancelled(cancelRequested);

            MarketplaceTargetPlatform host = MarketplaceTargetPlatform.detectHostPlatform();
            MarketplaceTargetPlatform chosenPlatform = requestedPlatform == null ? host : requestedPlatform;
            MarketplaceModels.ExtensionVersion resolvedVer = registryProvider.resolvePackageVersion(
                id, requestedVersion, chosenPlatform, cancelRequested);
            checkNotCancelled(cancelRequested);

            if (!resolvedVer.targetPlatform().isCompatibleWithHost(host)) {
                throw new IllegalStateException(
                    "Refused incompatible package: " + canonical + "@" + resolvedVer.version()
                        + " targets " + resolvedVer.targetPlatform().displayName()
                        + " (current host: " + host.displayName() + ")."
                );
            }

            emitProgress(progressListener, MarketplaceModels.OperationState.DOWNLOADING, canonical,
                "Downloading " + canonical + "@" + resolvedVer.version() + "...", 0, -1, true);
            MarketplaceModels.DownloadResult download = downloadService.downloadVsix(
                id,
                resolvedVer,
                (bytes, total) -> emitProgress(
                    progressListener,
                    MarketplaceModels.OperationState.DOWNLOADING,
                    canonical,
                    total > 0
                        ? String.format(Locale.ROOT, "Downloading %.1f / %.1f MB...", bytes / 1_048_576.0, total / 1_048_576.0)
                        : String.format(Locale.ROOT, "Downloading %.1f MB...", bytes / 1_048_576.0),
                    bytes,
                    total,
                    true
                ),
                cancelRequested
            );
            tempVsix = download.tempVsixFile();
            checkNotCancelled(cancelRequested);

            emitProgress(progressListener, MarketplaceModels.OperationState.INSPECTING_PACKAGE, canonical,
                "Inspecting VSIX archive safety and package.json...", 0, -1, true);
            VsixInspectionService.VsixInspectionReport inspection = discoveryService.vsixInspectionService().inspect(tempVsix);
            ExtensionInstallationPlan plan = discoveryService.installationService().prepareVsixInstallPlan(tempVsix);
            checkNotCancelled(cancelRequested);

            emitProgress(progressListener, MarketplaceModels.OperationState.CHECKING_COMPATIBILITY, canonical,
                "Analyzing declared contributions and host compatibility...", 0, -1, true);
            MarketplaceModels.CompatibilityAssessment compat = MarketplaceCompatibilityHelper.fromInspectedDescriptor(
                inspection.extensionDescriptor(), resolvedVer.targetPlatform(), host);
            checkNotCancelled(cancelRequested);

            emitProgress(progressListener, MarketplaceModels.OperationState.RESOLVING_DEPENDENCIES, canonical,
                "Resolving dependencies and extension packs...", 0, -1, true);
            List<MarketplaceModels.DependencyPlanNode> depNodes = resolveDependenciesBounded(
                plan, host, cancelRequested);

            emitProgress(progressListener, MarketplaceModels.OperationState.AWAITING_CONFIRMATION, canonical,
                "Ready for installation confirmation.", 0, -1, false);
            return new PreparedInstall(id, resolvedVer, download, inspection, plan, compat, depNodes);
        } catch (Exception ex) {
            if (tempVsix != null) {
                downloadService.cleanupTempDownload(tempVsix);
            }
            activeInstalls.remove(canonical);
            if (isCancelled(cancelRequested)) {
                emitProgress(progressListener, MarketplaceModels.OperationState.CANCELLED, canonical,
                    "Operation cancelled.", 0, 0, false);
                throw new IllegalStateException("Cancelled by user.", ex);
            }
            emitProgress(progressListener, MarketplaceModels.OperationState.FAILED, canonical,
                ex.getMessage(), 0, 0, false);
            throw ex instanceof RuntimeException re ? re : new IllegalStateException(ex.getMessage(), ex);
        }
    }

    public CompletableFuture<MarketplaceInstallOutcome> commitPreparedInstallAsync(
        PreparedInstall prepared,
        boolean installDependencies,
        boolean userConfirmed,
        Consumer<MarketplaceModels.OperationProgress> progressListener,
        BooleanSupplier cancelRequested
    ) {
        return CompletableFuture.supplyAsync(() -> {
            String canonical = prepared.extensionId().canonicalId();
            Path tempVsix = prepared.downloadResult().tempVsixFile();
            try {
                if (!userConfirmed) {
                    emitProgress(progressListener, MarketplaceModels.OperationState.CANCELLED, canonical,
                        "Installation declined by user.", 0, 0, false);
                    return new MarketplaceInstallOutcome(
                        false, true, prepared.extensionId(), "", prepared.downloadResult(),
                        null, prepared.compatibility(), "Installation cancelled before commit."
                    );
                }

                // Install any missing dependencies explicitly approved by user before installing main extension
                if (installDependencies) {
                    for (MarketplaceModels.DependencyPlanNode dep : prepared.dependencyNodes()) {
                        if (isCancelled(cancelRequested)) {
                            throw new IllegalStateException("Cancelled by user.");
                        }
                        if (!dep.alreadyInstalled() && !dep.cycleDetected()
                            && dep.compatibility() != MarketplaceModels.CompatibilityLevel.PLATFORM_INCOMPATIBLE) {
                            installDependencyDirectBlocking(
                                MarketplaceModels.ExtensionId.parse(dep.extensionId()),
                                dep.resolvedVersion(),
                                progressListener,
                                cancelRequested
                            );
                        }
                    }
                }

                emitProgress(progressListener, MarketplaceModels.OperationState.INSTALLING, canonical,
                    "Installing verified package via transactional installer...", 0, -1, false);
                ExtensionInstallationResult result = discoveryService.installationService().installFromVsixBlocking(
                    tempVsix, true, cancelRequested);

                if (result.success() && result.installedExtension() != null) {
                    emitProgress(progressListener, MarketplaceModels.OperationState.ACTIVATING_RESOURCES, canonical,
                        "Activating supported declarative resources...", 0, -1, false);
                    emitProgress(progressListener, MarketplaceModels.OperationState.INSTALLED, canonical,
                        "Installed " + canonical + "@" + result.installedExtension().activeVersion()
                            + (prepared.downloadResult().checksumVerified() ? " (SHA-256 verified)" : ""),
                        1, 1, false);
                    cachedUpdates.removeIf(u -> u.id().canonicalId().equals(canonical)
                        && SemVerComparator.INSTANCE.compare(u.availableVersion(), result.installedExtension().activeVersion()) <= 0);
                } else {
                    String errMsg = !result.failureReason().isBlank()
                        ? result.failureReason() : result.installationStatus().displayLabel();
                    emitProgress(progressListener,
                        result.cancelled() ? MarketplaceModels.OperationState.CANCELLED : MarketplaceModels.OperationState.FAILED,
                        canonical, errMsg, 0, 0, false);
                }

                String outcomeMsg = result.success()
                    ? "Installed " + canonical + "@" + result.version() + " (" + result.activationStatus().displayLabel() + ")"
                    : (!result.failureReason().isBlank() ? result.failureReason() : result.installationStatus().displayLabel());
                return new MarketplaceInstallOutcome(
                    result.success(),
                    result.cancelled(),
                    prepared.extensionId(),
                    result.installedExtension() != null ? result.installedExtension().activeVersion() : "",
                    prepared.downloadResult(),
                    result,
                    prepared.compatibility(),
                    outcomeMsg
                );
            } catch (Exception ex) {
                emitProgress(progressListener,
                    isCancelled(cancelRequested) ? MarketplaceModels.OperationState.CANCELLED : MarketplaceModels.OperationState.FAILED,
                    canonical, ex.getMessage(), 0, 0, false);
                return new MarketplaceInstallOutcome(
                    false, isCancelled(cancelRequested), prepared.extensionId(), "", prepared.downloadResult(),
                    null, prepared.compatibility(), ex.getMessage()
                );
            } finally {
                downloadService.cleanupTempDownload(tempVsix);
                activeInstalls.remove(canonical);
            }
        }, workExecutor);
    }

    public CompletableFuture<List<MarketplaceModels.UpdateCandidate>> checkForUpdatesAsync(
        boolean includePreReleases,
        boolean forceRefresh,
        BooleanSupplier cancelRequested
    ) {
        return CompletableFuture.supplyAsync(() -> {
            List<InstalledExtension> installedList = discoveryService.installedRegistry().allInstalled();
            MarketplaceTargetPlatform host = MarketplaceTargetPlatform.detectHostPlatform();
            List<MarketplaceModels.UpdateCandidate> updates = new ArrayList<>();

            for (InstalledExtension installed : installedList) {
                if (isCancelled(cancelRequested)) {
                    break;
                }
                MarketplaceModels.ExtensionId id;
                try {
                    id = MarketplaceModels.ExtensionId.parse(installed.extensionId());
                } catch (IllegalArgumentException ignored) {
                    continue;
                }
                try {
                    MarketplaceModels.ExtensionDetails details = registryProvider.fetchDetails(
                        id, null, host, false, forceRefresh, cancelRequested);
                    Optional<MarketplaceModels.ExtensionVersion> candidateVer = details.versions().stream()
                        .filter(v -> includePreReleases || !v.preRelease())
                        .findFirst();
                    MarketplaceModels.ExtensionVersion latest = candidateVer.orElse(details.selectedVersion());
                    if (latest != null && !latest.version().isBlank()
                        && SemVerComparator.INSTANCE.compare(latest.version(), installed.activeVersion()) > 0
                        && latest.targetPlatform().isCompatibleWithHost(host)) {
                        updates.add(new MarketplaceModels.UpdateCandidate(
                            id,
                            installed.displayName(),
                            installed.activeVersion(),
                            latest.version(),
                            latest.targetPlatform(),
                            latest.preRelease(),
                            installed.lifecycleState(),
                            latest
                        ));
                    }
                } catch (Exception ignored) {
                    // Single offline/missing extension must not abort update checks for the rest
                }
            }
            cachedUpdates.clear();
            cachedUpdates.addAll(updates);
            return List.copyOf(updates);
        }, workExecutor);
    }

    private void installDependencyDirectBlocking(
        MarketplaceModels.ExtensionId depId,
        String depVersion,
        Consumer<MarketplaceModels.OperationProgress> progressListener,
        BooleanSupplier cancelRequested
    ) throws Exception {
        String depCanonical = depId.canonicalId();
        if (discoveryService.installedRegistry().findById(depCanonical).isPresent()) {
            return;
        }
        MarketplaceTargetPlatform host = MarketplaceTargetPlatform.detectHostPlatform();
        MarketplaceModels.ExtensionVersion verMeta = registryProvider.resolvePackageVersion(
            depId, depVersion, host, cancelRequested);
        if (!verMeta.targetPlatform().isCompatibleWithHost(host)) {
            throw new IllegalStateException("Dependency " + depCanonical + " is incompatible with " + host.displayName());
        }
        MarketplaceModels.DownloadResult dl = downloadService.downloadVsix(
            depId, verMeta, null, cancelRequested);
        try {
            emitProgress(progressListener, MarketplaceModels.OperationState.INSTALLING, depCanonical,
                "Installing dependency " + depCanonical + "@" + verMeta.version() + "...", 0, -1, false);
            ExtensionInstallationResult res = discoveryService.installationService().installFromVsixBlocking(
                dl.tempVsixFile(), true, cancelRequested);
            if (!res.success()) {
                throw new IllegalStateException("Dependency install failed (" + depCanonical + "): " + res.failureReason());
            }
        } finally {
            downloadService.cleanupTempDownload(dl.tempVsixFile());
        }
    }

    private List<MarketplaceModels.DependencyPlanNode> resolveDependenciesBounded(
        ExtensionInstallationPlan plan,
        MarketplaceTargetPlatform host,
        BooleanSupplier cancelRequested
    ) {
        List<MarketplaceModels.DependencyPlanNode> result = new ArrayList<>();
        Set<String> visited = new LinkedHashSet<>();
        visited.add(plan.manifest().extensionId().toLowerCase(Locale.ROOT));

        List<String> declaredDeps = plan.manifest().extensionDependencies();
        List<String> packItems = plan.manifest().extensionPack();

        collectDependencyNodes(declaredDeps, false, visited, host, cancelRequested, result);
        collectDependencyNodes(packItems, true, visited, host, cancelRequested, result);
        return result;
    }

    private void collectDependencyNodes(
        List<String> ids,
        boolean isPackItem,
        Set<String> visited,
        MarketplaceTargetPlatform host,
        BooleanSupplier cancelRequested,
        List<MarketplaceModels.DependencyPlanNode> out
    ) {
        if (ids == null) {
            return;
        }
        for (String rawId : ids) {
            if (isCancelled(cancelRequested) || out.size() >= MAX_DEPENDENCY_NODES) {
                break;
            }
            if (rawId == null || rawId.isBlank()) {
                continue;
            }
            String norm = rawId.trim().toLowerCase(Locale.ROOT);
            boolean cycle = !visited.add(norm);
            boolean installed = discoveryService.installedRegistry().findById(norm).isPresent();
            if (cycle) {
                out.add(new MarketplaceModels.DependencyPlanNode(
                    norm, installed, isPackItem, true,
                    MarketplaceModels.CompatibilityLevel.COMPATIBILITY_UNKNOWN, "",
                    "Dependency cycle detected; skipped."
                ));
                continue;
            }
            if (installed) {
                out.add(new MarketplaceModels.DependencyPlanNode(
                    norm, true, isPackItem, false,
                    MarketplaceModels.CompatibilityLevel.SUPPORTED_DECLARATIVE, "",
                    "Already installed."
                ));
                continue;
            }
            try {
                MarketplaceModels.ExtensionId parsed = MarketplaceModels.ExtensionId.parse(norm);
                MarketplaceModels.ExtensionDetails depDetails = registryProvider.fetchDetails(
                    parsed, null, host, false, false, cancelRequested);
                MarketplaceModels.ExtensionVersion ver = depDetails.selectedVersion();
                MarketplaceModels.CompatibilityAssessment depCompat = MarketplaceCompatibilityHelper.assessPreliminary(
                    ver.targetPlatform(), host, ver.deprecated(), ver.replacementId());
                out.add(new MarketplaceModels.DependencyPlanNode(
                    norm, false, isPackItem, false,
                    depCompat.level(),
                    ver.version(),
                    depCompat.summary()
                ));
            } catch (Exception ex) {
                out.add(new MarketplaceModels.DependencyPlanNode(
                    norm, false, isPackItem, false,
                    MarketplaceModels.CompatibilityLevel.COMPATIBILITY_UNKNOWN, "",
                    "Could not resolve from registry: " + ex.getMessage()
                ));
            }
        }
    }

    private static void emitProgress(
        Consumer<MarketplaceModels.OperationProgress> listener,
        MarketplaceModels.OperationState state,
        String id,
        String msg,
        long bytes,
        long total,
        boolean cancellable
    ) {
        if (listener != null) {
            listener.accept(new MarketplaceModels.OperationProgress(state, id, msg, bytes, total, cancellable));
        }
    }

    private static void checkNotCancelled(BooleanSupplier cancelRequested) {
        if (isCancelled(cancelRequested)) {
            throw new IllegalStateException("Operation cancelled by user.");
        }
    }

    private static boolean isCancelled(BooleanSupplier cancelRequested) {
        return cancelRequested != null && cancelRequested.getAsBoolean();
    }

    public void shutdown() {
        cancelActiveSearch();
        searchExecutor.shutdownNow();
        workExecutor.shutdownNow();
    }
}
