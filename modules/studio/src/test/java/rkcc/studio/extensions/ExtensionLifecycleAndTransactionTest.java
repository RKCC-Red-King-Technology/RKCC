package rkcc.studio.extensions;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import rkcc.studio.language.LanguageRegistry;
import rkcc.studio.language.SnippetRegistry;
import rkcc.studio.ui.theme.ThemeManager;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies transactional installation, read-only local directory import, SemVer upgrade/downgrade
 * and multi-version switching, enable/disable/uninstall, rollback/abandoned cleanup, startup
 * recovery, operation lock serialization, cancellation, and dependency/pack inspection.
 */
class ExtensionLifecycleAndTransactionTest {

    @TempDir
    Path tempDir;

    private record Harness(
        ExtensionStoragePaths paths,
        ExtensionPackageValidator validator,
        ExtensionTransactionManager txManager,
        InstalledExtensionRegistry registry,
        InstalledExtensionRepository repository,
        ExtensionActivationService activationService,
        ExtensionInstallationService installer,
        ExtensionLifecycleService lifecycle,
        ThemeManager themeManager,
        SnippetRegistry snippetRegistry,
        LanguageRegistry languageRegistry
    ) {
        static Harness create(Path root) {
            ExtensionStoragePaths paths = new ExtensionStoragePaths(root);
            ExtensionCompatibilityAnalyzer compat = new ExtensionCompatibilityAnalyzer();
            ExtensionPackageValidator validator = new ExtensionPackageValidator(compat);
            VsixInspectionService inspector = new VsixInspectionService();
            ExtensionDependencyResolver deps = new ExtensionDependencyResolver();
            ExtensionTransactionManager tx = new ExtensionTransactionManager(paths);
            InstalledExtensionRegistry reg = new InstalledExtensionRegistry();
            InstalledExtensionRepository repo = new InstalledExtensionRepository(paths, compat, validator);
            SnippetRegistry snippets = new SnippetRegistry();
            LanguageRegistry languages = new LanguageRegistry();
            ThemeManager themes = new ThemeManager();
            ExtensionActivationService activation = new ExtensionActivationService(
                paths, themes, snippets, languages
            );
            ExtensionInstallationService installer = new ExtensionInstallationService(
                paths, compat, validator, inspector, deps, tx, reg, repo, activation
            );
            ExtensionLifecycleService lifecycle = new ExtensionLifecycleService(
                paths, validator, compat, tx, reg, repo, activation, themes
            );
            return new Harness(paths, validator, tx, reg, repo, activation, installer, lifecycle, themes, snippets, languages);
        }
    }

    @Test
    void exercisesFullVsixAndLocalDirectoryLifecycleSemVerUpgradeDowngradeSwitchAndUninstall() throws Exception {
        Harness h = Harness.create(tempDir.resolve("studio-storage"));

        // 1. Fresh VSIX install (v1.0.0)
        Path vsix100 = createSnippetVsix(tempDir.resolve("rkcc-demo-1.0.0.vsix"), "1.0.0", "demoOne", "System.out.println($1);");
        ExtensionInstallationPlan plan = h.installer().prepareVsixInstallPlan(vsix100);
        assertEquals(ExtensionInstallationPlan.OperationKind.INSTALL_VSIX, plan.operationKind());
        assertEquals("rkcc-test.demo-ext", plan.manifest().extensionId());

        ExtensionInstallationResult res100 = h.installer().installFromVsixBlocking(vsix100, false, () -> false);
        assertTrue(res100.success(), res100.failureReason());
        assertEquals("1.0.0", res100.version());
        assertTrue(Files.isRegularFile(h.paths().installedExtensionVersionDir("rkcc-test.demo-ext", "1.0.0").resolve("package.json")));
        assertTrue(Files.isRegularFile(h.paths().installedRegistryFile()));
        assertFalse(h.snippetRegistry().searchSnippets("java", "demoOne").isEmpty());

        // 2. Downgrade / same version blocked without confirmation flag
        ExtensionInstallationResult sameBlocked = h.installer().installFromVsixBlocking(vsix100, false, () -> false);
        assertFalse(sameBlocked.success());
        assertTrue(sameBlocked.failureReason().contains("Confirmation required"));

        // 3. SemVer Upgrade (1.0.0 -> 1.1.0) installs without requiring downgrade confirmation
        Path vsix110 = createSnippetVsix(tempDir.resolve("rkcc-demo-1.1.0.vsix"), "1.1.0", "demoTwo", "return $0;");
        ExtensionInstallationPlan upgradePlan = h.installer().prepareVsixInstallPlan(vsix110);
        assertEquals(ExtensionInstallationPlan.OperationKind.UPGRADE, upgradePlan.operationKind());

        ExtensionInstallationResult res110 = h.installer().installFromVsixBlocking(vsix110, false, () -> false);
        assertTrue(res110.success(), res110.failureReason());
        InstalledExtension current = h.registry().findById("rkcc-test.demo-ext").orElseThrow();
        assertEquals("1.1.0", current.activeVersion());
        assertEquals(List.of("1.0.0", "1.1.0"), current.installedVersions());
        assertTrue(h.snippetRegistry().searchSnippets("java", "demoOne").isEmpty());
        assertFalse(h.snippetRegistry().searchSnippets("java", "demoTwo").isEmpty());

        // 4. Active version switch back to 1.0.0
        InstalledExtension switched = h.lifecycle().switchActiveVersion("rkcc-test.demo-ext", "1.0.0");
        assertEquals("1.0.0", switched.activeVersion());
        assertFalse(h.snippetRegistry().searchSnippets("java", "demoOne").isEmpty());
        assertTrue(h.snippetRegistry().searchSnippets("java", "demoTwo").isEmpty());

        // 5. Disable preserves files on disk but removes active contributions cleanly
        InstalledExtension disabled = h.lifecycle().disableExtension("rkcc-test.demo-ext");
        assertFalse(disabled.enabled());
        assertEquals(InstalledExtensionStatus.ContributionActivationStatus.DISABLED, disabled.activationStatus());
        assertTrue(h.snippetRegistry().searchSnippets("java", "demoOne").isEmpty());
        assertTrue(Files.isRegularFile(h.paths().installedExtensionVersionDir("rkcc-test.demo-ext", "1.0.0").resolve("package.json")));

        // 6. Enable restores contributions cleanly
        InstalledExtension enabled = h.lifecycle().enableExtension("rkcc-test.demo-ext");
        assertTrue(enabled.enabled());
        assertFalse(h.snippetRegistry().searchSnippets("java", "demoOne").isEmpty());

        // 7. Reinstall / explicit downgrade allowed with confirm flag
        ExtensionInstallationResult reinstall = h.installer().installFromVsixBlocking(vsix100, true, () -> false);
        assertTrue(reinstall.success(), reinstall.failureReason());

        // 8. Uninstall cleans directory and registry
        h.lifecycle().uninstallExtension("rkcc-test.demo-ext");
        assertTrue(h.registry().findById("rkcc-test.demo-ext").isEmpty());
        assertFalse(Files.exists(h.paths().installedExtensionRoot("rkcc-test.demo-ext")));
        assertTrue(h.snippetRegistry().searchSnippets("java", "demoOne").isEmpty());

        // 9. Local VS Code directory read-only import leaves source completely untouched
        Path sourceDir = tempDir.resolve("vscode-source/rkcc-test.local-copy-0.9.0");
        Files.createDirectories(sourceDir.resolve("snippets"));
        Path srcPkg = sourceDir.resolve("package.json");
        String manifestJson = """
            {
              "name": "local-copy",
              "displayName": "Local Copy Ext",
              "publisher": "rkcc-test",
              "version": "0.9.0",
              "contributes": {
                "snippets": [{"language": "java", "path": "./snippets/custom.json"}]
              }
            }
            """;
        Files.writeString(srcPkg, manifestJson);
        Files.writeString(sourceDir.resolve("snippets/custom.json"), """
            {"Local Snip":{"prefix":"locsnip","body":"// local $1"}}
            """);
        var beforeTime = Files.getLastModifiedTime(srcPkg);

        ExtensionInstallationResult localRes = h.installer().importFromLocalDirectoryBlocking(sourceDir, false, () -> false);
        assertTrue(localRes.success(), localRes.failureReason());
        assertEquals(beforeTime, Files.getLastModifiedTime(srcPkg));
        assertTrue(Files.exists(srcPkg));
        Path copiedDest = h.paths().installedExtensionVersionDir("rkcc-test.local-copy", "0.9.0");
        assertNotEquals(sourceDir.toAbsolutePath().normalize(), copiedDest.toAbsolutePath().normalize());
        assertTrue(Files.isRegularFile(copiedDest.resolve("snippets/custom.json")));
    }

    @Test
    void handlesCancellationAbandonedTransactionsBrokenStartupAndTransactionRollback() throws Exception {
        Harness h = Harness.create(tempDir.resolve("tx-storage"));

        // Seed v1.0.0 so we can verify rollback preserves existing installation
        Path validVsix = createSnippetVsix(tempDir.resolve("rollback-1.0.0.vsix"), "1.0.0", "keepPrefix", "int keep = 1;");
        assertTrue(h.installer().installFromVsixBlocking(validVsix, false, () -> false).success());

        // 1. Cancellation during staging cleans temp staging and leaves registry intact
        Path slowVsix = createSnippetVsix(tempDir.resolve("cancel-1.1.0.vsix"), "1.1.0", "cancelPrefix", "int c = 0;");
        ExtensionInstallationResult cancelled = h.installer().installFromVsixBlocking(slowVsix, false, () -> true);
        assertFalse(cancelled.success());
        assertTrue(cancelled.cancelled());
        assertTrue(h.registry().findById("rkcc-test.demo-ext").isPresent());
        assertEquals("1.0.0", h.registry().findById("rkcc-test.demo-ext").orElseThrow().activeVersion());

        // 2. Corrupted VSIX upgrade rolls back cleanly leaving 1.0.0 functional
        Path badVsix = tempDir.resolve("bad-upgrade.vsix");
        try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(badVsix))) {
            zos.putNextEntry(new ZipEntry("extension/package.json"));
            zos.write("{ invalid json".getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
        }
        ExtensionInstallationResult failedUpgrade = h.installer().installFromVsixBlocking(badVsix, true, () -> false);
        assertFalse(failedUpgrade.success());
        assertEquals("1.0.0", h.registry().findById("rkcc-test.demo-ext").orElseThrow().activeVersion());

        // 3. Abandoned temp folders swept on startup + missing package folder on disk marks disabled/failed
        h.paths().ensureDirectoriesExist();
        Path leftoverStage = Files.createDirectories(h.paths().tempDirectory().resolve("stage-abandoned-123"));
        Files.writeString(leftoverStage.resolve("junk.txt"), "stale");
        Path leftoverBackup = Files.createDirectories(h.paths().tempDirectory().resolve("backup-abandoned-456"));
        Files.writeString(leftoverBackup.resolve("old.txt"), "stale");

        // Delete package.json inside installed extension to simulate external corruption before restart
        Files.deleteIfExists(h.paths().installedExtensionVersionDir("rkcc-test.demo-ext", "1.0.0").resolve("package.json"));

        Harness restarted = Harness.create(h.paths().rootDirectory());
        List<String> startupWarnings = restarted.lifecycle().restoreOnStartup(ThemeManager.DEFAULT_THEME_ID);
        assertFalse(Files.exists(leftoverStage), "Abandoned staging folder should be swept on startup");
        assertFalse(Files.exists(leftoverBackup), "Abandoned backup folder should be swept on startup");
        assertFalse(startupWarnings.isEmpty());
        InstalledExtension broken = restarted.registry().findById("rkcc-test.demo-ext").orElseThrow();
        assertFalse(broken.enabled());
        assertEquals(InstalledExtensionStatus.ContributionActivationStatus.FAILED, broken.activationStatus());

        // 4. Operation lock serialization blocks concurrent second transaction while first runs
        CountDownLatch insideLock = new CountDownLatch(1);
        CountDownLatch releaseLock = new CountDownLatch(1);
        ExecutorService exec = Executors.newSingleThreadExecutor();
        try {
            Future<String> holder = exec.submit(() -> h.txManager().executeSerialized(() -> {
                insideLock.countDown();
                try {
                    releaseLock.await(5, TimeUnit.SECONDS);
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                }
                return "done";
            }));
            assertTrue(insideLock.await(5, TimeUnit.SECONDS));
            ExtensionOperationException busyEx = assertThrows(
                ExtensionOperationException.class,
                () -> h.txManager().executeSerialized(() -> "second")
            );
            assertEquals(ExtensionOperationException.Reason.CONCURRENT_OPERATION, busyEx.reason());
            releaseLock.countDown();
            assertEquals("done", holder.get(5, TimeUnit.SECONDS));
        } finally {
            exec.shutdownNow();
        }
    }

    @Test
    void analyzesDependenciesExtensionPacksMissingAndCircularDependencies() {
        ExtensionCompatibilityAnalyzer analyzer = new ExtensionCompatibilityAnalyzer();
        ExtensionDependencyResolver resolver = new ExtensionDependencyResolver();
        ExtensionManifest manifestA = analyzer.parsePackageManifestJson("""
            {
              "name": "alpha",
              "displayName": "Alpha",
              "publisher": "rkcc",
              "version": "1.0.0",
              "extensionDependencies": ["rkcc.beta", "rkcc.missing"],
              "extensionPack": ["rkcc.pack-child"]
            }
            """, "alpha");
        Map<String, List<String>> installedGraph = Map.of(
            "rkcc.alpha", List.of("rkcc.beta"),
            "rkcc.beta", List.of("rkcc.alpha")
        );

        var report = resolver.analyze(manifestA, java.util.Set.of("rkcc.beta"), installedGraph);
        assertTrue(report.isExtensionPack());
        assertEquals(List.of("rkcc.beta", "rkcc.missing"), report.requiredDependencies());
        assertEquals(List.of("rkcc.missing"), report.missingDependencies());
        assertEquals(List.of("rkcc.pack-child"), report.packMembers());
        assertTrue(report.missingPackMembers().contains("rkcc.pack-child"));
        assertFalse(report.circularCycles().isEmpty());
    }

    private static Path createSnippetVsix(Path target, String version, String prefix, String body) throws IOException {
        try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(target))) {
            zos.putNextEntry(new ZipEntry("extension/package.json"));
            zos.write("""
                {
                  "name": "demo-ext",
                  "displayName": "RKCC Demo Extension",
                  "publisher": "rkcc-test",
                  "version": "%s",
                  "contributes": {
                    "snippets": [{"language": "java", "path": "./snippets/demo.json"}]
                  }
                }
                """.formatted(version).getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();

            zos.putNextEntry(new ZipEntry("extension/snippets/demo.json"));
            zos.write("""
                {
                  "Demo Snippet": {
                    "prefix": "%s",
                    "body": ["%s"],
                    "description": "Demo snippet v%s"
                  }
                }
                """.formatted(prefix, body, version).getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
        }
        return target;
    }
}
