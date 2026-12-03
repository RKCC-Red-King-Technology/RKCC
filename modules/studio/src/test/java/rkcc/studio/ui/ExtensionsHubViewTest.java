package rkcc.studio.ui;

import javafx.application.Platform;
import javafx.scene.Scene;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import rkcc.studio.extensions.ExtensionCatalogService;
import rkcc.studio.extensions.ExtensionDiscoveryService;
import rkcc.studio.extensions.ExtensionEntry;
import rkcc.studio.extensions.ExtensionSearchService;
import rkcc.studio.extensions.ExtensionStoragePaths;
import rkcc.studio.services.NotificationService;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * UI integration verification for ExtensionsHubView: honest empty state, synthetic inventory
 * import, search, compatibility filtering, sorting, VSIX inspection, and persisted reload.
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

                // Installed inside RKCC Studio must remain 0 honestly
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
}
