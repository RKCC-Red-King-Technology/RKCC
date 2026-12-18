package rkcc.studio.marketplace;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BooleanSupplier;

/**
 * Hardened HTTP transport for Open VSX REST metadata, documentation assets, icons, and streamed
 * .vsix downloads with intact TLS verification, validated redirects, bounded reads, Retry-After
 * backoff, and cancellation support.
 */
public final class MarketplaceHttpClient {

    public static final int DEFAULT_CONNECT_TIMEOUT_SECONDS = 10;
    public static final int DEFAULT_REQUEST_TIMEOUT_SECONDS = 25;
    public static final int DEFAULT_DOWNLOAD_TIMEOUT_SECONDS = 120;
    public static final long MAX_JSON_BYTES = 4L * 1024L * 1024L;
    public static final long MAX_TEXT_ASSET_BYTES = 2L * 1024L * 1024L;
    public static final long MAX_ICON_BYTES = 2L * 1024L * 1024L;
    private static final int MAX_REDIRECTS = 5;
    private static final int MAX_RETRIES = 2;
    private static final String USER_AGENT = "RKCC-Studio/0.1.0 (OpenVSX-Client)";

    @FunctionalInterface
    public interface ByteProgressConsumer {
        void onProgress(long bytesRead, long totalExpectedBytes);
    }

    public record HttpDataResult(
        boolean success,
        int statusCode,
        String contentType,
        byte[] body,
        MarketplaceModels.RegistryError error
    ) {
        public String bodyAsUtf8() {
            return body == null ? "" : new String(body, StandardCharsets.UTF_8);
        }
    }

    public record StreamDownloadOutcome(
        boolean success,
        int statusCode,
        long bytesWritten,
        String sha256Hex,
        String finalUri,
        MarketplaceModels.RegistryError error
    ) {
    }

    private final HttpClient client;

    public MarketplaceHttpClient() {
        this(HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(DEFAULT_CONNECT_TIMEOUT_SECONDS))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build());
    }

    public MarketplaceHttpClient(HttpClient client) {
        this.client = Objects.requireNonNull(client, "client must not be null");
    }

    public HttpDataResult getBoundedBytes(
        String rawUrl,
        long maxBytes,
        String acceptHeader,
        BooleanSupplier cancelRequested
    ) {
        return getBoundedBytes(rawUrl, maxBytes, acceptHeader, false, cancelRequested);
    }

    public HttpDataResult getBoundedBytes(
        String rawUrl,
        long maxBytes,
        String acceptHeader,
        boolean allowExternalCdnHost,
        BooleanSupplier cancelRequested
    ) {
        URI uri;
        try {
            uri = validatePermittedUrl(rawUrl, false);
        } catch (IOException ex) {
            return new HttpDataResult(false, 0, "", new byte[0],
                new MarketplaceModels.RegistryError(
                    MarketplaceModels.ErrorCategory.SECURITY_BLOCKED, 0, 0, ex.getMessage(), false));
        }

        int attempt = 0;
        while (true) {
            if (isCancelled(cancelRequested)) {
                return cancelledBytesResult();
            }
            try {
                HttpResponse<InputStream> response = sendWithValidatedRedirects(
                    uri, acceptHeader, DEFAULT_REQUEST_TIMEOUT_SECONDS, allowExternalCdnHost, cancelRequested);
                if (response == null) {
                    return cancelledBytesResult();
                }
                int code = response.statusCode();
                String contentType = response.headers().firstValue("Content-Type").orElse("");
                if (code == 429 || (code >= 500 && code <= 504)) {
                    drainAndCloseQuietly(response.body());
                    if (attempt < MAX_RETRIES) {
                        attempt++;
                        sleepRetryDelay(parseRetryAfterSeconds(response), attempt, cancelRequested);
                        continue;
                    }
                    return new HttpDataResult(false, code, contentType, new byte[0],
                        mapHttpError(code, parseRetryAfterSeconds(response)));
                }
                if (code < 200 || code >= 300) {
                    drainAndCloseQuietly(response.body());
                    return new HttpDataResult(false, code, contentType, new byte[0], mapHttpError(code, 0));
                }

                long declaredLen = response.headers().firstValueAsLong("Content-Length").orElse(-1L);
                if (declaredLen > maxBytes) {
                    drainAndCloseQuietly(response.body());
                    return new HttpDataResult(false, code, contentType, new byte[0],
                        new MarketplaceModels.RegistryError(
                            MarketplaceModels.ErrorCategory.INVALID_RESPONSE, code, 0,
                            "Response exceeds size limit (" + maxBytes + " bytes).", false));
                }

                try (InputStream in = response.body()) {
                    ByteArrayOutputStream buf = new ByteArrayOutputStream();
                    byte[] chunk = new byte[8192];
                    long total = 0;
                    int read;
                    while ((read = in.read(chunk)) >= 0) {
                        if (isCancelled(cancelRequested)) {
                            return cancelledBytesResult();
                        }
                        total += read;
                        if (total > maxBytes) {
                            return new HttpDataResult(false, code, contentType, new byte[0],
                                new MarketplaceModels.RegistryError(
                                    MarketplaceModels.ErrorCategory.INVALID_RESPONSE, code, 0,
                                    "Streamed response exceeded size limit (" + maxBytes + " bytes).", false));
                        }
                        buf.write(chunk, 0, read);
                    }
                    return new HttpDataResult(true, code, contentType, buf.toByteArray(), null);
                }
            } catch (HttpTimeoutException ex) {
                if (attempt < MAX_RETRIES) {
                    attempt++;
                    continue;
                }
                return new HttpDataResult(false, 0, "", new byte[0],
                    new MarketplaceModels.RegistryError(
                        MarketplaceModels.ErrorCategory.TIMEOUT, 0, 0,
                        "Request timed out contacting registry.", true));
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                return cancelledBytesResult();
            } catch (IOException ex) {
                if (attempt < MAX_RETRIES && !isCancelled(cancelRequested)) {
                    attempt++;
                    sleepQuietly(350L * attempt);
                    continue;
                }
                return new HttpDataResult(false, 0, "", new byte[0],
                    new MarketplaceModels.RegistryError(
                        MarketplaceModels.ErrorCategory.NETWORK, 0, 0,
                        "Network error contacting registry: " + sanitizeErrorDetail(ex), true));
            }
        }
    }

    public StreamDownloadOutcome streamToFile(
        String rawUrl,
        Path targetFile,
        long maxBytes,
        ByteProgressConsumer progressConsumer,
        BooleanSupplier cancelRequested
    ) {
        Objects.requireNonNull(targetFile, "targetFile must not be null");
        URI uri;
        try {
            uri = validatePermittedUrl(rawUrl, false);
        } catch (IOException ex) {
            return new StreamDownloadOutcome(false, 0, 0, "", rawUrl,
                new MarketplaceModels.RegistryError(
                    MarketplaceModels.ErrorCategory.SECURITY_BLOCKED, 0, 0, ex.getMessage(), false));
        }

        int attempt = 0;
        while (true) {
            if (isCancelled(cancelRequested)) {
                return cancelledStreamOutcome(rawUrl);
            }
            try {
                HttpResponse<InputStream> response = sendWithValidatedRedirects(
                    uri, "application/octet-stream, */*", DEFAULT_DOWNLOAD_TIMEOUT_SECONDS, true, cancelRequested);
                if (response == null) {
                    return cancelledStreamOutcome(rawUrl);
                }
                int code = response.statusCode();
                String finalUri = response.uri() != null ? response.uri().toString() : rawUrl;
                if (code == 429 || (code >= 500 && code <= 504)) {
                    drainAndCloseQuietly(response.body());
                    if (attempt < MAX_RETRIES) {
                        attempt++;
                        sleepRetryDelay(parseRetryAfterSeconds(response), attempt, cancelRequested);
                        continue;
                    }
                    return new StreamDownloadOutcome(false, code, 0, "", finalUri,
                        mapHttpError(code, parseRetryAfterSeconds(response)));
                }
                if (code < 200 || code >= 300) {
                    drainAndCloseQuietly(response.body());
                    return new StreamDownloadOutcome(false, code, 0, "", finalUri, mapHttpError(code, 0));
                }

                long expectedTotal = response.headers().firstValueAsLong("Content-Length").orElse(-1L);
                if (expectedTotal > maxBytes) {
                    drainAndCloseQuietly(response.body());
                    return new StreamDownloadOutcome(false, code, 0, "", finalUri,
                        new MarketplaceModels.RegistryError(
                            MarketplaceModels.ErrorCategory.SECURITY_BLOCKED, code, 0,
                            "Download exceeds maximum allowed package size (" + (maxBytes / (1024 * 1024)) + " MB).",
                            false));
                }

                if (targetFile.getParent() != null) {
                    Files.createDirectories(targetFile.getParent());
                }

                MessageDigest digest = MessageDigest.getInstance("SHA-256");
                long bytesWritten = 0;
                if (progressConsumer != null) {
                    progressConsumer.onProgress(0L, expectedTotal);
                }

                try (InputStream in = response.body();
                     OutputStream out = Files.newOutputStream(targetFile)) {
                    byte[] buffer = new byte[16384];
                    int read;
                    while ((read = in.read(buffer)) >= 0) {
                        if (isCancelled(cancelRequested)) {
                            deleteQuietly(targetFile);
                            return cancelledStreamOutcome(finalUri);
                        }
                        bytesWritten += read;
                        if (bytesWritten > maxBytes) {
                            out.close();
                            deleteQuietly(targetFile);
                            return new StreamDownloadOutcome(false, code, bytesWritten, "", finalUri,
                                new MarketplaceModels.RegistryError(
                                    MarketplaceModels.ErrorCategory.SECURITY_BLOCKED, code, 0,
                                    "Streamed VSIX exceeded maximum limit (" + (maxBytes / (1024 * 1024)) + " MB).",
                                    false));
                        }
                        digest.update(buffer, 0, read);
                        out.write(buffer, 0, read);
                        if (progressConsumer != null) {
                            progressConsumer.onProgress(bytesWritten, expectedTotal);
                        }
                    }
                } catch (IOException ex) {
                    deleteQuietly(targetFile);
                    throw ex;
                }

                if (isCancelled(cancelRequested)) {
                    deleteQuietly(targetFile);
                    return cancelledStreamOutcome(finalUri);
                }
                String sha256Hex = HexFormat.of().formatHex(digest.digest());
                return new StreamDownloadOutcome(true, code, bytesWritten, sha256Hex, finalUri, null);
            } catch (HttpTimeoutException ex) {
                deleteQuietly(targetFile);
                if (attempt < MAX_RETRIES) {
                    attempt++;
                    continue;
                }
                return new StreamDownloadOutcome(false, 0, 0, "", rawUrl,
                    new MarketplaceModels.RegistryError(
                        MarketplaceModels.ErrorCategory.TIMEOUT, 0, 0,
                        "Package download timed out.", true));
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                deleteQuietly(targetFile);
                return cancelledStreamOutcome(rawUrl);
            } catch (NoSuchAlgorithmException ex) {
                deleteQuietly(targetFile);
                return new StreamDownloadOutcome(false, 0, 0, "", rawUrl,
                    new MarketplaceModels.RegistryError(
                        MarketplaceModels.ErrorCategory.SECURITY_BLOCKED, 0, 0,
                        "SHA-256 unavailable in JDK runtime.", false));
            } catch (IOException ex) {
                deleteQuietly(targetFile);
                if (attempt < MAX_RETRIES && !isCancelled(cancelRequested)) {
                    attempt++;
                    sleepQuietly(350L * attempt);
                    continue;
                }
                return new StreamDownloadOutcome(false, 0, 0, "", rawUrl,
                    new MarketplaceModels.RegistryError(
                        MarketplaceModels.ErrorCategory.NETWORK, 0, 0,
                        "Failed to download VSIX package: " + sanitizeErrorDetail(ex), true));
            }
        }
    }

    private HttpResponse<InputStream> sendWithValidatedRedirects(
        URI initialUri,
        String acceptHeader,
        int timeoutSeconds,
        boolean allowExternalCdnHost,
        BooleanSupplier cancelRequested
    ) throws IOException, InterruptedException {
        URI current = initialUri;
        for (int hops = 0; hops <= MAX_REDIRECTS; hops++) {
            if (isCancelled(cancelRequested)) {
                return null;
            }
            HttpRequest.Builder reqBuilder = HttpRequest.newBuilder(current)
                .GET()
                .timeout(Duration.ofSeconds(timeoutSeconds))
                .header("User-Agent", USER_AGENT);
            if (acceptHeader != null && !acceptHeader.isBlank()) {
                reqBuilder.header("Accept", acceptHeader);
            }
            HttpResponse<InputStream> response = client.send(
                reqBuilder.build(), HttpResponse.BodyHandlers.ofInputStream());

            int code = response.statusCode();
            if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                Optional<String> location = response.headers().firstValue("Location");
                drainAndCloseQuietly(response.body());
                if (location.isEmpty() || location.get().isBlank()) {
                    throw new IOException("Redirect response missing Location header.");
                }
                URI resolved = current.resolve(location.get().trim());
                URI validated = validatePermittedUrl(resolved.toString(), true);
                if ("https".equalsIgnoreCase(current.getScheme()) && !"https".equalsIgnoreCase(validated.getScheme())) {
                    throw new IOException("Blocked insecure HTTPS-to-HTTP redirect.");
                }
                if (!allowExternalCdnHost && !sameHost(current, validated)
                    && !isLoopbackHost(current.getHost())) {
                    // Metadata/API calls must stay within same registry origin; package/asset CDN redirects permitted when explicit.
                    if (!validated.getHost().endsWith(".open-vsx.org")
                        && !validated.getHost().equals("open-vsx.org")) {
                        throw new IOException("Blocked unexpected cross-origin API redirect to: " + validated.getHost());
                    }
                }
                current = validated;
                continue;
            }
            return response;
        }
        throw new IOException("Too many redirects (exceeded " + MAX_REDIRECTS + ").");
    }

    public static URI validatePermittedUrl(String rawUrl, boolean isRedirect) throws IOException {
        if (rawUrl == null || rawUrl.isBlank()) {
            throw new IOException("URL must not be empty.");
        }
        URI uri;
        try {
            uri = URI.create(rawUrl.trim());
        } catch (IllegalArgumentException ex) {
            throw new IOException("Invalid URL syntax: " + rawUrl, ex);
        }
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(java.util.Locale.ROOT);
        String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(java.util.Locale.ROOT);
        if (host.isBlank()) {
            throw new IOException("URL must contain a valid hostname.");
        }
        if ("https".equals(scheme)) {
            return uri;
        }
        if ("http".equals(scheme) && isLoopbackHost(host)) {
            return uri;
        }
        throw new IOException((isRedirect ? "Blocked unsafe redirect scheme '" : "Blocked non-HTTPS URL scheme '")
            + scheme + "' (only HTTPS remote or loopback HTTP allowed).");
    }

    private static boolean sameHost(URI a, URI b) {
        return a.getHost() != null && b.getHost() != null
            && a.getHost().equalsIgnoreCase(b.getHost());
    }

    private static boolean isLoopbackHost(String host) {
        return "localhost".equalsIgnoreCase(host)
            || "127.0.0.1".equals(host)
            || "::1".equals(host)
            || "[::1]".equals(host);
    }

    private static MarketplaceModels.RegistryError mapHttpError(int statusCode, long retryAfterSec) {
        if (statusCode == 429) {
            String hint = retryAfterSec > 0
                ? "Registry rate limited requests. Retry after " + retryAfterSec + "s."
                : "Registry rate limited requests. Please wait before retrying.";
            return new MarketplaceModels.RegistryError(
                MarketplaceModels.ErrorCategory.RATE_LIMITED, statusCode, retryAfterSec, hint, true);
        }
        if (statusCode >= 500) {
            return new MarketplaceModels.RegistryError(
                MarketplaceModels.ErrorCategory.SERVER_ERROR, statusCode, retryAfterSec,
                "Registry returned server error HTTP " + statusCode + ".", true);
        }
        if (statusCode == 404) {
            return new MarketplaceModels.RegistryError(
                MarketplaceModels.ErrorCategory.CLIENT_ERROR, statusCode, 0,
                "Requested extension or resource was not found on the registry (HTTP 404).", false);
        }
        return new MarketplaceModels.RegistryError(
            MarketplaceModels.ErrorCategory.CLIENT_ERROR, statusCode, 0,
            "Registry rejected request with HTTP " + statusCode + ".", false);
    }

    private static long parseRetryAfterSeconds(HttpResponse<?> response) {
        Optional<String> raw = response.headers().firstValue("Retry-After");
        if (raw.isEmpty()) {
            return 0L;
        }
        try {
            return Math.max(0L, Math.min(300L, Long.parseLong(raw.get().trim())));
        } catch (NumberFormatException ignored) {
            return 0L;
        }
    }

    private static void sleepRetryDelay(long retryAfterSeconds, int attempt, BooleanSupplier cancelRequested) {
        long ms = retryAfterSeconds > 0
            ? Math.min(5000L, retryAfterSeconds * 1000L)
            : 450L * attempt;
        long deadline = System.currentTimeMillis() + ms;
        while (System.currentTimeMillis() < deadline && !isCancelled(cancelRequested)) {
            sleepQuietly(Math.min(100L, Math.max(10L, deadline - System.currentTimeMillis())));
        }
    }

    private static void sleepQuietly(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        }
    }

    private static void drainAndCloseQuietly(InputStream in) {
        if (in != null) {
            try {
                in.close();
            } catch (IOException ignored) {
            }
        }
    }

    private static void deleteQuietly(Path path) {
        if (path != null) {
            try {
                Files.deleteIfExists(path);
            } catch (IOException ignored) {
            }
        }
    }

    private static boolean isCancelled(BooleanSupplier cancelRequested) {
        return cancelRequested != null && cancelRequested.getAsBoolean();
    }

    private static HttpDataResult cancelledBytesResult() {
        return new HttpDataResult(false, 0, "", new byte[0],
            new MarketplaceModels.RegistryError(
                MarketplaceModels.ErrorCategory.CANCELLED, 0, 0, "Request cancelled.", false));
    }

    private static StreamDownloadOutcome cancelledStreamOutcome(String url) {
        return new StreamDownloadOutcome(false, 0, 0, "", url,
            new MarketplaceModels.RegistryError(
                MarketplaceModels.ErrorCategory.CANCELLED, 0, 0, "Download cancelled.", false));
    }

    private static String sanitizeErrorDetail(Throwable ex) {
        String msg = ex.getMessage();
        return (msg == null || msg.isBlank()) ? ex.getClass().getSimpleName() : msg;
    }
}
