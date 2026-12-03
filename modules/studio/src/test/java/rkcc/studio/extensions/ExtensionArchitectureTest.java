package rkcc.studio.extensions;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Automated tests for manifest parsing, compatibility analysis, inventory persistence,
 * search/filtering/sorting, process error handling, missing Python fallback, and Python-Java
 * capture integration.
 */
class ExtensionArchitectureTest {

    @TempDir
    Path tempDir;

    @Test
    void parsesAndValidatesManifestFieldsAndCompatibilityStates() {
        ExtensionCompatibilityAnalyzer analyzer = new ExtensionCompatibilityAnalyzer();

        ExtensionManifest validTheme = analyzer.parsePackageManifestJson("""
            {
              "name": "DarkViolet",
              "displayName": "Dark Violet Theme",
              "publisher": "RKCCDev",
              "version": "1.0.0",
              "license": "MIT",
              "repository": {"type": "git", "url": "git+https://example.invalid/theme.git"},
              "contributes": {
                "themes": [{"label": "Dark Violet", "uiTheme": "vs-dark", "path": "./theme.json"}]
              }
            }
            """, "fallback");

        assertTrue(validTheme.manifestValid());
        assertEquals("rkccdev.darkviolet", validTheme.extensionId());
        assertEquals("https://example.invalid/theme", validTheme.repositoryUrl());
        var themeCompat = analyzer.analyze(validTheme);
        assertEquals(ExtensionStatus.CompatibilityState.IMPORT_CANDIDATE, themeCompat.state());
        assertEquals(ExtensionStatus.CompatibilityCategory.THEME_CANDIDATE, themeCompat.primaryCategory());

        ExtensionManifest invalidJson = analyzer.parsePackageManifestJson("{ bad json", "broken");
        assertFalse(invalidJson.manifestValid());
        assertEquals(ExtensionStatus.CompatibilityState.INVALID, analyzer.analyze(invalidJson).state());

        ExtensionManifest missingRequired = analyzer.parsePackageManifestJson("{\"name\":\"only\"}", "only");
        assertFalse(missingRequired.manifestValid());
        assertTrue(missingRequired.validationErrors().stream().anyMatch(e -> e.contains("publisher")));
        assertTrue(missingRequired.validationErrors().stream().anyMatch(e -> e.contains("version")));
    }

    @Test
    void persistsAndReloadsInventoryWithDuplicatesAndSearchFilters() throws IOException {
        Path syntheticFixture = Path.of("src", "test", "resources", "extensions", "synthetic-inventory-v1.json");
        ExtensionInventoryRepository repo = new ExtensionInventoryRepository();
        ExtensionInventory loaded = repo.load(syntheticFixture);

        assertEquals("1.0.0", loaded.schemaVersion());
        assertEquals(5, loaded.extensions().size());

        Path persisted = tempDir.resolve("storage").resolve("inventories").resolve("saved.json");
        repo.save(persisted, loaded);
        ExtensionInventory reloaded = repo.load(persisted);
        assertEquals(loaded.extensions().size(), reloaded.extensions().size());

        ExtensionSearchService search = new ExtensionSearchService();
        assertEquals(1, search.query(reloaded.extensions(), "Midnight", ExtensionSearchService.Filter.ICON_THEMES, null, ExtensionSearchService.SortOrder.NAME).size());
        assertEquals(1, search.query(reloaded.extensions(), "", ExtensionSearchService.Filter.SNIPPETS, null, ExtensionSearchService.SortOrder.NAME).size());
        assertEquals(2, search.query(reloaded.extensions(), "", ExtensionSearchService.Filter.REQUIRES_HOST, null, ExtensionSearchService.SortOrder.COMPATIBILITY).size());
        assertEquals(1, search.query(reloaded.extensions(), "", ExtensionSearchService.Filter.INVALID, null, ExtensionSearchService.SortOrder.PUBLISHER).size());

        Path badInventory = tempDir.resolve("bad.json");
        Files.writeString(badInventory, "{ invalid", StandardCharsets.UTF_8);
        assertThrows(IOException.class, () -> repo.load(badInventory));
    }

    @Test
    void executesPythonJavaDiscoveryPipelineAndHandlesMissingPythonFallbackAndErrors() throws Exception {
        Path extRoot = tempDir.resolve("synthetic-ext");
        Path pkgOne = extRoot.resolve("synth.alpha-1.0.0");
        Files.createDirectories(pkgOne);
        Files.writeString(pkgOne.resolve("package.json"), """
            {
              "name": "alpha",
              "publisher": "synth",
              "version": "1.0.0",
              "description": "Synthetic snippet pack",
              "contributes": {
                "snippets": [{"language": "java", "path": "./snippets.json"}]
              }
            }
            """);
        Path pkgDup = extRoot.resolve("synth.alpha-1.1.0");
        Files.createDirectories(pkgDup);
        Files.writeString(pkgDup.resolve("package.json"), """
            {
              "name": "alpha",
              "publisher": "synth",
              "version": "1.1.0",
              "main": "./extension.js",
              "activationEvents": ["onLanguage:java"]
            }
            """);

        ExtensionStoragePaths storage = new ExtensionStoragePaths(tempDir.resolve("rkcc-ext-storage"));
        ExtensionDiscoveryService service = new ExtensionDiscoveryService(storage);
        var result = service.discoverFromDirectoryAsync(extRoot).get();

        assertTrue(result.success(), "Expected discovery success, stderr=" + result.stderrLog());
        assertEquals(2, result.inventory().extensions().size());
        assertTrue(result.inventory().extensions().stream().allMatch(ExtensionDescriptor::duplicateVersion));
        assertTrue(Files.isRegularFile(storage.defaultInventoryFile()));

        // Reload persisted inventory into fresh instance
        ExtensionDiscoveryService reloadedService = new ExtensionDiscoveryService(storage);
        assertTrue(reloadedService.restorePersistedInventoryIfPresent());
        assertEquals(2, reloadedService.registry().allExtensions().size());

        // Missing Python fallback behavior
        ExtensionCaptureService noPythonCapture = new ExtensionCaptureService(
            new ExtensionStoragePaths(tempDir.resolve("fallback-storage")),
            new ExtensionInventoryRepository(),
            new PythonEnvironmentDetector(List.of()),
            new ExtensionCompatibilityAnalyzer()
        );
        var fallbackResult = noPythonCapture.executeCaptureBlocking(
            new ExtensionCaptureService.CaptureRequest("dir", List.of(extRoot), null, Duration.ofSeconds(10)));
        assertTrue(fallbackResult.success());
        assertTrue(fallbackResult.usedFallback());
        assertEquals(2, fallbackResult.inventory().extensions().size());

        // Process execution failure handling (non-existent executable)
        var failResult = noPythonCapture.runCommandForTesting(
            List.of("nonexistent-rkcc-command-binary-999"),
            Duration.ofSeconds(5),
            tempDir.resolve("never.json")
        );
        assertFalse(failResult.success());
        assertFalse(failResult.statusMessage().isBlank());
    }
}
