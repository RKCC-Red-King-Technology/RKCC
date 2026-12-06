package rkcc.studio.extensions;

import rkcc.studio.ui.theme.ThemeManager;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Coordinates enabling, disabling, version switching, uninstallation (with transactional backup
 * rollback), and startup restoration of installed RKCC Studio extensions.
 */
public final class ExtensionLifecycleService {

    private final ExtensionStoragePaths storagePaths;
    private final ExtensionPackageValidator packageValidator;
    private final ExtensionCompatibilityAnalyzer compatibilityAnalyzer;
    private final ExtensionTransactionManager transactionManager;
    private final InstalledExtensionRegistry installedRegistry;
    private final InstalledExtensionRepository installedRepository;
    private final ExtensionActivationService activationService;
    private final ThemeManager themeManager;

    public ExtensionLifecycleService(
        ExtensionStoragePaths storagePaths,
        ExtensionPackageValidator packageValidator,
        ExtensionCompatibilityAnalyzer compatibilityAnalyzer,
        ExtensionTransactionManager transactionManager,
        InstalledExtensionRegistry installedRegistry,
        InstalledExtensionRepository installedRepository,
        ExtensionActivationService activationService,
        ThemeManager themeManager
    ) {
        this.storagePaths = Objects.requireNonNull(storagePaths, "storagePaths must not be null");
        this.packageValidator = Objects.requireNonNull(packageValidator, "packageValidator must not be null");
        this.compatibilityAnalyzer = Objects.requireNonNull(compatibilityAnalyzer, "compatibilityAnalyzer must not be null");
        this.transactionManager = Objects.requireNonNull(transactionManager, "transactionManager must not be null");
        this.installedRegistry = Objects.requireNonNull(installedRegistry, "installedRegistry must not be null");
        this.installedRepository = Objects.requireNonNull(installedRepository, "installedRepository must not be null");
        this.activationService = Objects.requireNonNull(activationService, "activationService must not be null");
        this.themeManager = Objects.requireNonNull(themeManager, "themeManager must not be null");
    }

    public List<String> restoreOnStartup(String persistedThemeId) {
        transactionManager.recoverAbandonedTransactions();
        InstalledExtensionRepository.LoadOutcome outcome = installedRepository.load();
        List<String> warnings = new ArrayList<>(outcome.recoveryWarnings());

        List<InstalledExtension> restored = new ArrayList<>();
        for (InstalledExtension ext : outcome.extensions()) {
            if (ext.enabled()) {
                Path pkgDir = ext.packageDirectory();
                Path manifestFile = pkgDir != null ? pkgDir.resolve("package.json") : null;
                if (manifestFile == null || !Files.isRegularFile(manifestFile, LinkOption.NOFOLLOW_LINKS)) {
                    InstalledExtension broken = ext.withEnabledAndActivation(
                        false,
                        InstalledExtensionStatus.ContributionActivationStatus.FAILED,
                        InstalledExtension.ResourceCounts.zero(),
                        appendWarning(ext.warnings(), "Package directory missing on startup; disabled."),
                        OffsetDateTime.now().toString()
                    );
                    restored.add(broken);
                    warnings.add(ext.extensionId() + ": package directory missing on startup.");
                    continue;
                }
                var outcomeAct = activationService.activateExtension(ext);
                restored.add(ext.withEnabledAndActivation(
                    true,
                    outcomeAct.activationStatus(),
                    outcomeAct.resourceCounts(),
                    mergeDistinctWarnings(ext.warnings(), outcomeAct.warnings()),
                    ext.updatedAt()
                ));
            } else {
                var preservedStatus =
                    ext.activationStatus() == InstalledExtensionStatus.ContributionActivationStatus.FAILED
                        ? InstalledExtensionStatus.ContributionActivationStatus.FAILED
                        : InstalledExtensionStatus.ContributionActivationStatus.DISABLED;
                restored.add(ext.withEnabledAndActivation(
                    false,
                    preservedStatus,
                    InstalledExtension.ResourceCounts.zero(),
                    ext.warnings(),
                    ext.updatedAt()
                ));
            }
        }

        installedRegistry.replaceAll(restored);
        try {
            if (!restored.isEmpty() || Files.isRegularFile(storagePaths.installedRegistryFile())) {
                installedRepository.save(restored);
            }
        } catch (IOException ex) {
            warnings.add("Could not update restored registry state: " + ex.getMessage());
        }

        if (persistedThemeId != null && !persistedThemeId.isBlank()) {
            boolean applied = themeManager.setActiveThemeId(persistedThemeId);
            if (!applied && !ThemeManager.DEFAULT_THEME_ID.equalsIgnoreCase(persistedThemeId)) {
                warnings.add("Persisted theme '" + persistedThemeId
                    + "' is unavailable; restored Midnight Violet default.");
            }
        }
        return warnings;
    }

    public InstalledExtension enableExtension(String extensionId) throws ExtensionOperationException {
        return transactionManager.executeSerialized(() -> {
            InstalledExtension current = requireInstalled(extensionId);
            Path manifestFile = current.packageDirectory().resolve("package.json");
            ExtensionManifest validatedManifest = packageValidator.parseAndValidateManifestFile(
                manifestFile, current.extensionId());
            ExtensionCompatibilityReport compat = compatibilityAnalyzer.analyze(validatedManifest);
            String now = OffsetDateTime.now().toString();

            InstalledExtension candidate = new InstalledExtension(
                current.extensionId(),
                current.publisher(),
                current.name(),
                validatedManifest.displayName(),
                current.activeVersion(),
                current.installedVersions(),
                true,
                current.installationSource(),
                compat.state(),
                compat.primaryCategory(),
                InstalledExtensionStatus.ContributionActivationStatus.NONE,
                current.installedAt(),
                now,
                current.packageDirectory(),
                validatedManifest,
                compat,
                InstalledExtension.ResourceCounts.zero(),
                current.warnings()
            );

            var activationOutcome = activationService.activateExtension(candidate);
            InstalledExtension updated = candidate.withEnabledAndActivation(
                true,
                activationOutcome.activationStatus(),
                activationOutcome.resourceCounts(),
                mergeDistinctWarnings(List.of(), activationOutcome.warnings()),
                now
            );

            persistReplacement(updated, () -> activationService.deactivateExtension(current.extensionId()));
            return updated;
        });
    }

    public InstalledExtension disableExtension(String extensionId) throws ExtensionOperationException {
        return transactionManager.executeSerialized(() -> {
            InstalledExtension current = requireInstalled(extensionId);
            activationService.deactivateExtension(current.extensionId());
            InstalledExtension updated = current.withEnabledAndActivation(
                false,
                InstalledExtensionStatus.ContributionActivationStatus.DISABLED,
                InstalledExtension.ResourceCounts.zero(),
                current.warnings(),
                OffsetDateTime.now().toString()
            );

            persistReplacement(updated, () -> {
                if (current.enabled()) {
                    activationService.activateExtension(current);
                }
            });
            return updated;
        });
    }

    public InstalledExtension switchActiveVersion(String extensionId, String targetVersion)
        throws ExtensionOperationException {
        return transactionManager.executeSerialized(() -> {
            InstalledExtension current = requireInstalled(extensionId);
            String safeId = ExtensionSecurityPolicy.validateExtensionId(current.extensionId());
            String safeTargetVer = ExtensionSecurityPolicy.validateVersionSegment(targetVersion);
            if (!current.installedVersions().contains(safeTargetVer)) {
                throw new ExtensionOperationException(
                    ExtensionOperationException.Reason.NOT_FOUND,
                    "Version " + safeTargetVer + " is not installed for " + safeId
                );
            }

            Path targetDir = storagePaths.installedExtensionVersionDir(safeId, safeTargetVer);
            ExtensionManifest targetManifest = packageValidator.parseAndValidateManifestFile(
                targetDir.resolve("package.json"), safeId);
            ExtensionCompatibilityReport compat = compatibilityAnalyzer.analyze(targetManifest);
            String now = OffsetDateTime.now().toString();

            InstalledExtension switchedBase = current.withActiveVersion(
                safeTargetVer,
                current.installedVersions(),
                targetDir,
                targetManifest,
                compat,
                current.enabled(),
                current.enabled()
                    ? InstalledExtensionStatus.ContributionActivationStatus.NONE
                    : InstalledExtensionStatus.ContributionActivationStatus.DISABLED,
                InstalledExtension.ResourceCounts.zero(),
                current.warnings(),
                now
            );

            InstalledExtension finalized;
            if (current.enabled()) {
                var act = activationService.activateExtension(switchedBase);
                finalized = switchedBase.withEnabledAndActivation(
                    true,
                    act.activationStatus(),
                    act.resourceCounts(),
                    act.warnings(),
                    now
                );
            } else {
                finalized = switchedBase;
            }

            persistReplacement(finalized, () -> {
                activationService.deactivateExtension(safeId);
                if (current.enabled()) {
                    activationService.activateExtension(current);
                }
            });
            return finalized;
        });
    }

    public void uninstallExtension(String extensionId) throws ExtensionOperationException {
        transactionManager.executeSerialized(() -> {
            InstalledExtension current = requireInstalled(extensionId);
            String safeId = ExtensionSecurityPolicy.validateExtensionId(current.extensionId());
            Path extRoot = storagePaths.installedExtensionRoot(safeId);
            Path tempBackup = storagePaths.tempDirectory().resolve("uninstall-" + UUID.randomUUID());

            activationService.deactivateExtension(safeId);
            boolean movedToBackup = false;
            try {
                if (Files.exists(extRoot, LinkOption.NOFOLLOW_LINKS)) {
                    Files.createDirectories(storagePaths.tempDirectory());
                    Files.move(extRoot, tempBackup);
                    movedToBackup = true;
                }
                List<InstalledExtension> remaining = installedRegistry.allInstalled().stream()
                    .filter(e -> !e.extensionId().equalsIgnoreCase(safeId))
                    .toList();
                installedRepository.save(remaining);
                installedRegistry.replaceAll(remaining);
                ExtensionTransactionManager.deleteTreeQuietly(tempBackup);
                return null;
            } catch (IOException | RuntimeException ex) {
                if (movedToBackup && Files.exists(tempBackup, LinkOption.NOFOLLOW_LINKS)) {
                    try {
                        Files.move(tempBackup, extRoot);
                    } catch (IOException ignored) {
                        // Backup preserved in temp/
                    }
                }
                if (current.enabled()) {
                    activationService.activateExtension(current);
                }
                throw new ExtensionOperationException(
                    ExtensionOperationException.Reason.TRANSACTION_FAILED,
                    "Failed to uninstall " + safeId + "; restored previous state: " + ex.getMessage(),
                    ex
                );
            }
        });
    }

    private InstalledExtension requireInstalled(String extensionId) throws ExtensionOperationException {
        Optional<InstalledExtension> opt = installedRegistry.findById(extensionId);
        if (opt.isEmpty()) {
            throw new ExtensionOperationException(
                ExtensionOperationException.Reason.NOT_FOUND,
                "Extension is not installed: " + extensionId
            );
        }
        return opt.get();
    }

    private void persistReplacement(InstalledExtension updated, Runnable rollbackAction)
        throws ExtensionOperationException {
        List<InstalledExtension> next = new ArrayList<>();
        for (InstalledExtension item : installedRegistry.allInstalled()) {
            if (item.extensionId().equalsIgnoreCase(updated.extensionId())) {
                next.add(updated);
            } else {
                next.add(item);
            }
        }
        try {
            installedRepository.save(next);
            installedRegistry.replaceAll(next);
        } catch (IOException | RuntimeException ex) {
            if (rollbackAction != null) {
                rollbackAction.run();
            }
            throw new ExtensionOperationException(
                ExtensionOperationException.Reason.TRANSACTION_FAILED,
                "Failed persisting extension registry state: " + ex.getMessage(),
                ex
            );
        }
    }

    private static List<String> appendWarning(List<String> existing, String warning) {
        List<String> list = new ArrayList<>(existing);
        list.add(warning);
        return list;
    }

    private static List<String> mergeDistinctWarnings(List<String> first, List<String> second) {
        List<String> merged = new ArrayList<>(first);
        for (String s : second) {
            if (!merged.contains(s)) {
                merged.add(s);
            }
        }
        return merged;
    }
}
