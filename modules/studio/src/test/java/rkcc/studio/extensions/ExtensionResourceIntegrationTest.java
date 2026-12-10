package rkcc.studio.extensions;

import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.layout.StackPane;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import rkcc.studio.commands.CommandRegistry;
import rkcc.studio.editor.DocumentModel;
import rkcc.studio.editor.LineEnding;
import rkcc.studio.language.CodeSnippet;
import rkcc.studio.language.HighlightingService;
import rkcc.studio.language.LanguageDefinition;
import rkcc.studio.language.LanguageDetector;
import rkcc.studio.language.LanguageRegistry;
import rkcc.studio.language.SnippetRegistry;
import rkcc.studio.settings.EditorPreferences;
import rkcc.studio.ui.editor.RichTextEditorSurface;
import rkcc.studio.ui.theme.ThemeManager;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies real declarative integration for VS Code Color Themes, Snippets, Language
 * Configurations, and TextMate Grammar metadata/storage including deactivation and fallback.
 */
class ExtensionResourceIntegrationTest {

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
    void activatesThemeRejectsUnsafeCssTokensAndRevertsToMidnightVioletOnDisableOrUninstall() throws Exception {
        ExtensionStoragePaths paths = new ExtensionStoragePaths(tempDir.resolve("theme-storage"));
        ExtensionDiscoveryService discovery = new ExtensionDiscoveryService(paths);

        Path themeVsix = tempDir.resolve("rkcc-aurora-theme.vsix");
        try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(themeVsix))) {
            writeEntry(zos, "extension/package.json", """
                {
                  "name": "aurora-theme",
                  "displayName": "Aurora Twilight Theme",
                  "publisher": "rkcc-themes",
                  "version": "1.0.0",
                  "contributes": {
                    "themes": [
                      {"id": "aurora-dark", "label": "Aurora Twilight", "uiTheme": "vs-dark", "path": "./themes/aurora.json"}
                    ]
                  }
                }
                """);
            writeEntry(zos, "extension/themes/aurora.json", """
                {
                  // JSONC comment & trailing comma supported
                  "name": "Aurora Twilight",
                  "type": "dark",
                  "colors": {
                    "editor.background": "#121728",
                    "editor.foreground": "#E6EDF3",
                    "sideBar.background": "#0E1322",
                    "focusBorder": "#7C3AED",
                    "evil.injection": "red; -fx-opacity: 0",
                  },
                  "tokenColors": [
                    {
                      "scope": "keyword",
                      "settings": {"foreground": "#FF79C6"}
                    }
                  ],
                }
                """);
        }

        var result = discovery.installVsixAsync(themeVsix, false).get(15, TimeUnit.SECONDS);
        assertTrue(result.success(), result.failureReason());
        assertEquals(1, result.installedExtension().resourceCounts().themes());

        ThemeManager tm = discovery.themeManager();
        var importedThemeOpt = tm.availableThemes().stream()
            .filter(opt -> !opt.builtIn() && "rkcc-themes.aurora-theme".equals(opt.extensionId()))
            .findFirst();
        assertTrue(importedThemeOpt.isPresent(), "Imported theme should register in ThemeManager");
        var importedTheme = importedThemeOpt.get();
        assertNotNull(importedTheme.overrideCssPath());
        assertTrue(Files.isRegularFile(importedTheme.overrideCssPath()));

        String generatedCss = Files.readString(importedTheme.overrideCssPath());
        assertTrue(generatedCss.contains("-rkcc-bg-editor: #121728;"));
        assertFalse(generatedCss.contains("-fx-opacity"), "Unsafe non-hex CSS values must never be written");

        // Apply imported theme on JavaFX Scene and verify fallback when disabled
        CompletableFuture<Void> fxDone = new CompletableFuture<>();
        Platform.runLater(() -> {
            try {
                Scene scene = new Scene(new StackPane(), 640, 480);
                tm.attachScene(scene);
                assertTrue(tm.setActiveThemeId(importedTheme.themeId()));
                assertEquals(importedTheme.themeId(), tm.activeThemeId());
                assertEquals(2, scene.getStylesheets().size());

                discovery.lifecycleService().disableExtension("rkcc-themes.aurora-theme");
                assertEquals(ThemeManager.DEFAULT_THEME_ID, tm.activeThemeId());
                assertEquals(1, scene.getStylesheets().size());
                fxDone.complete(null);
            } catch (Throwable ex) {
                fxDone.completeExceptionally(ex);
            }
        });
        fxDone.get(15, TimeUnit.SECONDS);
    }

    @Test
    void integratesSnippetsLanguagesOpenEditorRefreshAndGrammarStorage() throws Exception {
        ExtensionStoragePaths paths = new ExtensionStoragePaths(tempDir.resolve("res-storage"));
        ThemeManager themes = new ThemeManager();
        SnippetRegistry snippets = new SnippetRegistry();
        LanguageRegistry languageRegistry = new LanguageRegistry();
        ExtensionDiscoveryService discovery = new ExtensionDiscoveryService(paths, themes, snippets, languageRegistry);
        LanguageDetector detector = new LanguageDetector(languageRegistry);

        Path bundleVsix = tempDir.resolve("rkcc-dotenv-bundle.vsix");
        try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(bundleVsix))) {
            writeEntry(zos, "extension/package.json", """
                {
                  "name": "dotenv-pack",
                  "displayName": "DotEnv & Custom Bundle",
                  "publisher": "rkcc-lang",
                  "version": "1.2.0",
                  "contributes": {
                    "languages": [
                      {
                        "id": "rkcccfg",
                        "aliases": ["RKCC Config", "rkcccfg"],
                        "extensions": [".rkcccfg"],
                        "filenames": ["rkcc.config"],
                        "configuration": "./language-configuration.json"
                      }
                    ],
                    "snippets": [
                      {"language": "rkcccfg", "path": "./snippets/dotenv.json"}
                    ],
                    "grammars": [
                      {"language": "rkcccfg", "scopeName": "source.rkcccfg", "path": "./syntaxes/dotenv.tmLanguage.json"}
                    ]
                  }
                }
                """);
            writeEntry(zos, "extension/language-configuration.json", """
                {
                  "comments": {
                    "lineComment": "#"
                  },
                  "brackets": [
                    ["{", "}"],
                    ["[", "]"]
                  ],
                  "autoClosingPairs": [
                    {"open": "\\"", "close": "\\""}
                  ]
                }
                """);
            writeEntry(zos, "extension/snippets/dotenv.json", """
                {
                  "Database URL": {
                    "prefix": ["dburl", "db"],
                    "body": [
                      "# Env exported from $TM_FILENAME",
                      "DATABASE_URL=postgres://${1:user}:pass@localhost:5432/${2:db}$0"
                    ],
                    "description": "Postgres connection template"
                  }
                }
                """);
            writeEntry(zos, "extension/syntaxes/dotenv.tmLanguage.json", """
                {
                  "name": "DotEnv",
                  "scopeName": "source.env",
                  "patterns": [
                    {"name": "comment.line.number-sign.env", "match": "^#.*$"},
                    {"name": "keyword.other.env", "match": "^[A-Z0-9_]+="}
                  ]
                }
                """);
        }

        // Open .rkcccfg file before extension install -> defaults to Plain Text
        Path cfgFile = tempDir.resolve("app.rkcccfg");
        Files.writeString(cfgFile, "PORT=8080\n");
        DocumentModel envDoc = new DocumentModel(cfgFile, "app.rkcccfg", "PORT=8080\n", LineEnding.LF);
        assertEquals(LanguageRegistry.PLAIN_TEXT_ID, envDoc.resolveLanguage(detector).id());

        CompletableFuture<RichTextEditorSurface> surfaceFuture = new CompletableFuture<>();
        Platform.runLater(() -> {
            RichTextEditorSurface surface = new RichTextEditorSurface(
                envDoc,
                new EditorPreferences(),
                new CommandRegistry(),
                detector,
                new HighlightingService(),
                snippets,
                null,
                null
            );
            surfaceFuture.complete(surface);
        });
        RichTextEditorSurface surface = surfaceFuture.get(15, TimeUnit.SECONDS);
        assertEquals(LanguageRegistry.PLAIN_TEXT_ID, surface.activeLanguage().id());

        // Install bundle -> Language, Snippets, and Grammar metadata integrate live
        ExtensionInstallationResult res = discovery.installVsixAsync(bundleVsix, false).get(15, TimeUnit.SECONDS);
        assertTrue(res.success(), res.failureReason());
        var counts = res.installedExtension().resourceCounts();
        assertEquals(1, counts.languages());
        assertEquals(2, counts.snippets());
        assertEquals(1, counts.grammars());

        // Live language detection updates open editor tab
        LanguageDefinition cfgLang = languageRegistry.findById("rkcccfg").orElseThrow();
        assertEquals("#", cfgLang.commentConfiguration().lineCommentPrefix());
        CompletableFuture<Void> refreshDone = new CompletableFuture<>();
        Platform.runLater(() -> {
            surface.refreshLanguageDetection();
            refreshDone.complete(null);
        });
        refreshDone.get(10, TimeUnit.SECONDS);
        assertEquals("rkcccfg", surface.activeLanguage().id());

        // Multi-prefix snippets + safe placeholder sanitization
        List<CodeSnippet> found = snippets.searchSnippets("rkcccfg", "dburl");
        assertEquals(1, found.size());
        var expanded = snippets.expand(found.get(0), "");
        assertFalse(expanded.text().contains("$TM_FILENAME"));
        assertTrue(expanded.text().contains("DATABASE_URL=postgres://user:pass@localhost:5432/db"));

        // TextMate grammar stored cleanly & transparently reports executionSupported == false
        var grammars = discovery.activationService().grammarsFor("rkcc-lang.dotenv-pack");
        assertEquals(1, grammars.size());
        assertFalse(grammars.get(0).executionSupported());
        assertEquals(2, grammars.get(0).patternCount());
        assertTrue(Files.isRegularFile(grammars.get(0).storedResourcePath()));

        // Uninstall cleanly reverts language detection back to Plain Text and removes snippets
        discovery.lifecycleService().uninstallExtension("rkcc-lang.dotenv-pack");
        assertTrue(languageRegistry.findById("rkcccfg").isEmpty());
        assertTrue(snippets.searchSnippets("rkcccfg", "dburl").isEmpty());
        CompletableFuture<Void> revertDone = new CompletableFuture<>();
        Platform.runLater(() -> {
            surface.refreshLanguageDetection();
            revertDone.complete(null);
        });
        revertDone.get(10, TimeUnit.SECONDS);
        assertEquals(LanguageRegistry.PLAIN_TEXT_ID, surface.activeLanguage().id());
    }

    private static void writeEntry(ZipOutputStream zos, String name, String content) throws IOException {
        zos.putNextEntry(new ZipEntry(name));
        zos.write(content.getBytes(StandardCharsets.UTF_8));
        zos.closeEntry();
    }
}
