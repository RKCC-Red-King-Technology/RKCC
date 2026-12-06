package rkcc.studio.ui;

import javafx.application.Platform;
import javafx.scene.Scene;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import rkcc.studio.extensions.ExtensionCatalogService;
import rkcc.studio.extensions.ExtensionDiscoveryService;
import rkcc.studio.extensions.ExtensionEntry;
import rkcc.studio.extensions.ExtensionInstallationPlan;
import rkcc.studio.extensions.ExtensionSearchService;
import rkcc.studio.extensions.ExtensionStoragePaths;
import rkcc.studio.services.NotificationService;
import rkcc.studio.settings.EditorPreferences;
import rkcc.studio.ui.theme.ThemeManager;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * UI integration verification for ExtensionsHubView & SettingsView: search, compatibility filters,
 * sorting, VSIX inspection, install preview plan, enable/disable/uninstall lifecycle, and live
 * ThemeManager dropdown sync.
 */
class ExtensionsHubViewTest {

    private static final AtomicBoolean TOOLKIT_STARTED = new AtomicBoolean(false);

    @TempDir
    Path tempDir;

    @BeforeAll
    static void initJavaFx() throws Exception {
        if (TOOLKIT_STARTED.compareAndSet(false, true)) {
            CompletableFuture<Void> ready = new CompletableFuture<>();
            try {
                Platform.startup(() -> ready.complete(null));
            } catch (IllegalStateException alreadyRunning) {
                ready.complete(null);
            }
            ready.get(10, TimeUnit.SECONDS);
        }
    }

    @Test
    void exercisesExtensionsHubSearchFilterSortImportVsixAndPersistence() throws Exception {
        Path storageRoot = tempDir.resolve("hub-storage");
        ExtensionDiscoveryService discovery = new ExtensionDiscoveryService(new ExtensionStoragePaths(storageRoot));
        ExtensionCatalogService catalog = new ExtensionCatalogService(discovery);
        NotificationService notifications = new NotificationService();
        Path syntheticInventory = Path.of("src", "test", "resources", "extensions", "synthetic-inventory-v1.json");

        Path validVsix = tempDir.resolve("valid-theme.vsix");
        try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(validVsix))) {
            zos.putNextEntry(new ZipEntry("extension/package.json"));
            zos.write("""
                {
                  "name": "rkcc-theme",
                  "displayName": "RKCC Test Theme VSIX",
                  "publisher": "rkcc-fixture",
                  "version": "1.0.0",
                  "contributes": {
                    "themes": [{"label": "RKCC Test Theme", "uiTheme": "vs-dark", "path": "./theme.json"}]
                  }
                }
                """.getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();

            zos.putNextEntry(new ZipEntry("extension/theme.json"));
            zos.write("""
                {
                  "name": "RKCC Test Theme",
                  "type": "dark",
                  "colors": {
                    "editor.background": "#1B1530",
                    "editor.foreground": "#E9E4FF"
                  }
                }
                """.getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
        }

        CompletableFuture<Void> done = new CompletableFuture<>();
        Platform.runLater(() -> {
            try {
                ExtensionsHubView hub = new ExtensionsHubView(catalog, notifications);
                new Scene(hub, 1100, 720);

                // Initial honest empty state
                assertEquals(0, hub.displayedExtensions().size());

                // Import synthetic fixture JSON inventory
                hub.importInventoryPath(syntheticInventory);
                assertEquals(5, hub.displayedExtensions().size());

                // Filter checks
                hub.setFilter(ExtensionSearchService.Filter.SNIPPETS);
                assertEquals(1, hub.displayedExtensions().size());
                assertEquals("rkcc-fixture.rkcc-snippets", hub.displayedExtensions().get(0).extensionId());

                hub.setFilter(ExtensionSearchService.Filter.REQUIRES_HOST);
                assertEquals(2, hub.displayedExtensions().size());

                hub.setFilter(ExtensionSearchService.Filter.INVALID);
                assertEquals(1, hub.displayedExtensions().size());

                // Clear filters & search by publisher / name
                hub.clearFilters();
                assertEquals(5, hub.displayedExtensions().size());

                hub.setSearchQuery("Midnight");
                assertEquals(1, hub.displayedExtensions().size());

                hub.setSearchQuery("");
                hub.setSortOrder(ExtensionSearchService.SortOrder.VERSION);
                assertEquals("2.1.0", hub.displayedExtensions().get(0).version());

                // Installed inside RKCC Studio must remain 0 honestly prior to install
                hub.selectCategory(ExtensionEntry.Status.INSTALLED);
                assertEquals(0, hub.displayedExtensions().size());

                // Inspect local VSIX fixture safely
                hub.inspectVsixPath(validVsix);

                // Verify persistence across new service/hub instance
                ExtensionDiscoveryService reloaded = new ExtensionDiscoveryService(new ExtensionStoragePaths(storageRoot));
                assertTrue(reloaded.restorePersistedInventoryIfPresent());
                ExtensionsHubView restoredHub = new ExtensionsHubView(new ExtensionCatalogService(reloaded), notifications);
                assertEquals(5, restoredHub.displayedExtensions().size());

                done.complete(null);
            } catch (Throwable ex) {
                done.completeExceptionally(ex);
            }
        });
        done.get(15, TimeUnit.SECONDS);
    }

    @Test
    void exercisesMilestone06VsixInstallLifecycleSectionsAndSettingsThemeSync() throws Exception {
        Path storageRoot = tempDir.resolve("hub-m06-storage");
        ExtensionDiscoveryService discovery = new ExtensionDiscoveryService(new ExtensionStoragePaths(storageRoot));
        ExtensionCatalogService catalog = new ExtensionCatalogService(discovery);
        NotificationService notifications = new NotificationService();
        EditorPreferences prefs = new EditorPreferences();

        Path themeVsix = tempDir.resolve("violet-flare.vsix");
        try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(themeVsix))) {
            zos.putNextEntry(new ZipEntry("extension/package.json"));
            zos.write("""
                {
                  "name": "violet-flare",
                  "displayName": "Violet Flare Theme",
                  "publisher": "rkcc-ui",
                  "version": "1.0.0",
                  "contributes": {
                    "themes": [{"id": "violet-flare-theme", "label": "Violet Flare", "uiTheme": "vs-dark", "path": "./themes/violet.json"}]
                  }
                }
                """.getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();

            zos.putNextEntry(new ZipEntry("extension/themes/violet.json"));
            zos.write("""
                {
                  "name": "Violet Flare",
                  "type": "dark",
                  "colors": {
                    "editor.background": "#161129",
                    "editor.foreground": "#EDE9FE"
                  }
                }
                """.getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
        }

        // Verify installation plan summary before install
        ExtensionInstallationPlan plan = discovery.installationService().prepareVsixInstallPlan(themeVsix);
        assertEquals(ExtensionInstallationPlan.OperationKind.INSTALL_VSIX, plan.operationKind());
        assertFalse(plan.supportedContributionsSummary().isEmpty());

        CompletableFuture<ExtensionsHubView> uiCreated = new CompletableFuture<>();
        Platform.runLater(() -> {
            ExtensionsHubView hub = new ExtensionsHubView(catalog, notifications, prefs);
            SettingsView settings = new SettingsView(prefs, discovery.themeManager());
            new Scene(hub, 1280, 760);
            settings.refreshThemeChoices();
            assertEquals(1, discovery.themeManager().availableThemes().size());
            uiCreated.complete(hub);
        });
        ExtensionsHubView hub = uiCreated.get(15, TimeUnit.SECONDS);

        var installRes = hub.installVsixDirect(themeVsix, false).get(15, TimeUnit.SECONDS);
        assertTrue(installRes.success(), installRes.failureReason());

        CompletableFuture<Void> lifecycleChecked = new CompletableFuture<>();
        Platform.runLater(() -> {
            try {
                hub.selectSection(ExtensionsHubView.HubSection.INSTALLED);
                assertEquals(1, hub.displayedExtensions().size());

                hub.selectSection(ExtensionsHubView.HubSection.ENABLED);
                assertEquals(1, hub.displayedExtensions().size());

                // Imported theme registered alongside built-in Midnight Violet
                assertEquals(2, discovery.themeManager().availableThemes().size());
                String importedId = discovery.themeManager().availableThemes().get(1).themeId();
                prefs.setSelectedThemeId(importedId);
                discovery.themeManager().setActiveThemeId(importedId);
                assertEquals(importedId, discovery.themeManager().activeThemeId());

                // Disable -> Disabled tab contains it, Enabled empty, theme reverted to default
                hub.disableExtensionDirect("rkcc-ui.violet-flare");
                hub.selectSection(ExtensionsHubView.HubSection.DISABLED);
                assertEquals(1, hub.displayedExtensions().size());
                hub.selectSection(ExtensionsHubView.HubSection.ENABLED);
                assertEquals(0, hub.displayedExtensions().size());
                assertEquals(ThemeManager.DEFAULT_THEME_ID, discovery.themeManager().activeThemeId());

                // Enable again
                hub.enableExtensionDirect("rkcc-ui.violet-flare");
                hub.selectSection(ExtensionsHubView.HubSection.ENABLED);
                assertEquals(1, hub.displayedExtensions().size());

                // Uninstall cleans UI list and storage
                hub.uninstallExtensionDirect("rkcc-ui.violet-flare");
                hub.selectSection(ExtensionsHubView.HubSection.INSTALLED);
                assertEquals(0, hub.displayedExtensions().size());
                assertEquals(1, discovery.themeManager().availableThemes().size());

                lifecycleChecked.complete(null);
            } catch (Throwable ex) {
                lifecycleChecked.completeExceptionally(ex);
            }
        });
        lifecycleChecked.get(15, TimeUnit.SECONDS);
    }
}
