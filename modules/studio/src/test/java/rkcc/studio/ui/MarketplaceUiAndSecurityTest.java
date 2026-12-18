package rkcc.studio.ui;

import com.sun.net.httpserver.HttpServer;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.ListView;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SplitPane;
import javafx.scene.image.Image;
import javafx.scene.layout.VBox;
import javafx.scene.text.Text;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import rkcc.studio.extensions.ExtensionCatalogService;
import rkcc.studio.extensions.ExtensionDiscoveryService;
import rkcc.studio.extensions.ExtensionStoragePaths;
import rkcc.studio.marketplace.MarketplaceCacheRepository;
import rkcc.studio.marketplace.MarketplaceHttpClient;
import rkcc.studio.marketplace.MarketplaceService;
import rkcc.studio.marketplace.OpenVsxClient;
import rkcc.studio.marketplace.VsixDownloadService;
import rkcc.studio.services.NotificationService;
import rkcc.studio.settings.EditorPreferences;
import rkcc.studio.ui.extensions.MarketplaceIconLoader;
import rkcc.studio.ui.extensions.MarketplaceMarkdownRenderer;
import rkcc.studio.ui.theme.ThemeManager;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.imageio.ImageIO;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MarketplaceUiAndSecurityTest {

    private static final AtomicBoolean TOOLKIT_STARTED = new AtomicBoolean(false);
    private HttpServer server;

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

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void markdownRendererSanitizesUntrustedHtmlAndDangerousLinks() {
        runOnFxAndWait(() -> {
            String untrusted = """
                # Heading One
                <script>alert('xss')</script>
                Safe [HTTPS Docs](https://open-vsx.org/about)
                Unsafe [Evil JS](javascript:alert(1)) and [Local File](file:///C:/Windows/win.ini) and [Data](data:text/html,hi)

                ```java
                System.out.println("ok");
                ```

                | Name | Role |
                | --- | --- |
                | Extension | Declarative |
                """;

            List<String> clickedUrls = new ArrayList<>();
            VBox rendered = MarketplaceMarkdownRenderer.render(untrusted, "Empty", null, clickedUrls::add);

            List<Hyperlink> links = collectNodes(rendered, Hyperlink.class);
            assertEquals(1, links.size());
            assertEquals("HTTPS Docs", links.get(0).getText());
            links.get(0).fire();
            assertEquals(List.of("https://open-vsx.org/about"), clickedUrls);

            List<Text> texts = collectNodes(rendered, Text.class);
            String allText = texts.stream().map(Text::getText).reduce("", String::concat);
            assertFalse(allText.contains("<script>"));
            assertTrue(allText.contains("Heading One"));
        });
    }

    @Test
    void iconLoaderRejectsSvgHtmlAndRemoteHttpWhileDecodingValidPng() throws Exception {
        byte[] validPng = createSamplePng();
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        String baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();

        server.createContext("/icon.png", ex -> {
            ex.getResponseHeaders().set("Content-Type", "image/png");
            ex.sendResponseHeaders(200, validPng.length);
            try (OutputStream os = ex.getResponseBody()) {
                os.write(validPng);
            }
        });
        server.createContext("/fake.png", ex -> {
            byte[] svg = "<svg xmlns=\"http://www.w3.org/2000/svg\"></svg>".getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().set("Content-Type", "image/png");
            ex.sendResponseHeaders(200, svg.length);
            try (OutputStream os = ex.getResponseBody()) {
                os.write(svg);
            }
        });
        server.start();

        assertFalse(MarketplaceIconLoader.isSafeRasterImageBytes(
            "<svg></svg>".getBytes(StandardCharsets.UTF_8), "image/svg+xml"));
        assertFalse(MarketplaceIconLoader.isSafeRasterImageBytes(
            "<!doctype html>".getBytes(StandardCharsets.UTF_8), "image/png"));
        assertTrue(MarketplaceIconLoader.isSafeRasterImageBytes(validPng, "image/png"));

        MarketplaceIconLoader loader = new MarketplaceIconLoader(new MarketplaceHttpClient());
        try {
            assertTrue(loader.fetchAndDecodeSafe("http://evil.example/icon.png", () -> false).isEmpty());
            assertTrue(loader.fetchAndDecodeSafe(baseUrl + "/icon.svg", () -> false).isEmpty());
            assertTrue(loader.fetchAndDecodeSafe(baseUrl + "/fake.png", () -> false).isEmpty());

            Optional<Image> decoded = loader.fetchAndDecodeSafe(baseUrl + "/icon.png", () -> false);
            assertTrue(decoded.isPresent());
            assertTrue(decoded.get().getWidth() > 0);
        } finally {
            loader.shutdown();
        }
    }

    @Test
    void hubMarketplaceSectionSearchesOpenVsxAndSettingsClearCacheWorks(@TempDir Path tempRoot) throws Exception {
        byte[] iconPng = createSamplePng();
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        String baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();

        server.createContext("/api/-/search", ex -> {
            String json = """
                {
                  "offset": 0,
                  "totalSize": 1,
                  "extensions": [
                    {
                      "namespace": "rkcc-ui",
                      "name": "midnight-plus",
                      "displayName": "Midnight Plus",
                      "version": "1.0.2",
                      "targetPlatform": "universal",
                      "description": "Test Open VSX UI Card",
                      "downloadCount": 1200,
                      "averageRating": 4.9,
                      "verified": true,
                      "categories": ["Themes"],
                      "files": {
                        "icon": "%s/icon.png",
                        "readme": "%s/README.md"
                      }
                    }
                  ]
                }
                """.formatted(baseUrl, baseUrl);
            byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
            ex.sendResponseHeaders(200, bytes.length);
            try (OutputStream os = ex.getResponseBody()) {
                os.write(bytes);
            }
        });
        server.createContext("/api/rkcc-ui/midnight-plus", ex -> {
            String json = """
                {
                  "namespace": "rkcc-ui",
                  "name": "midnight-plus",
                  "displayName": "Midnight Plus",
                  "version": "1.0.2",
                  "targetPlatform": "universal",
                  "files": {
                    "icon": "%s/icon.png",
                    "readme": "%s/README.md"
                  },
                  "allVersions": { "1.0.2": "%s/api/rkcc-ui/midnight-plus/1.0.2" }
                }
                """.formatted(baseUrl, baseUrl, baseUrl);
            byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
            ex.sendResponseHeaders(200, bytes.length);
            try (OutputStream os = ex.getResponseBody()) {
                os.write(bytes);
            }
        });
        server.createContext("/README.md", ex -> {
            byte[] md = "# Midnight Plus\n\nRendered via RKCC Studio Markdown.".getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(200, md.length);
            try (OutputStream os = ex.getResponseBody()) {
                os.write(md);
            }
        });
        server.createContext("/icon.png", ex -> {
            ex.getResponseHeaders().set("Content-Type", "image/png");
            ex.sendResponseHeaders(200, iconPng.length);
            try (OutputStream os = ex.getResponseBody()) {
                os.write(iconPng);
            }
        });
        server.start();

        EditorPreferences prefs = new EditorPreferences();
        prefs.setMarketplaceRegistryUrl(baseUrl);
        ExtensionStoragePaths paths = new ExtensionStoragePaths(tempRoot);
        ExtensionDiscoveryService discovery = new ExtensionDiscoveryService(paths);
        ExtensionCatalogService catalog = new ExtensionCatalogService(discovery);
        MarketplaceHttpClient http = new MarketplaceHttpClient();
        MarketplaceCacheRepository cache = new MarketplaceCacheRepository(paths);
        OpenVsxClient client = new OpenVsxClient(
            http, cache, prefs::marketplaceRegistryUrl, () -> Duration.ofHours(prefs.marketplaceCacheTtlHours()));
        MarketplaceService marketplace = new MarketplaceService(
            discovery, http, cache, client, new VsixDownloadService(paths, http));
        NotificationService notifications = new NotificationService();

        final ExtensionsHubView[] hubRef = new ExtensionsHubView[1];
        AtomicBoolean clearClicked = new AtomicBoolean(false);
        runOnFxAndWait(() -> {
            ExtensionsHubView hub = new ExtensionsHubView(catalog, marketplace, notifications, prefs);
            hubRef[0] = hub;
            new Scene(hub, 1100, 720);
            hub.openMarketplaceSection();

            SettingsView settings = new SettingsView(prefs, new ThemeManager());
            settings.setMarketplaceClearCacheAction(() -> clearClicked.set(true));
            new Scene(settings, 900, 700);
            collectNodes(settings.getContent(), Button.class).stream()
                .filter(b -> "Clear Marketplace Cache".equals(b.getText()))
                .findFirst()
                .ifPresent(Button::fire);
        });

        assertTrue(clearClicked.get());

        // Poll boundedly up to 4s for async Marketplace search to populate ListView on FX thread
        long deadline = System.currentTimeMillis() + 4000;
        boolean found = false;
        while (System.currentTimeMillis() < deadline && !found) {
            Thread.sleep(60);
            CompletableFuture<Boolean> check = new CompletableFuture<>();
            Platform.runLater(() -> {
                List<ListView> lists = collectNodes(hubRef[0], ListView.class);
                check.complete(lists.stream().anyMatch(lv -> !lv.getItems().isEmpty()));
            });
            found = check.get(3, TimeUnit.SECONDS);
        }
        assertTrue(found);

        runOnFxAndWait(() -> hubRef[0].shutdownMarketplace());
    }

    private static byte[] createSamplePng() throws Exception {
        BufferedImage img = new BufferedImage(8, 8, BufferedImage.TYPE_INT_ARGB);
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        ImageIO.write(img, "png", baos);
        return baos.toByteArray();
    }

    private static <T extends Node> List<T> collectNodes(Node root, Class<T> type) {
        List<T> result = new ArrayList<>();
        if (root == null) {
            return result;
        }
        if (type.isInstance(root)) {
            result.add(type.cast(root));
        }
        if (root instanceof SplitPane split) {
            for (Node item : split.getItems()) {
                result.addAll(collectNodes(item, type));
            }
        }
        if (root instanceof ScrollPane scroll && scroll.getContent() != null) {
            result.addAll(collectNodes(scroll.getContent(), type));
        }
        if (root instanceof javafx.scene.Parent parent) {
            for (Node child : parent.getChildrenUnmodifiable()) {
                result.addAll(collectNodes(child, type));
            }
        }
        return result;
    }

    private static void runOnFxAndWait(Runnable action) {
        CompletableFuture<Void> done = new CompletableFuture<>();
        Platform.runLater(() -> {
            try {
                action.run();
                done.complete(null);
            } catch (Throwable t) {
                done.completeExceptionally(t);
            }
        });
        try {
            done.get(15, TimeUnit.SECONDS);
        } catch (Exception ex) {
            throw new RuntimeException(ex);
        }
    }
}
