package rkcc.studio.ui.extensions;

import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import org.kordamp.ikonli.codicons.Codicons;
import org.kordamp.ikonli.javafx.FontIcon;
import rkcc.studio.marketplace.MarketplaceHttpClient;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

/**
 * Asynchronous, bounded extension icon loader enforcing HTTPS/loopback URL checks, raster-only
 * image header validation (blocking SVG and embedded script payloads), LRU caching, and request
 * cancellation.
 */
public final class MarketplaceIconLoader {

    private static final int MAX_CACHED_ICONS = 128;

    private final MarketplaceHttpClient httpClient;
    private final Map<String, Image> cache = Collections.synchronizedMap(
        new LinkedHashMap<>(64, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, Image> eldest) {
                return size() > MAX_CACHED_ICONS;
            }
        }
    );
    private final Set<String> failedUrls = ConcurrentHashMap.newKeySet();
    private final ExecutorService iconExecutor = Executors.newFixedThreadPool(3, r -> {
        Thread t = new Thread(r, "rkcc-marketplace-icons");
        t.setDaemon(true);
        return t;
    });

    public MarketplaceIconLoader(MarketplaceHttpClient httpClient) {
        this.httpClient = Objects.requireNonNull(httpClient, "httpClient must not be null");
    }

    public static Node createFallbackIcon(int sizePx) {
        FontIcon icon = new FontIcon(Codicons.EXTENSIONS);
        icon.setIconSize(Math.max(14, sizePx - 6));
        icon.getStyleClass().add("muted-icon");
        return icon;
    }

    /**
     * Loads a raster icon asynchronously into an ImageView wrapped inside a target container node
     * only if the container still tracks the same URL token when the download finishes.
     */
    public AtomicBoolean loadIconAsync(
        String rawUrl,
        int sizePx,
        java.util.function.Consumer<ImageView> onImageReady
    ) {
        AtomicBoolean cancelled = new AtomicBoolean(false);
        if (rawUrl == null || rawUrl.isBlank() || onImageReady == null) {
            return cancelled;
        }
        String trimmedUrl = rawUrl.trim();
        if (!isCandidateUrlSafe(trimmedUrl) || failedUrls.contains(trimmedUrl)) {
            return cancelled;
        }

        Image cached = cache.get(trimmedUrl);
        if (cached != null) {
            onImageReady.accept(buildImageView(cached, sizePx));
            return cancelled;
        }

        CompletableFuture.runAsync(() -> {
            Optional<Image> loaded = fetchAndDecodeSafe(trimmedUrl, cancelled::get);
            if (cancelled.get() || loaded.isEmpty()) {
                return;
            }
            Platform.runLater(() -> {
                if (!cancelled.get()) {
                    onImageReady.accept(buildImageView(loaded.get(), sizePx));
                }
            });
        }, iconExecutor);
        return cancelled;
    }

    public Optional<Image> fetchAndDecodeSafe(String rawUrl, BooleanSupplier cancelRequested) {
        if (rawUrl == null || rawUrl.isBlank() || !isCandidateUrlSafe(rawUrl)) {
            return Optional.empty();
        }
        String trimmedUrl = rawUrl.trim();
        Image cached = cache.get(trimmedUrl);
        if (cached != null) {
            return Optional.of(cached);
        }
        if (failedUrls.contains(trimmedUrl)) {
            return Optional.empty();
        }

        MarketplaceHttpClient.HttpDataResult res = httpClient.getBoundedBytes(
            trimmedUrl,
            MarketplaceHttpClient.MAX_ICON_BYTES,
            "image/png, image/jpeg, image/gif, image/bmp",
            true,
            cancelRequested
        );
        if (!res.success() || res.body() == null || res.body().length < 8) {
            if (res.error() == null
                || res.error().category() != rkcc.studio.marketplace.MarketplaceModels.ErrorCategory.CANCELLED) {
                failedUrls.add(trimmedUrl);
            }
            return Optional.empty();
        }
        if (!isSafeRasterImageBytes(res.body(), res.contentType())) {
            failedUrls.add(trimmedUrl);
            return Optional.empty();
        }

        Image image = new Image(new ByteArrayInputStream(res.body()), 64, 64, true, true);
        if (image.isError() || image.getWidth() <= 0 || image.getHeight() <= 0) {
            failedUrls.add(trimmedUrl);
            return Optional.empty();
        }
        cache.put(trimmedUrl, image);
        return Optional.of(image);
    }

    public static boolean isSafeRasterImageBytes(byte[] bytes, String contentType) {
        if (bytes == null || bytes.length < 8) {
            return false;
        }
        String ct = contentType == null ? "" : contentType.toLowerCase(Locale.ROOT);
        if (ct.contains("svg") || ct.contains("html") || ct.contains("xml") || ct.contains("javascript")) {
            return false;
        }
        // Reject text-based XML / SVG / HTML / script headers regardless of MIME type
        int prefixLen = Math.min(bytes.length, 96);
        String head = new String(bytes, 0, prefixLen, StandardCharsets.UTF_8).trim().toLowerCase(Locale.ROOT);
        if (head.startsWith("<svg") || head.startsWith("<?xml") || head.startsWith("<!doctype")
            || head.contains("<script") || head.startsWith("<html")) {
            return false;
        }

        // PNG magic: 89 50 4E 47 0D 0A 1A 0A
        boolean isPng = (bytes[0] & 0xFF) == 0x89 && bytes[1] == 0x50 && bytes[2] == 0x4E && bytes[3] == 0x47;
        // JPEG magic: FF D8 FF
        boolean isJpg = (bytes[0] & 0xFF) == 0xFF && (bytes[1] & 0xFF) == 0xD8 && (bytes[2] & 0xFF) == 0xFF;
        // GIF magic: GIF8
        boolean isGif = bytes[0] == 'G' && bytes[1] == 'I' && bytes[2] == 'F' && bytes[3] == '8';
        // BMP magic: BM
        boolean isBmp = bytes[0] == 'B' && bytes[1] == 'M';
        return isPng || isJpg || isGif || isBmp;
    }

    public void clearCache() {
        cache.clear();
        failedUrls.clear();
    }

    public void shutdown() {
        iconExecutor.shutdownNow();
    }

    private static boolean isCandidateUrlSafe(String rawUrl) {
        try {
            MarketplaceHttpClient.validatePermittedUrl(rawUrl, false);
        } catch (Exception ex) {
            return false;
        }
        String lower = rawUrl.toLowerCase(Locale.ROOT);
        int q = lower.indexOf('?');
        String pathOnly = q >= 0 ? lower.substring(0, q) : lower;
        return !pathOnly.endsWith(".svg") && !pathOnly.endsWith(".svgz") && !pathOnly.endsWith(".html");
    }

    private static ImageView buildImageView(Image img, int sizePx) {
        ImageView iv = new ImageView(img);
        iv.setFitWidth(sizePx);
        iv.setFitHeight(sizePx);
        iv.setPreserveRatio(true);
        iv.setSmooth(true);
        return iv;
    }
}
