package rkcc.studio.extensions;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.function.BooleanSupplier;

/**
 * Transactional installation and local-import pipeline supporting preview generation, fresh
 * validation inside isolated staging, upgrade/downgrade/reinstall semantics, rollback on error or
 * cancellation, and persistent activation tracking.
 */
public final class ExtensionInstallationService {

    private final ExtensionStoragePaths storagePaths;
    private final ExtensionCompatibilityAnalyzer compatibilityAnalyzer;
    private final ExtensionPackageValidator packageValidator;
    private final VsixInspectionService vsixInspectionService;
    private final ExtensionDependencyResolver dependencyResolver;
    private final ExtensionTransactionManager transactionManager;
    private final InstalledExtensionRegistry installedRegistry;
    private final InstalledExtensionRepository installedRepository;
    private final ExtensionActivationService activationService;

    public ExtensionInstallationService(
        ExtensionStoragePaths storagePaths,
        ExtensionCompatibilityAnalyzer compatibilityAnalyzer,
        ExtensionPackageValidator packageValidator,
        VsixInspectionService vsixInspectionService,
        ExtensionDependencyResolver dependencyResolver,
        ExtensionTransactionManager transactionManager,
        InstalledExtensionRegistry installedRegistry,
        InstalledExtensionRepository installedRepository,
        ExtensionActivationService activationService
    ) {
        this.storagePaths = Objects.requireNonNull(storagePaths, "storagePaths must not be null");
        this.compatibilityAnalyzer = Objects.requireNonNull(compatibilityAnalyzer, "compatibilityAnalyzer must not be null");
        this.packageValidator = Objects.requireNonNull(packageValidator, "packageValidator must not be null");
        this.vsixInspectionService = Objects.requireNonNull(vsixInspectionService, "vsixInspectionService must not be null");
        this.dependencyResolver = Objects.requireNonNull(dependencyResolver, "dependencyResolver must not be null");
        this.transactionManager = Objects.requireNonNull(transactionManager, "transactionManager must not be null");
        this.installedRegistry = Objects.requireNonNull(installedRegistry, "installedRegistry must not be null");
        this.installedRepository = Objects.requireNonNull(installedRepository, "installedRepository must not be null");
        this.activationService = Objects.requireNonNull(activationService, "activationService must not be null");
    }

    public ExtensionInstallationPlan prepareVsixInstallPlan(Path vsixFile)
        throws ExtensionOperationException {
        Objects.requireNonNull(vsixFile, "vsixFile must not be null");
        Path normalized = vsixFile.toAbsolutePath().normalize();
        ExtensionSecurityPolicy.ensureNotSymlinkOrReparsePoint(normalized);

        VsixInspectionService.VsixInspectionReport report;
        try {
            report = vsixInspectionService.inspect(normalized);
        } catch (IOException ex) {
            throw new ExtensionOperationException(
                ExtensionOperationException.Reason.INVALID_PACKAGE,
                ex.getMessage(),
                ex
            );
        }
        if (!report.hasPackageManifest() || !report.extensionDescriptor().manifest().manifestValid()) {
            throw new ExtensionOperationException(
                ExtensionOperationException.Reason.INVALID_MANIFEST,
                "VSIX lacks a valid extension/package.json manifest: "
                    + String.join("; ", report.extensionDescriptor().manifest().validationErrors())
            );
        }

        ExtensionDescriptor descriptor = report.extensionDescriptor();
        return buildPlan(
            ExtensionSource.Kind.VSIX_PACKAGE,
            normalized,
            report.packageSizeBytes(),
            descriptor.manifest(),
            descriptor.compatibility(),
            report.securityWarnings()
        );
    }

    public ExtensionInstallationPlan prepareLocalDirectoryImportPlan(Path localDirectory)
        throws ExtensionOperationException {
        Objects.requireNonNull(localDirectory, "localDirectory must not be null");
        Path dir = localDirectory.toAbsolutePath().normalize();
        ExtensionSecurityPolicy.ensureNotSymlinkOrReparsePoint(dir);
        if (!Files.isDirectory(dir, LinkOption.NOFOLLOW_LINKS)) {
            throw new ExtensionOperationException(
                ExtensionOperationException.Reason.NOT_FOUND,
                "Local extension directory does not exist: " + dir
            );
        }
        Path manifestFile = dir.resolve("package.json");
        ExtensionManifest manifest = packageValidator.parseAndValidateManifestFile(
            manifestFile, dir.getFileName().toString());
        ExtensionCompatibilityReport compat = compatibilityAnalyzer.analyze(manifest);

        long approxSize = 0L;
        try (var s = Files.walk(dir, 3)) {
            approxSize = s.filter(p -> Files.isRegularFile(p, LinkOption.NOFOLLOW_LINKS))
                .mapToLong(p -> {
                    try {
                        return Files.size(p);
                    } catch (IOException ex) {
                        return 0L;
                    }
                })
                .sum();
        } catch (IOException ignored) {
            // Keep 0 approximation if directory walk fails partially
        }

        List<String> secWarnings = new ArrayList<>();
        if (manifest.hasExecutableEntryPoint()) {
            secWarnings.add("Contains JavaScript entry point(s); never executed by RKCC Studio.");
        }
        return buildPlan(
            ExtensionSource.Kind.VSCODE_DEFAULT_DIR,
            dir,
            approxSize,
            manifest,
            compat,
            secWarnings
        );
    }

    public CompletableFuture<ExtensionInstallationResult> installFromVsixAsync(
        Path vsixFile,
        boolean allowOverwriteOrDowngrade,
        BooleanSupplier cancelRequested
    ) {
        return CompletableFuture.supplyAsync(() ->
            installFromVsixBlocking(vsixFile, allowOverwriteOrDowngrade, cancelRequested));
    }

    public CompletableFuture<ExtensionInstallationResult> importFromDirectoryAsync(
        Path localDir,
        boolean allowOverwriteOrDowngrade,
        BooleanSupplier cancelRequested
    ) {
        return CompletableFuture.supplyAsync(() ->
            importFromLocalDirectoryBlocking(localDir, allowOverwriteOrDowngrade, cancelRequested));
    }

    public ExtensionInstallationResult installFromVsixBlocking(
        Path vsixFile,
        boolean allowOverwriteOrDowngrade,
        BooleanSupplier cancelRequested
    ) {
        return executeInstallTransaction(
            ExtensionSource.Kind.VSIX_PACKAGE,
            vsixFile,
            true,
            allowOverwriteOrDowngrade,
            cancelRequested
        );
    }

    public ExtensionInstallationResult importFromLocalDirectoryBlocking(
        Path localDir,
        boolean allowOverwriteOrDowngrade,
        BooleanSupplier cancelRequested
    ) {
        return executeInstallTransaction(
            ExtensionSource.Kind.VSCODE_DEFAULT_DIR,
            localDir,
            false,
            allowOverwriteOrDowngrade,
            cancelRequested
        );
    }

    private ExtensionInstallationResult executeInstallTransaction(
        ExtensionSource.Kind sourceKind,
        Path sourcePath,
        boolean isVsix,
        boolean allowOverwriteOrDowngrade,
        BooleanSupplier cancelRequested
    ) {
        try {
            return transactionManager.executeSerialized(() -> {
                Path stagingDir;
                try {
                    stagingDir = transactionManager.createStagingDirectory(isVsix ? "vsix" : "dir");
                } catch (IOException ex) {
                    throw new ExtensionOperationException(
                        ExtensionOperationException.Reason.IO_FAILURE,
                        "Failed to create isolated staging directory: " + ex.getMessage(),
                        ex
                    );
                }
                Path destinationDir = null;
                Path backupDir = null;
                Optional<InstalledExtension> previousOpt = Optional.empty();
                String extId = "";
                String displayName = "";
                String publisher = "";
                String version = "";

                try {
                    ExtensionPackageValidator.ValidatedStagingResult staged = isVsix
                        ? packageValidator.extractAndValidateVsix(sourcePath, stagingDir, cancelRequested)
                        : packageValidator.copyAndValidateLocalDirectory(sourcePath, stagingDir, cancelRequested);

                    ExtensionManifest manifest = staged.manifest();
                    extId = ExtensionSecurityPolicy.validateExtensionId(manifest.extensionId());
                    version = ExtensionSecurityPolicy.validateVersionSegment(manifest.version());
                    displayName = manifest.displayName();
                    publisher = manifest.publisher();

                    previousOpt = installedRegistry.findById(extId);
                    if (previousOpt.isPresent()) {
                        InstalledExtension existing = previousOpt.get();
                        int cmp = SemVerComparator.INSTANCE.compare(version, existing.activeVersion());
                        if (cmp <= 0 && !allowOverwriteOrDowngrade) {
                            String verb = cmp == 0 ? "reinstall same version" : "downgrade to older version";
                            throw new ExtensionOperationException(
                                ExtensionOperationException.Reason.TRANSACTION_FAILED,
                                "Confirmation required to " + verb + " (" + existing.activeVersion() + " -> " + version + ")."
                            );
                        }
                    }

                    destinationDir = storagePaths.installedExtensionVersionDir(extId, version);
                    backupDir = transactionManager.promoteWithBackup(stagingDir, destinationDir);

                    Path finalDest = destinationDir;
                    ExtensionManifest installedManifest = packageValidator.parseAndValidateManifestFile(
                        finalDest.resolve("package.json"), extId);

                    List<String> versionsOnDisk = collectSortedVersions(
                        storagePaths.installedExtensionRoot(extId), version);
                    String now = OffsetDateTime.now().toString();
                    String installedAt = previousOpt.map(InstalledExtension::installedAt).orElse(now);

                    InstalledExtension candidate = new InstalledExtension(
                        extId,
                        publisher,
                        installedManifest.name(),
                        installedManifest.displayName(),
                        version,
                        versionsOnDisk,
                        true,
                        sourceKind,
                        staged.compatibility().state(),
                        staged.compatibility().primaryCategory(),
                        InstalledExtensionStatus.ContributionActivationStatus.NONE,
                        installedAt,
                        now,
                        finalDest,
                        installedManifest,
                        staged.compatibility(),
                        InstalledExtension.ResourceCounts.zero(),
                        staged.securityWarnings()
                    );

                    var depReport = dependencyResolver.analyze(
                        installedManifest,
                        installedRegistry.installedIds(),
                        installedRegistry.dependencyGraph()
                    );
                    List<String> combinedWarnings = new ArrayList<>(staged.securityWarnings());
                    combinedWarnings.addAll(depReport.warnings());

                    var activationOutcome = activationService.activateExtension(candidate);
                    combinedWarnings.addAll(activationOutcome.warnings());

                    InstalledExtension finalized = candidate.withEnabledAndActivation(
                        true,
                        activationOutcome.activationStatus(),
                        activationOutcome.resourceCounts(),
                        combinedWarnings.stream().distinct().toList(),
                        now
                    );

                    List<InstalledExtension> nextRegistryList = new ArrayList<>();
                    for (InstalledExtension ex : installedRegistry.allInstalled()) {
                        if (!ex.extensionId().equalsIgnoreCase(extId)) {
                            nextRegistryList.add(ex);
                        }
                    }
                    nextRegistryList.add(finalized);

                    installedRepository.save(nextRegistryList);
                    installedRegistry.replaceAll(nextRegistryList);
                    transactionManager.commitCleanup(stagingDir, backupDir);

                    List<String> supportedSummary = summarizeSupportedResources(finalized, activationOutcome);
                    return new ExtensionInstallationResult(
                        true,
                        false,
                        false,
                        extId,
                        finalized.displayName(),
                        publisher,
                        version,
                        sourceKind,
                        finalDest,
                        finalized.compatibilityState(),
                        finalized.lifecycleState(),
                        finalized.activationStatus(),
                        supportedSummary,
                        activationOutcome.unsupportedContributions(),
                        finalized.warnings(),
                        "",
                        finalized
                    );
                } catch (Throwable failure) {
                    boolean cancelled = failure instanceof ExtensionOperationException op
                        && op.reason() == ExtensionOperationException.Reason.CANCELLED;

                    if (destinationDir != null) {
                        transactionManager.rollbackPromotion(destinationDir, backupDir);
                    }
                    ExtensionTransactionManager.deleteTreeQuietly(stagingDir);
                    if (!extId.isEmpty()) {
                        activationService.deactivateExtension(extId);
                        if (previousOpt.isPresent() && previousOpt.get().enabled()) {
                            activationService.activateExtension(previousOpt.get());
                        }
                    }

                    String message = failure.getMessage() != null
                        ? failure.getMessage()
                        : failure.getClass().getSimpleName();
                    return ExtensionInstallationResult.failed(
                        cancelled,
                        true,
                        extId,
                        displayName,
                        publisher,
                        version,
                        sourceKind,
                        message
                    );
                }
            });
        } catch (ExtensionOperationException ex) {
            return ExtensionInstallationResult.failed(
                ex.reason() == ExtensionOperationException.Reason.CANCELLED,
                false,
                "",
                sourcePath != null && sourcePath.getFileName() != null ? sourcePath.getFileName().toString() : "",
                "",
                "",
                sourceKind,
                ex.getMessage()
            );
        }
    }

    private ExtensionInstallationPlan buildPlan(
        ExtensionSource.Kind sourceKind,
        Path sourcePath,
        long packageSizeBytes,
        ExtensionManifest manifest,
        ExtensionCompatibilityReport compat,
        List<String> securityWarnings
    ) throws ExtensionOperationException {
        String safeId = ExtensionSecurityPolicy.validateExtensionId(manifest.extensionId());
        String safeVer = ExtensionSecurityPolicy.validateVersionSegment(manifest.version());
        Path destDir = storagePaths.installedExtensionVersionDir(safeId, safeVer);

        Optional<InstalledExtension> existing = installedRegistry.findById(safeId);
        ExtensionInstallationPlan.OperationKind opKind;
        if (existing.isEmpty()) {
            opKind = sourceKind == ExtensionSource.Kind.VSIX_PACKAGE
                ? ExtensionInstallationPlan.OperationKind.INSTALL_VSIX
                : ExtensionInstallationPlan.OperationKind.IMPORT_LOCAL_DIRECTORY;
        } else {
            int cmp = SemVerComparator.INSTANCE.compare(safeVer, existing.get().activeVersion());
            if (cmp > 0) {
                opKind = ExtensionInstallationPlan.OperationKind.UPGRADE;
            } else if (cmp < 0) {
                opKind = ExtensionInstallationPlan.OperationKind.DOWNGRADE;
            } else {
                opKind = ExtensionInstallationPlan.OperationKind.REINSTALL;
            }
        }

        var depReport = dependencyResolver.analyze(
            manifest, installedRegistry.installedIds(), installedRegistry.dependencyGraph());

        List<String> supported = summarizeSupportedPreview(manifest);
        List<String> unsupported = ExtensionActivationService.computeUnsupportedPoints(manifest);

        List<String> mergedSecurityWarnings = new ArrayList<>(securityWarnings);
        mergedSecurityWarnings.addAll(depReport.warnings());

        return new ExtensionInstallationPlan(
            opKind,
            sourceKind,
            sourcePath,
            packageSizeBytes,
            manifest,
            compat,
            depReport,
            supported,
            unsupported,
            mergedSecurityWarnings.stream().distinct().toList(),
            existing.map(InstalledExtension::activeVersion).orElse(null),
            existing.map(InstalledExtension::installedVersions).orElse(List.of()),
            destDir
        );
    }

    private static List<String> collectSortedVersions(Path extRoot, String ensuredVersion) {
        List<String> versions = new ArrayList<>();
        if (Files.isDirectory(extRoot, LinkOption.NOFOLLOW_LINKS)) {
            try (var stream = Files.list(extRoot)) {
                for (Path p : stream.toList()) {
                    if (Files.isDirectory(p, LinkOption.NOFOLLOW_LINKS)
                        && Files.isRegularFile(p.resolve("package.json"), LinkOption.NOFOLLOW_LINKS)) {
                        String ver = p.getFileName().toString();
                        try {
                            versions.add(ExtensionSecurityPolicy.validateVersionSegment(ver));
                        } catch (ExtensionOperationException ignored) {
                            // Ignore stray dirs
                        }
                    }
                }
            } catch (IOException ignored) {
                // Fallback
            }
        }
        if (!versions.contains(ensuredVersion)) {
            versions.add(ensuredVersion);
        }
        versions.sort(SemVerComparator.INSTANCE);
        return versions;
    }

    private static List<String> summarizeSupportedPreview(ExtensionManifest manifest) {
        List<String> list = new ArrayList<>();
        for (var summary : manifest.contributionSummaries()) {
            switch (summary.contributionPoint()) {
                case "themes" -> list.add(summary.itemCount() + " color theme(s)");
                case "snippets" -> list.add(summary.itemCount() + " snippet contribution file(s)");
                case "languages" -> list.add(summary.itemCount() + " language configuration(s)");
                case "grammars" -> list.add(summary.itemCount() + " grammar resource(s) (metadata only)");
                default -> { }
            }
        }
        return list;
    }

    private static List<String> summarizeSupportedResources(
        InstalledExtension ext,
        ExtensionActivationService.ActivationOutcome outcome
    ) {
        List<String> list = new ArrayList<>();
        var c = outcome.resourceCounts();
        if (c.themes() > 0) {
            list.add(c.themes() + " color theme(s)");
        }
        if (c.snippets() > 0) {
            list.add(c.snippets() + " code snippet(s)");
        }
        if (c.languages() > 0) {
            list.add(c.languages() + " language configuration(s)");
        }
        if (c.grammars() > 0) {
            list.add(c.grammars() + " grammar metadata resource(s)");
        }
        if (list.isEmpty() && ext.manifest().detectedContributionPoints().isEmpty()) {
            list.add("Manifest metadata installed");
        }
        return list;
    }
}
