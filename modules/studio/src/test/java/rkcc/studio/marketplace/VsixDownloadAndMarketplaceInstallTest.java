package rkcc.studio.marketplace;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import rkcc.studio.extensions.ExtensionDiscoveryService;
import rkcc.studio.extensions.ExtensionStoragePaths;
import rkcc.studio.extensions.InstalledExtension;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class VsixDownloadAndMarketplaceInstallTest {

    private HttpServer server;

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void downloadsInspectsInstallsUpdatesAndCleansUpTempVsix(@TempDir Path tempRoot) throws Exception {
        byte[] vsixV1 = buildVsixPackage("rkcc-demo", "violet-snippets", "1.0.0", false);
        byte[] vsixV2 = buildVsixPackage("rkcc-demo", "violet-snippets", "2.0.0", false);
        String shaV1 = sha256Hex(vsixV1);
        String shaV2 = sha256Hex(vsixV2);

        AtomicBoolean publishV2 = new AtomicBoolean(false);
        AtomicBoolean publishPreRelease = new AtomicBoolean(false);

        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        String baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();

        server.createContext("/api/rkcc-demo/violet-snippets", ex -> {
            String path = ex.getRequestURI().getPath();
            String json;
            if (path.endsWith("/2.0.0")) {
                json = versionJson("rkcc-demo", "violet-snippets", "2.0.0", false, baseUrl, shaV2);
            } else if (path.endsWith("/1.0.0")) {
                json = versionJson("rkcc-demo", "violet-snippets", "1.0.0", false, baseUrl, shaV1);
            } else if (publishV2.get()) {
                json = detailsJson("rkcc-demo", "violet-snippets", "2.0.0", publishPreRelease.get(), baseUrl, shaV2, shaV1);
            } else {
                json = detailsJson("rkcc-demo", "violet-snippets", "1.0.0", false, baseUrl, shaV1, shaV1);
            }
            respondJson(ex, 200, json);
        });

        server.createContext("/files/1.0.0.vsix", ex -> respondBytes(ex, 200, "application/zip", vsixV1));
        server.createContext("/files/2.0.0.vsix", ex -> respondBytes(ex, 200, "application/zip", vsixV2));
        server.createContext("/files/1.0.0.sha256", ex -> respondText(ex, 200, shaV1));
        server.createContext("/files/2.0.0.sha256", ex -> respondText(ex, 200, shaV2));
        server.createContext("/files/bad.sha256", ex -> respondText(ex, 200, "0".repeat(64)));
        server.createContext("/files/README.md", ex -> respondText(ex, 200, "# Violet Snippets\n\nDeclarative snippet package."));
        server.start();

        ExtensionStoragePaths paths = new ExtensionStoragePaths(tempRoot);
        ExtensionDiscoveryService discovery = new ExtensionDiscoveryService(paths);
        MarketplaceHttpClient http = new MarketplaceHttpClient();
        MarketplaceCacheRepository cache = new MarketplaceCacheRepository(paths);
        OpenVsxClient client = new OpenVsxClient(http, cache, () -> baseUrl, () -> Duration.ofMinutes(15));
        VsixDownloadService downloader = new VsixDownloadService(paths, http);
        MarketplaceService service = new MarketplaceService(discovery, http, cache, client, downloader);

        try {
            List<MarketplaceModels.OperationState> states = new ArrayList<>();
            MarketplaceModels.ExtensionId id = MarketplaceModels.ExtensionId.parse("rkcc-demo.violet-snippets");

            MarketplaceService.PreparedInstall prepared = service.prepareInstallAsync(
                id,
                "1.0.0",
                MarketplaceTargetPlatform.UNIVERSAL,
                p -> states.add(p.state()),
                () -> false
            ).join();

            assertNotNull(prepared.installationPlan());
            assertTrue(prepared.downloadResult().checksumVerified());
            assertEquals(shaV1, prepared.downloadResult().localSha256Hex());
            assertEquals(MarketplaceModels.CompatibilityLevel.SUPPORTED_DECLARATIVE, prepared.compatibility().level());
            assertTrue(states.contains(MarketplaceModels.OperationState.DOWNLOADING));
            assertTrue(states.contains(MarketplaceModels.OperationState.AWAITING_CONFIRMATION));

            MarketplaceService.MarketplaceInstallOutcome outcome = service.commitPreparedInstallAsync(
                prepared, false, true, p -> states.add(p.state()), () -> false
            ).join();

            assertTrue(outcome.success());
            assertEquals("1.0.0", outcome.installedVersion());
            Optional<InstalledExtension> installed = discovery.installedRegistry().findById("rkcc-demo.violet-snippets");
            assertTrue(installed.isPresent());
            assertEquals("1.0.0", installed.get().activeVersion());
            assertFalse(Files.exists(prepared.downloadResult().tempVsixFile()));

            // Registry publishes pre-release 2.0.0 -> skipped when includePreReleases == false
            publishV2.set(true);
            publishPreRelease.set(true);
            List<MarketplaceModels.UpdateCandidate> skippedPre = service.checkForUpdatesAsync(false, true, () -> false).join();
            assertEquals(0, skippedPre.size());

            // Included when includePreReleases == true
            List<MarketplaceModels.UpdateCandidate> withPre = service.checkForUpdatesAsync(true, true, () -> false).join();
            assertEquals(1, withPre.size());
            assertEquals("1.0.0", withPre.get(0).installedVersion());
            assertEquals("2.0.0", withPre.get(0).availableVersion());

            // Upgrade transactionally to 2.0.0
            MarketplaceService.PreparedInstall prepV2 = service.prepareInstallAsync(
                id, "2.0.0", MarketplaceTargetPlatform.UNIVERSAL, null, () -> false).join();
            MarketplaceService.MarketplaceInstallOutcome upgOutcome = service.commitPreparedInstallAsync(
                prepV2, false, true, null, () -> false).join();
            assertTrue(upgOutcome.success());
            assertEquals("2.0.0", discovery.installedRegistry().findById("rkcc-demo.violet-snippets").orElseThrow().activeVersion());

            // SHA-256 mismatch rejects corrupted download cleanly and leaves temp clean
            MarketplaceModels.ExtensionVersion badChecksumVer = new MarketplaceModels.ExtensionVersion(
                "1.0.0", MarketplaceTargetPlatform.UNIVERSAL, "", false, false, false, "", "", "", "",
                Map.of(), List.of(), List.of(),
                new MarketplaceModels.PackageAssets(
                    baseUrl + "/files/1.0.0.vsix", baseUrl + "/files/bad.sha256", "", "", "", "", ""),
                "0".repeat(64)
            );
            assertThrows(IOException.class, () ->
                downloader.downloadVsix(id, badChecksumVer, null, () -> false));
            assertEquals(0, Files.list(paths.tempDirectory()).count());
        } finally {
            service.shutdown();
        }
    }

    @Test
    void rejectsZipSlipVsixPackageAndNonZipPayloads(@TempDir Path tempRoot) throws Exception {
        byte[] maliciousZipSlip = buildVsixPackage("evil", "zipslip", "1.0.0", true);
        String maliciousSha = sha256Hex(maliciousZipSlip);

        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        String baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();

        server.createContext("/api/evil/zipslip", ex ->
            respondJson(ex, 200, detailsJson("evil", "zipslip", "1.0.0", false, baseUrl, maliciousSha, maliciousSha,
                baseUrl + "/files/malicious.vsix", baseUrl + "/files/malicious.sha256")));
        server.createContext("/files/malicious.vsix", ex -> respondBytes(ex, 200, "application/zip", maliciousZipSlip));
        server.createContext("/files/malicious.sha256", ex -> respondText(ex, 200, maliciousSha));
        server.createContext("/files/not-a-zip.vsix", ex -> respondText(ex, 200, "<html>not a zip</html>"));
        server.start();

        ExtensionStoragePaths paths = new ExtensionStoragePaths(tempRoot);
        ExtensionDiscoveryService discovery = new ExtensionDiscoveryService(paths);
        MarketplaceHttpClient http = new MarketplaceHttpClient();
        MarketplaceCacheRepository cache = new MarketplaceCacheRepository(paths);
        OpenVsxClient client = new OpenVsxClient(http, cache, () -> baseUrl, () -> Duration.ofHours(1));
        VsixDownloadService downloader = new VsixDownloadService(paths, http);
        MarketplaceService service = new MarketplaceService(discovery, http, cache, client, downloader);

        try {
            MarketplaceModels.ExtensionId evilId = MarketplaceModels.ExtensionId.parse("evil.zipslip");
            assertThrows(CompletionException.class, () ->
                service.prepareInstallAsync(evilId, "1.0.0", MarketplaceTargetPlatform.UNIVERSAL, null, () -> false).join());
            assertTrue(discovery.installedRegistry().findById("evil.zipslip").isEmpty());

            // Non-ZIP content rejected cleanly before archive parsing
            MarketplaceModels.ExtensionVersion htmlVer = new MarketplaceModels.ExtensionVersion(
                "1.0.0", MarketplaceTargetPlatform.UNIVERSAL, "", false, false, false, "", "", "", "",
                Map.of(), List.of(), List.of(),
                new MarketplaceModels.PackageAssets(baseUrl + "/files/not-a-zip.vsix", "", "", "", "", "", ""),
                ""
            );
            IOException ex = assertThrows(IOException.class, () ->
                downloader.downloadVsix(evilId, htmlVer, null, () -> false));
            assertTrue(ex.getMessage().contains("ZIP"));
        } finally {
            service.shutdown();
        }
    }

    private static byte[] buildVsixPackage(
        String publisher,
        String name,
        String version,
        boolean includeZipSlip
    ) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(baos)) {
            zos.putNextEntry(new ZipEntry("[Content_Types].xml"));
            zos.write("<Types/>".getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();

            zos.putNextEntry(new ZipEntry("extension/package.json"));
            String pkg = """
                {
                  "name": "%s",
                  "displayName": "Violet Snippets",
                  "publisher": "%s",
                  "version": "%s",
                  "engines": { "vscode": "^1.80.0" },
                  "contributes": {
                    "snippets": [
                      { "language": "java", "path": "./snippets/java.code-snippets" }
                    ]
                  }
                }
                """.formatted(name, publisher, version);
            zos.write(pkg.getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();

            zos.putNextEntry(new ZipEntry("extension/snippets/java.code-snippets"));
            String snippets = """
                {
                  "RKCC Log": {
                    "prefix": "rklog",
                    "body": ["System.out.println(\\"$1\\");"],
                    "description": "Quick print snippet"
                  }
                }
                """;
            zos.write(snippets.getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();

            if (includeZipSlip) {
                zos.putNextEntry(new ZipEntry("extension/../../escaped-payload.txt"));
                zos.write("malicious".getBytes(StandardCharsets.UTF_8));
                zos.closeEntry();
            }
        }
        return baos.toByteArray();
    }

    private static String detailsJson(
        String ns,
        String name,
        String version,
        boolean preRelease,
        String baseUrl,
        String latestSha,
        String olderSha
    ) {
        String dlUrl = baseUrl + "/files/" + version + ".vsix";
        String shaUrl = baseUrl + "/files/" + version + ".sha256";
        return detailsJson(ns, name, version, preRelease, baseUrl, latestSha, olderSha, dlUrl, shaUrl);
    }

    private static String detailsJson(
        String ns,
        String name,
        String version,
        boolean preRelease,
        String baseUrl,
        String latestSha,
        String olderSha,
        String dlUrl,
        String shaUrl
    ) {
        return """
            {
              "namespace": "%s",
              "name": "%s",
              "displayName": "Violet Snippets",
              "version": "%s",
              "targetPlatform": "universal",
              "preRelease": %s,
              "description": "Declarative snippets test package",
              "files": {
                "download": "%s",
                "sha256": "%s",
                "readme": "%s/files/README.md"
              },
              "allVersions": {
                "%s": "%s/api/%s/%s/%s",
                "1.0.0": "%s/api/%s/%s/1.0.0"
              }
            }
            """.formatted(
            ns, name, version, preRelease, dlUrl, shaUrl, baseUrl,
            version, baseUrl, ns, name, version,
            baseUrl, ns, name
        );
    }

    private static String versionJson(
        String ns,
        String name,
        String version,
        boolean preRelease,
        String baseUrl,
        String sha
    ) {
        return """
            {
              "namespace": "%s",
              "name": "%s",
              "version": "%s",
              "targetPlatform": "universal",
              "preRelease": %s,
              "files": {
                "download": "%s/files/%s.vsix",
                "sha256": "%s/files/%s.sha256"
              }
            }
            """.formatted(ns, name, version, preRelease, baseUrl, version, baseUrl, version);
    }

    private static String sha256Hex(byte[] data) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        return HexFormat.of().formatHex(md.digest(data));
    }

    private static void respondJson(com.sun.net.httpserver.HttpExchange ex, int status, String body) throws IOException {
        respondBytes(ex, status, "application/json; charset=utf-8", body.getBytes(StandardCharsets.UTF_8));
    }

    private static void respondText(com.sun.net.httpserver.HttpExchange ex, int status, String body) throws IOException {
        respondBytes(ex, status, "text/plain; charset=utf-8", body.getBytes(StandardCharsets.UTF_8));
    }

    private static void respondBytes(
        com.sun.net.httpserver.HttpExchange ex,
        int status,
        String contentType,
        byte[] bytes
    ) throws IOException {
        ex.getResponseHeaders().set("Content-Type", contentType);
        ex.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(bytes);
        }
    }
}
