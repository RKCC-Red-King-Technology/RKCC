package rkcc.studio.marketplace;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import rkcc.studio.extensions.ExtensionStoragePaths;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Objects;
import java.util.Optional;

/**
 * Local disk cache for Open VSX JSON responses and text assets stored inside RKCC Studio's
 * isolated cache directory, supporting TTL expiration, offline fallback, atomic writes, and
 * automatic purge of corrupted cache files.
 */
public final class MarketplaceCacheRepository {

    public static final int SCHEMA_VERSION = 1;
    public static final Duration DEFAULT_TTL = Duration.ofHours(6);

    public record CacheEntry(
        String rawPayload,
        MarketplaceModels.CachedMetadata metadata
    ) {
    }

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private final ExtensionStoragePaths storagePaths;

    public MarketplaceCacheRepository(ExtensionStoragePaths storagePaths) {
        this.storagePaths = Objects.requireNonNull(storagePaths, "storagePaths must not be null");
    }

    public void put(String logicalKey, String rawPayload, Duration ttl) {
        if (logicalKey == null || logicalKey.isBlank() || rawPayload == null) {
            return;
        }
        Duration effectiveTtl = (ttl == null || ttl.isNegative()) ? DEFAULT_TTL : ttl;
        try {
            storagePaths.ensureDirectoriesExist();
            String safeName = hashedFileName(logicalKey);
            Path target = storagePaths.marketplaceCacheFile(safeName);
            Path temp = storagePaths.marketplaceCacheFile(safeName + ".tmp");

            Instant now = Instant.now();
            Instant expires = now.plus(effectiveTtl);

            ObjectNode wrapper = MAPPER.createObjectNode();
            wrapper.put("schemaVersion", SCHEMA_VERSION);
            wrapper.put("cacheKey", logicalKey);
            wrapper.put("fetchedAt", now.toString());
            wrapper.put("expiresAt", expires.toString());
            wrapper.put("payload", rawPayload);

            Files.writeString(temp, MAPPER.writeValueAsString(wrapper), StandardCharsets.UTF_8);
            Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException ex) {
            // Fallback to non-atomic replace on filesystems that disallow ATOMIC_MOVE across mounts
            try {
                String safeName = hashedFileName(logicalKey);
                Path target = storagePaths.marketplaceCacheFile(safeName);
                Path temp = storagePaths.marketplaceCacheFile(safeName + ".tmp");
                if (Files.exists(temp)) {
                    Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
                }
            } catch (IOException ignored) {
            }
        }
    }

    public Optional<CacheEntry> get(String logicalKey, boolean allowExpiredFallback) {
        if (logicalKey == null || logicalKey.isBlank()) {
            return Optional.empty();
        }
        Path file = storagePaths.marketplaceCacheFile(hashedFileName(logicalKey));
        if (!Files.isRegularFile(file)) {
            return Optional.empty();
        }
        try {
            String raw = Files.readString(file, StandardCharsets.UTF_8);
            JsonNode root = MAPPER.readTree(raw);
            if (root == null || !root.isObject() || root.path("schemaVersion").asInt(-1) != SCHEMA_VERSION) {
                deleteCorruptQuietly(file);
                return Optional.empty();
            }
            if (!logicalKey.equals(root.path("cacheKey").asText(""))) {
                return Optional.empty();
            }
            Instant fetchedAt = Instant.parse(root.path("fetchedAt").asText(""));
            Instant expiresAt = Instant.parse(root.path("expiresAt").asText(""));
            JsonNode payloadNode = root.get("payload");
            if (payloadNode == null || !payloadNode.isTextual()) {
                deleteCorruptQuietly(file);
                return Optional.empty();
            }

            boolean stale = Instant.now().isAfter(expiresAt);
            if (stale && !allowExpiredFallback) {
                return Optional.empty();
            }
            MarketplaceModels.CachedMetadata meta = new MarketplaceModels.CachedMetadata(
                logicalKey, fetchedAt, expiresAt, stale);
            return Optional.of(new CacheEntry(payloadNode.asText(), meta));
        } catch (Exception corrupted) {
            deleteCorruptQuietly(file);
            return Optional.empty();
        }
    }

    public int clearAll() throws IOException {
        Path dir = storagePaths.marketplaceCacheDirectory();
        if (!Files.isDirectory(dir)) {
            return 0;
        }
        int deleted = 0;
        try (var stream = Files.list(dir)) {
            for (Path entry : stream.toList()) {
                if (Files.isRegularFile(entry)) {
                    Files.deleteIfExists(entry);
                    deleted++;
                }
            }
        }
        return deleted;
    }

    private static String hashedFileName(String logicalKey) {
        try {
            MessageDigest sha = MessageDigest.getInstance("SHA-256");
            byte[] digest = sha.digest(logicalKey.getBytes(StandardCharsets.UTF_8));
            return "ovsx-" + HexFormat.of().formatHex(digest) + ".json";
        } catch (NoSuchAlgorithmException ex) {
            return "ovsx-" + Integer.toHexString(logicalKey.hashCode()) + ".json";
        }
    }

    private static void deleteCorruptQuietly(Path file) {
        try {
            Files.deleteIfExists(file);
        } catch (IOException ignored) {
        }
    }
}
