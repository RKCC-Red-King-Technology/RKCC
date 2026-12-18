package rkcc.studio.marketplace;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import rkcc.studio.extensions.ExtensionDiscoveryService;
import rkcc.studio.extensions.ExtensionStoragePaths;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OpenVsxClientAndCacheTest {

    private HttpServer server;

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void searchesOpenVsxParsesFieldsAndPaginates(@TempDir Path tempRoot) throws Exception {
        AtomicInteger searchCalls = new AtomicInteger();
        AtomicReference<String> lastQuery = new AtomicReference<>();

        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        int port = server.getAddress().getPort();
        String baseUrl = "http://127.0.0.1:" + port;

        server.createContext("/api/-/search", ex -> {
            searchCalls.incrementAndGet();
            lastQuery.set(ex.getRequestURI().getRawQuery());
            String json = """
                {
                  "offset": 0,
                  "totalSize": 25,
                  "extensions": [
                    {
                      "name": "violet-theme",
                      "namespace": "rkcc-test",
                      "displayName": "Violet Dawn Theme",
                      "version": "1.4.0",
                      "targetPlatform": "universal",
                      "description": "Custom midnight theme package",
                      "downloadCount": 4200,
                      "averageRating": 4.8,
                      "reviewCount": 19,
                      "timestamp": "2026-12-10T10:00:00Z",
                      "verified": true,
                      "categories": ["Themes"],
                      "files": {
                        "download": "%s/files/violet-1.4.0.vsix",
                        "sha256": "%s/files/violet.sha256",
                        "readme": "%s/files/README.md",
                        "changelog": "%s/files/CHANGELOG.md",
                        "icon": "%s/files/icon.png"
                      },
                      "allVersions": {
                        "1.4.0": "%s/api/rkcc-test/violet-theme/1.4.0",
                        "1.3.0": "%s/api/rkcc-test/violet-theme/1.3.0"
                      }
                    }
                  ]
                }
                """.formatted(baseUrl, baseUrl, baseUrl, baseUrl, baseUrl, baseUrl, baseUrl);
            respondJson(ex, 200, json);
        });
        server.start();

        ExtensionStoragePaths paths = new ExtensionStoragePaths(tempRoot);
        MarketplaceCacheRepository cache = new MarketplaceCacheRepository(paths);
        OpenVsxClient client = new OpenVsxClient(
            new MarketplaceHttpClient(), cache, () -> baseUrl, () -> Duration.ofHours(2));

        MarketplaceModels.SearchRequest req = new MarketplaceModels.SearchRequest(
            "violet", "Themes", MarketplaceModels.SortBy.DOWNLOAD_COUNT,
            MarketplaceModels.SortDirection.DESC, MarketplaceTargetPlatform.UNIVERSAL, 0, 10, false);

        MarketplaceModels.SearchResponse res = client.search(req, false, () -> false);
        assertTrue(res.isSuccess());
        assertFalse(res.fromCache());
        assertEquals(1, res.extensions().size());
        assertEquals(25, res.pagination().totalSize());
        assertTrue(res.pagination().hasMore());
        assertTrue(lastQuery.get().contains("query=violet"));
        assertTrue(lastQuery.get().contains("category=Themes"));
        assertTrue(lastQuery.get().contains("sortBy=downloadCount"));

        MarketplaceModels.ExtensionSummary ext = res.extensions().get(0);
        assertEquals("rkcc-test.violet-theme", ext.id().canonicalId());
        assertEquals("1.4.0", ext.version());
        assertTrue(ext.verifiedPublisher());
        assertEquals(MarketplaceModels.CompatibilityLevel.COMPATIBILITY_UNKNOWN, ext.preliminaryCompatibility().level());
        assertTrue(ext.preliminaryCompatibility().provisional());

        // Second call serves from TTL cache without hitting network
        MarketplaceModels.SearchResponse cached = client.search(req, false, () -> false);
        assertTrue(cached.isSuccess());
        assertTrue(cached.fromCache());
        assertEquals(1, searchCalls.get());
    }

    @Test
    void handlesRateLimitRetry404NonRetryMalformedJsonAndOfflineFallback(@TempDir Path tempRoot) throws Exception {
        AtomicInteger retryCounter = new AtomicInteger();
        AtomicInteger notFoundCalls = new AtomicInteger();
        AtomicInteger offlineSwitch = new AtomicInteger();

        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        int port = server.getAddress().getPort();
        String baseUrl = "http://127.0.0.1:" + port;

        server.createContext("/api/-/search", ex -> {
            String q = ex.getRequestURI().getRawQuery();
            if (q != null && q.contains("query=retryme")) {
                if (retryCounter.incrementAndGet() == 1) {
                    ex.getResponseHeaders().add("Retry-After", "0");
                    respondJson(ex, 429, "{\"error\":\"rate limited\"}");
                    return;
                }
                respondJson(ex, 200, "{\"offset\":0,\"totalSize\":0,\"extensions\":[]}");
                return;
            }
            if (q != null && q.contains("query=badjson")) {
                respondJson(ex, 200, "{not-valid-json");
                return;
            }
            if (q != null && q.contains("query=cached")) {
                if (offlineSwitch.get() == 0) {
                    respondJson(ex, 200, "{\"offset\":0,\"totalSize\":1,\"extensions\":[{\"namespace\":\"pub\",\"name\":\"cachedext\",\"version\":\"1.0.0\"}]}");
                } else {
                    respondJson(ex, 503, "{\"error\":\"down\"}");
                }
                return;
            }
            respondJson(ex, 200, "{\"offset\":0,\"totalSize\":0,\"extensions\":[]}");
        });

        server.createContext("/api/missing/none", ex -> {
            notFoundCalls.incrementAndGet();
            respondJson(ex, 404, "{\"error\":\"not found\"}");
        });
        server.start();

        ExtensionStoragePaths paths = new ExtensionStoragePaths(tempRoot);
        MarketplaceCacheRepository cache = new MarketplaceCacheRepository(paths);
        OpenVsxClient client = new OpenVsxClient(
            new MarketplaceHttpClient(), cache, () -> baseUrl, () -> Duration.ofHours(1));

        // 429 Retry-After recovers cleanly
        MarketplaceModels.SearchResponse retryRes = client.search(
            new MarketplaceModels.SearchRequest("retryme", "", MarketplaceModels.SortBy.RELEVANCE,
                MarketplaceModels.SortDirection.DESC, MarketplaceTargetPlatform.UNIVERSAL, 0, 10, false),
            true, () -> false);
        assertTrue(retryRes.isSuccess());
        assertEquals(2, retryCounter.get());

        // Malformed JSON becomes INVALID_RESPONSE without throwing
        MarketplaceModels.SearchResponse badJson = client.search(
            new MarketplaceModels.SearchRequest("badjson", "", MarketplaceModels.SortBy.RELEVANCE,
                MarketplaceModels.SortDirection.DESC, MarketplaceTargetPlatform.UNIVERSAL, 0, 10, false),
            true, () -> false);
        assertFalse(badJson.isSuccess());
        assertEquals(MarketplaceModels.ErrorCategory.INVALID_RESPONSE, badJson.error().category());

        // 404 is permanent client error (not retried)
        var httpRes = new MarketplaceHttpClient().getBoundedBytes(baseUrl + "/api/missing/none", 65536, "application/json", () -> false);
        assertFalse(httpRes.success());
        assertEquals(1, notFoundCalls.get());
        assertEquals(MarketplaceModels.ErrorCategory.CLIENT_ERROR, httpRes.error().category());

        // Remote non-localhost plain HTTP blocked by security policy
        var blocked = new MarketplaceHttpClient().getBoundedBytes("http://open-vsx.org/api/-/search", 65536, "application/json", () -> false);
        assertFalse(blocked.success());
        assertEquals(MarketplaceModels.ErrorCategory.SECURITY_BLOCKED, blocked.error().category());

        // Offline fallback serves cached data when live refresh hits 503
        MarketplaceModels.SearchRequest cachedReq = new MarketplaceModels.SearchRequest(
            "cached", "", MarketplaceModels.SortBy.RELEVANCE,
            MarketplaceModels.SortDirection.DESC, MarketplaceTargetPlatform.UNIVERSAL, 0, 10, false);
        assertTrue(client.search(cachedReq, true, () -> false).isSuccess());
        offlineSwitch.set(1);
        MarketplaceModels.SearchResponse offlineFallback = client.search(cachedReq, true, () -> false);
        assertTrue(offlineFallback.fromCache());
        assertEquals(1, offlineFallback.extensions().size());
        assertNotNull(offlineFallback.error());
    }

    @Test
    void expiresCachePurgesCorruptionAndProtectsAgainstStaleSearches(@TempDir Path tempRoot) throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        int port = server.getAddress().getPort();
        String baseUrl = "http://127.0.0.1:" + port;

        server.createContext("/api/-/search", ex -> {
            String q = ex.getRequestURI().getRawQuery();
            if (q != null && q.contains("slow")) {
                try {
                    Thread.sleep(220);
                } catch (InterruptedException ignored) {
                }
                respondJson(ex, 200, "{\"offset\":0,\"totalSize\":1,\"extensions\":[{\"namespace\":\"a\",\"name\":\"slow-ext\",\"version\":\"1.0.0\"}]}");
                return;
            }
            respondJson(ex, 200, "{\"offset\":0,\"totalSize\":1,\"extensions\":[{\"namespace\":\"a\",\"name\":\"fast-ext\",\"version\":\"2.0.0\"}]}");
        });
        server.start();

        ExtensionStoragePaths paths = new ExtensionStoragePaths(tempRoot);
        MarketplaceCacheRepository cache = new MarketplaceCacheRepository(paths);

        // Corruption auto-purge test
        cache.put("corrupt-key", "hello", Duration.ofHours(1));
        List<Path> cacheFiles = Files.list(paths.marketplaceCacheDirectory()).toList();
        assertEquals(1, cacheFiles.size());
        Files.writeString(cacheFiles.get(0), "{{corrupt-json", StandardCharsets.UTF_8);
        assertTrue(cache.get("corrupt-key", true).isEmpty());
        assertEquals(0, Files.list(paths.marketplaceCacheDirectory()).count());

        // TTL expiry test (zero-duration expires immediately)
        cache.put("expired-key", "stale-body", Duration.ZERO);
        Thread.sleep(15);
        assertTrue(cache.get("expired-key", false).isEmpty());
        assertTrue(cache.get("expired-key", true).isPresent());

        // Stale-search protection via MarketplaceService
        ExtensionDiscoveryService discovery = new ExtensionDiscoveryService(paths);
        OpenVsxClient client = new OpenVsxClient(
            new MarketplaceHttpClient(), cache, () -> baseUrl, () -> Duration.ofHours(1));
        MarketplaceService service = new MarketplaceService(
            discovery, new MarketplaceHttpClient(), cache, client,
            new VsixDownloadService(paths, new MarketplaceHttpClient()));

        try {
            var slowFut = service.searchAsync(new MarketplaceModels.SearchRequest(
                "slow", "", MarketplaceModels.SortBy.RELEVANCE, MarketplaceModels.SortDirection.DESC,
                MarketplaceTargetPlatform.UNIVERSAL, 0, 10, false), true);
            long seqSlow = service.latestSearchSequence();
            var fastFut = service.searchAsync(new MarketplaceModels.SearchRequest(
                "fast", "", MarketplaceModels.SortBy.RELEVANCE, MarketplaceModels.SortDirection.DESC,
                MarketplaceTargetPlatform.UNIVERSAL, 0, 10, false), true);
            long seqFast = service.latestSearchSequence();

            assertTrue(seqFast > seqSlow);
            assertEquals("a.fast-ext", fastFut.join().extensions().get(0).id().canonicalId());
            slowFut.join();
            assertEquals(seqFast, service.latestSearchSequence());
            assertNull(fastFut.join().error());
        } finally {
            service.shutdown();
        }
    }

    private static void respondJson(com.sun.net.httpserver.HttpExchange ex, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        ex.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(bytes);
        }
    }
}
