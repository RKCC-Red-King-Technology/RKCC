package rkcc.studio.marketplace;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import rkcc.studio.extensions.SemVerComparator;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Official Eclipse Open VSX Registry client implementing /api/-/search, extension/version/target
 * metadata lookups, README/Changelog retrieval, SHA-256 manifest lookup, and offline cache
 * fallback.
 */
public final class OpenVsxClient implements MarketplaceRegistryProvider {

    public static final String DEFAULT_REGISTRY_URL = "https://open-vsx.org";
    private static final List<String> CATEGORIES = List.of(
        "All Categories",
        "Programming Languages",
        "Themes",
        "Snippets",
        "Formatters",
        "Linters",
        "Debuggers",
        "Testing",
        "Extension Packs",
        "Notebooks",
        "SCM Providers",
        "Visualization",
        "Language Packs",
        "Other"
    );
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final Pattern SHA256_PATTERN = Pattern.compile("\\b([0-9a-fA-F]{64})\\b");

    private final MarketplaceHttpClient httpClient;
    private final MarketplaceCacheRepository cacheRepository;
    private final Supplier<String> baseUrlSupplier;
    private final Supplier<Duration> cacheTtlSupplier;

    public OpenVsxClient(
        MarketplaceHttpClient httpClient,
        MarketplaceCacheRepository cacheRepository
    ) {
        this(httpClient, cacheRepository, () -> DEFAULT_REGISTRY_URL, () -> MarketplaceCacheRepository.DEFAULT_TTL);
    }

    public OpenVsxClient(
        MarketplaceHttpClient httpClient,
        MarketplaceCacheRepository cacheRepository,
        Supplier<String> baseUrlSupplier,
        Supplier<Duration> cacheTtlSupplier
    ) {
        this.httpClient = Objects.requireNonNull(httpClient, "httpClient must not be null");
        this.cacheRepository = Objects.requireNonNull(cacheRepository, "cacheRepository must not be null");
        this.baseUrlSupplier = Objects.requireNonNull(baseUrlSupplier, "baseUrlSupplier must not be null");
        this.cacheTtlSupplier = Objects.requireNonNull(cacheTtlSupplier, "cacheTtlSupplier must not be null");
    }

    @Override
    public String id() {
        return "open-vsx";
    }

    @Override
    public String displayName() {
        return "Open VSX Registry";
    }

    @Override
    public String baseUrl() {
        String raw = baseUrlSupplier.get();
        if (raw == null || raw.isBlank()) {
            return DEFAULT_REGISTRY_URL;
        }
        String trimmed = raw.trim();
        while (trimmed.endsWith("/")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        return trimmed;
    }

    @Override
    public List<String> supportedCategories() {
        return CATEGORIES;
    }

    @Override
    public MarketplaceModels.SearchResponse search(
        MarketplaceModels.SearchRequest request,
        boolean forceRefresh,
        BooleanSupplier cancelRequested
    ) {
        MarketplaceModels.SearchRequest req = request == null ? MarketplaceModels.SearchRequest.defaults() : request;
        String base = baseUrl();
        String url = buildSearchUrl(base, req);
        String cacheKey = "search::" + url;
        Duration ttl = effectiveTtl();

        if (!forceRefresh) {
            Optional<MarketplaceCacheRepository.CacheEntry> fresh = cacheRepository.get(cacheKey, false);
            if (fresh.isPresent()) {
                try {
                    return parseSearchJson(req, fresh.get().rawPayload(), true, fresh.get().metadata().fetchedAt(), null);
                } catch (Exception ignored) {
                    // Fall through to network fetch if parse fails unexpectedly
                }
            }
        }

        MarketplaceHttpClient.HttpDataResult httpRes = httpClient.getBoundedBytes(
            url, MarketplaceHttpClient.MAX_JSON_BYTES, "application/json", cancelRequested);
        if (httpRes.success()) {
            String json = httpRes.bodyAsUtf8();
            try {
                MarketplaceModels.SearchResponse parsed = parseSearchJson(req, json, false, Instant.now(), null);
                cacheRepository.put(cacheKey, json, ttl);
                return parsed;
            } catch (Exception ex) {
                return new MarketplaceModels.SearchResponse(
                    req, List.of(), new MarketplaceModels.Pagination(req.offset(), req.size(), 0),
                    false, Instant.now(),
                    new MarketplaceModels.RegistryError(
                        MarketplaceModels.ErrorCategory.INVALID_RESPONSE, httpRes.statusCode(), 0,
                        "Malformed Open VSX search JSON response: " + ex.getMessage(), false
                    )
                );
            }
        }

        // Offline / error fallback to cached data when available
        if (httpRes.error() == null || httpRes.error().category() != MarketplaceModels.ErrorCategory.CANCELLED) {
            Optional<MarketplaceCacheRepository.CacheEntry> stale = cacheRepository.get(cacheKey, true);
            if (stale.isPresent()) {
                try {
                    return parseSearchJson(
                        req, stale.get().rawPayload(), true, stale.get().metadata().fetchedAt(), httpRes.error());
                } catch (Exception ignored) {
                }
            }
        }

        return new MarketplaceModels.SearchResponse(
            req, List.of(), new MarketplaceModels.Pagination(req.offset(), req.size(), 0),
            false, Instant.now(), httpRes.error()
        );
    }

    @Override
    public MarketplaceModels.ExtensionDetails fetchDetails(
        MarketplaceModels.ExtensionId id,
        String preferredVersion,
        MarketplaceTargetPlatform targetPlatform,
        boolean fetchDocs,
        boolean forceRefresh,
        BooleanSupplier cancelRequested
    ) {
        Objects.requireNonNull(id, "id must not be null");
        String base = baseUrl();
        String url = buildExtensionUrl(base, id, targetPlatform, preferredVersion);
        String cacheKey = "detail::" + url;
        Duration ttl = effectiveTtl();

        String rawJson = null;
        boolean fromCache = false;
        Instant fetchedAt = Instant.now();

        if (!forceRefresh) {
            Optional<MarketplaceCacheRepository.CacheEntry> cached = cacheRepository.get(cacheKey, false);
            if (cached.isPresent()) {
                rawJson = cached.get().rawPayload();
                fromCache = true;
                fetchedAt = cached.get().metadata().fetchedAt();
            }
        }

        if (rawJson == null) {
            MarketplaceHttpClient.HttpDataResult httpRes = httpClient.getBoundedBytes(
                url, MarketplaceHttpClient.MAX_JSON_BYTES, "application/json", cancelRequested);
            if (httpRes.success()) {
                rawJson = httpRes.bodyAsUtf8();
                cacheRepository.put(cacheKey, rawJson, ttl);
            } else {
                // Retry generic /api/{ns}/{ext}/{version} without target segment if platform-specific endpoint 404s
                if (httpRes.statusCode() == 404 && targetPlatform != null && !targetPlatform.isUniversal()) {
                    String fallbackUrl = buildExtensionUrl(base, id, MarketplaceTargetPlatform.UNIVERSAL, preferredVersion);
                    MarketplaceHttpClient.HttpDataResult fallbackRes = httpClient.getBoundedBytes(
                        fallbackUrl, MarketplaceHttpClient.MAX_JSON_BYTES, "application/json", cancelRequested);
                    if (fallbackRes.success()) {
                        rawJson = fallbackRes.bodyAsUtf8();
                        cacheRepository.put(cacheKey, rawJson, ttl);
                    }
                }
                if (rawJson == null) {
                    Optional<MarketplaceCacheRepository.CacheEntry> stale = cacheRepository.get(cacheKey, true);
                    if (stale.isPresent()) {
                        rawJson = stale.get().rawPayload();
                        fromCache = true;
                        fetchedAt = stale.get().metadata().fetchedAt();
                    } else {
                        String msg = httpRes.error() != null ? httpRes.error().message() : "Unable to load extension details.";
                        throw new IllegalStateException(msg);
                    }
                }
            }
        }

        JsonNode root;
        try {
            root = MAPPER.readTree(rawJson);
        } catch (Exception ex) {
            throw new IllegalStateException("Invalid Open VSX extension metadata JSON: " + ex.getMessage(), ex);
        }
        if (root == null || !root.isObject() || (root.has("error") && !root.get("error").asText("").isBlank())) {
            String err = root != null ? root.path("error").asText("Extension metadata unavailable.") : "Empty metadata";
            throw new IllegalStateException(err);
        }

        MarketplaceTargetPlatform host = MarketplaceTargetPlatform.detectHostPlatform();
        MarketplaceModels.ExtensionSummary summary = parseExtensionSummary(root, host);
        MarketplaceModels.ExtensionVersion selectedVer = parseExtensionVersion(root);
        List<MarketplaceModels.ExtensionVersion> versions = buildVersionList(root, selectedVer);
        List<MarketplaceTargetPlatform> platforms = parseAvailablePlatforms(root, selectedVer.targetPlatform());

        String readmeText = "";
        boolean readmeMissing = selectedVer.assets().readmeUrl().isBlank();
        String changelogText = "";
        boolean changelogMissing = selectedVer.assets().changelogUrl().isBlank();

        if (fetchDocs && !isCancelled(cancelRequested)) {
            if (!readmeMissing) {
                Optional<String> fetchedReadme = fetchTextAsset(
                    selectedVer.assets().readmeUrl(), "text/markdown, text/plain, */*", forceRefresh, cancelRequested);
                if (fetchedReadme.isPresent()) {
                    readmeText = fetchedReadme.get();
                } else {
                    readmeMissing = true;
                }
            }
            if (!changelogMissing && !isCancelled(cancelRequested)) {
                Optional<String> fetchedLog = fetchTextAsset(
                    selectedVer.assets().changelogUrl(), "text/markdown, text/plain, */*", forceRefresh, cancelRequested);
                if (fetchedLog.isPresent()) {
                    changelogText = fetchedLog.get();
                } else {
                    changelogMissing = true;
                }
            }
        }

        return new MarketplaceModels.ExtensionDetails(
            summary,
            selectedVer,
            versions,
            platforms,
            readmeText,
            changelogText,
            readmeMissing,
            changelogMissing,
            fromCache,
            fetchedAt
        );
    }

    @Override
    public MarketplaceModels.ExtensionVersion resolvePackageVersion(
        MarketplaceModels.ExtensionId id,
        String version,
        MarketplaceTargetPlatform targetPlatform,
        BooleanSupplier cancelRequested
    ) {
        MarketplaceModels.ExtensionDetails details = fetchDetails(
            id, version, targetPlatform, false, true, cancelRequested);
        MarketplaceModels.ExtensionVersion chosen = details.selectedVersion();
        if (chosen.downloadSha256Hex().isBlank() && !chosen.assets().sha256Url().isBlank() && !isCancelled(cancelRequested)) {
            Optional<String> shaText = fetchTextAsset(chosen.assets().sha256Url(), "text/plain, */*", true, cancelRequested);
            if (shaText.isPresent()) {
                Matcher m = SHA256_PATTERN.matcher(shaText.get());
                if (m.find()) {
                    chosen = new MarketplaceModels.ExtensionVersion(
                        chosen.version(),
                        chosen.targetPlatform(),
                        chosen.timestamp(),
                        chosen.preRelease(),
                        chosen.verifiedPublisher(),
                        chosen.deprecated(),
                        chosen.replacementId(),
                        chosen.license(),
                        chosen.homepageUrl(),
                        chosen.repositoryUrl(),
                        chosen.engines(),
                        chosen.dependencies(),
                        chosen.bundledExtensions(),
                        chosen.assets(),
                        m.group(1).toLowerCase(Locale.ROOT)
                    );
                }
            }
        }
        return chosen;
    }

    public Optional<String> fetchTextAsset(
        String rawUrl,
        String accept,
        boolean forceRefresh,
        BooleanSupplier cancelRequested
    ) {
        if (rawUrl == null || rawUrl.isBlank()) {
            return Optional.empty();
        }
        String cacheKey = "asset::" + rawUrl;
        if (!forceRefresh) {
            Optional<MarketplaceCacheRepository.CacheEntry> cached = cacheRepository.get(cacheKey, false);
            if (cached.isPresent()) {
                return Optional.of(cached.get().rawPayload());
            }
        }
        MarketplaceHttpClient.HttpDataResult res = httpClient.getBoundedBytes(
            rawUrl, MarketplaceHttpClient.MAX_TEXT_ASSET_BYTES, accept, true, cancelRequested);
        if (res.success()) {
            String text = res.bodyAsUtf8();
            cacheRepository.put(cacheKey, text, effectiveTtl());
            return Optional.of(text);
        }
        return cacheRepository.get(cacheKey, true).map(MarketplaceCacheRepository.CacheEntry::rawPayload);
    }

    private String buildSearchUrl(String base, MarketplaceModels.SearchRequest req) {
        StringBuilder sb = new StringBuilder(base).append("/api/-/search?");
        sb.append("size=").append(req.size());
        sb.append("&offset=").append(req.offset());
        sb.append("&sortBy=").append(encode(req.sortBy().apiValue()));
        sb.append("&sortOrder=").append(encode(req.sortDirection().apiValue()));
        if (!req.query().isEmpty()) {
            sb.append("&query=").append(encode(req.query()));
        }
        if (!req.category().isEmpty() && !"All Categories".equalsIgnoreCase(req.category())) {
            sb.append("&category=").append(encode(req.category()));
        }
        if (req.includeAllVersions()) {
            sb.append("&includeAllVersions=true");
        }
        return sb.toString();
    }

    private String buildExtensionUrl(
        String base,
        MarketplaceModels.ExtensionId id,
        MarketplaceTargetPlatform targetPlatform,
        String version
    ) {
        StringBuilder sb = new StringBuilder(base)
            .append("/api/")
            .append(encode(id.namespace()))
            .append('/')
            .append(encode(id.name()));
        boolean hasTarget = targetPlatform != null
            && targetPlatform != MarketplaceTargetPlatform.UNIVERSAL
            && targetPlatform != MarketplaceTargetPlatform.UNKNOWN;
        if (hasTarget) {
            sb.append('/').append(encode(targetPlatform.id()));
        }
        if (version != null && !version.isBlank()) {
            sb.append('/').append(encode(version.trim()));
        }
        return sb.toString();
    }

    private MarketplaceModels.SearchResponse parseSearchJson(
        MarketplaceModels.SearchRequest req,
        String rawJson,
        boolean fromCache,
        Instant fetchedAt,
        MarketplaceModels.RegistryError fallbackWarningError
    ) throws Exception {
        JsonNode root = MAPPER.readTree(rawJson);
        if (root == null || !root.isObject()) {
            throw new IllegalArgumentException("Expected JSON object from /api/-/search.");
        }
        if (root.has("error") && !root.get("error").asText("").isBlank()) {
            return new MarketplaceModels.SearchResponse(
                req, List.of(), new MarketplaceModels.Pagination(req.offset(), req.size(), 0),
                fromCache, fetchedAt,
                new MarketplaceModels.RegistryError(
                    MarketplaceModels.ErrorCategory.CLIENT_ERROR, 400, 0,
                    root.get("error").asText(), false
                )
            );
        }

        MarketplaceTargetPlatform host = MarketplaceTargetPlatform.detectHostPlatform();
        int offset = root.path("offset").asInt(req.offset());
        int totalSize = root.path("totalSize").asInt(0);
        List<MarketplaceModels.ExtensionSummary> items = new ArrayList<>();
        JsonNode extArr = root.get("extensions");
        if (extArr != null && extArr.isArray()) {
            for (JsonNode node : extArr) {
                if (node.isObject()) {
                    try {
                        items.add(parseExtensionSummary(node, host));
                    } catch (IllegalArgumentException ignored) {
                        // Skip malformed registry entry cleanly without crashing whole search
                    }
                }
            }
        }
        return new MarketplaceModels.SearchResponse(
            req,
            items,
            new MarketplaceModels.Pagination(offset, req.size(), Math.max(totalSize, offset + items.size())),
            fromCache,
            fetchedAt,
            fallbackWarningError
        );
    }

    private MarketplaceModels.ExtensionSummary parseExtensionSummary(
        JsonNode node,
        MarketplaceTargetPlatform hostPlatform
    ) {
        String ns = node.path("namespace").asText("");
        String name = node.path("name").asText("");
        MarketplaceModels.ExtensionId id = new MarketplaceModels.ExtensionId(ns, name);
        String displayName = textOr(node.get("displayName"), id.name());
        String description = textOr(node.get("description"), "");
        String version = textOr(node.get("version"), "");
        MarketplaceTargetPlatform target = MarketplaceTargetPlatform.parse(textOr(node.get("targetPlatform"), "universal"));
        long downloadCount = node.path("downloadCount").asLong(0L);
        Double averageRating = node.has("averageRating") && node.get("averageRating").isNumber()
            ? node.get("averageRating").asDouble() : null;
        Integer reviewCount = node.has("reviewCount") && node.get("reviewCount").isInt()
            ? node.get("reviewCount").asInt() : null;
        String timestamp = textOr(node.get("timestamp"), "");
        boolean verified = node.path("verified").asBoolean(false);
        boolean deprecated = node.path("deprecated").asBoolean(false);
        String replacementId = parseReplacementId(node.get("replacement"));
        List<String> categories = parseStringList(node.get("categories"));
        Map<String, String> allVersions = parseStringMap(node.get("allVersions"));
        MarketplaceModels.PackageAssets assets = parseAssets(node.get("files"), textOr(node.get("iconUrl"), ""));
        String iconUrl = !assets.iconUrl().isBlank() ? assets.iconUrl() : textOr(node.get("iconUrl"), "");

        MarketplaceModels.CompatibilityAssessment compat = MarketplaceCompatibilityHelper.assessPreliminary(
            target, hostPlatform, deprecated, replacementId);

        return new MarketplaceModels.ExtensionSummary(
            id,
            displayName,
            description,
            version,
            target,
            iconUrl,
            downloadCount,
            averageRating,
            reviewCount,
            timestamp,
            categories,
            verified,
            deprecated,
            replacementId,
            allVersions,
            assets,
            compat
        );
    }

    private MarketplaceModels.ExtensionVersion parseExtensionVersion(JsonNode node) {
        String version = textOr(node.get("version"), "");
        MarketplaceTargetPlatform target = MarketplaceTargetPlatform.parse(textOr(node.get("targetPlatform"), "universal"));
        String timestamp = textOr(node.get("timestamp"), "");
        boolean preRelease = node.path("preRelease").asBoolean(false);
        boolean verified = node.path("verified").asBoolean(false);
        boolean deprecated = node.path("deprecated").asBoolean(false);
        String replacement = parseReplacementId(node.get("replacement"));
        String license = textOr(node.get("license"), "");
        String homepage = textOr(node.get("homepage"), "");
        String repository = textOr(node.get("repository"), "");
        Map<String, String> engines = parseStringMap(node.get("engines"));
        List<String> deps = parseExtensionRefList(node.get("dependencies"));
        List<String> bundled = parseExtensionRefList(node.get("bundledExtensions"));
        MarketplaceModels.PackageAssets assets = parseAssets(node.get("files"), "");
        String sha256Hex = "";
        JsonNode downloads = node.get("downloads");
        if (downloads != null && downloads.isObject()) {
            sha256Hex = textOr(downloads.get("sha256"), "");
        }

        return new MarketplaceModels.ExtensionVersion(
            version,
            target,
            timestamp,
            preRelease,
            verified,
            deprecated,
            replacement,
            license,
            homepage,
            repository,
            engines,
            deps,
            bundled,
            assets,
            sha256Hex
        );
    }

    private List<MarketplaceModels.ExtensionVersion> buildVersionList(
        JsonNode root,
        MarketplaceModels.ExtensionVersion selectedVer
    ) {
        Map<String, MarketplaceModels.ExtensionVersion> byVersion = new LinkedHashMap<>();
        if (!selectedVer.version().isBlank()) {
            byVersion.put(selectedVer.version(), selectedVer);
        }

        JsonNode allVerNode = root.get("allVersions");
        if (allVerNode != null && allVerNode.isObject()) {
            allVerNode.fields().forEachRemaining(entry -> {
                String ver = entry.getKey() == null ? "" : entry.getKey().trim();
                if (!ver.isBlank() && !byVersion.containsKey(ver)) {
                    String apiUrl = entry.getValue().asText("");
                    boolean isLatestAlias = "latest".equalsIgnoreCase(ver) || "pre-release".equalsIgnoreCase(ver);
                    if (!isLatestAlias) {
                        byVersion.put(ver, new MarketplaceModels.ExtensionVersion(
                            ver,
                            MarketplaceTargetPlatform.UNIVERSAL,
                            "",
                            ver.contains("-"),
                            selectedVer.verifiedPublisher(),
                            selectedVer.deprecated(),
                            selectedVer.replacementId(),
                            selectedVer.license(),
                            selectedVer.homepageUrl(),
                            selectedVer.repositoryUrl(),
                            Map.of(),
                            List.of(),
                            List.of(),
                            new MarketplaceModels.PackageAssets("", "", apiUrl, "", "", "", ""),
                            ""
                        ));
                    }
                }
            });
        }

        List<MarketplaceModels.ExtensionVersion> sorted = new ArrayList<>(byVersion.values());
        sorted.sort((a, b) -> SemVerComparator.INSTANCE.compare(b.version(), a.version()));
        return sorted;
    }

    private static List<MarketplaceTargetPlatform> parseAvailablePlatforms(
        JsonNode root,
        MarketplaceTargetPlatform selectedPlatform
    ) {
        Set<MarketplaceTargetPlatform> platforms = new LinkedHashSet<>();
        if (selectedPlatform != null && selectedPlatform != MarketplaceTargetPlatform.UNKNOWN) {
            platforms.add(selectedPlatform);
        }
        JsonNode downloads = root.get("downloads");
        if (downloads != null && downloads.isObject()) {
            downloads.fieldNames().forEachRemaining(name -> {
                MarketplaceTargetPlatform parsed = MarketplaceTargetPlatform.parse(name);
                if (parsed != MarketplaceTargetPlatform.UNKNOWN) {
                    platforms.add(parsed);
                }
            });
        }
        JsonNode allTargets = root.get("allTargetPlatformVersions");
        if (allTargets != null && allTargets.isArray()) {
            for (JsonNode entry : allTargets) {
                JsonNode tps = entry.get("targetPlatforms");
                if (tps != null && tps.isArray()) {
                    for (JsonNode tp : tps) {
                        MarketplaceTargetPlatform parsed = MarketplaceTargetPlatform.parse(tp.asText(""));
                        if (parsed != MarketplaceTargetPlatform.UNKNOWN) {
                            platforms.add(parsed);
                        }
                    }
                }
            }
        }
        if (platforms.isEmpty()) {
            platforms.add(MarketplaceTargetPlatform.UNIVERSAL);
        }
        return List.copyOf(platforms);
    }

    private static MarketplaceModels.PackageAssets parseAssets(JsonNode filesNode, String fallbackIcon) {
        if (filesNode == null || !filesNode.isObject()) {
            return new MarketplaceModels.PackageAssets("", "", "", "", "", fallbackIcon, "");
        }
        return new MarketplaceModels.PackageAssets(
            textOr(filesNode.get("download"), ""),
            textOr(filesNode.get("sha256"), ""),
            textOr(filesNode.get("manifest"), ""),
            textOr(filesNode.get("readme"), ""),
            textOr(filesNode.get("changelog"), ""),
            textOr(filesNode.get("icon"), fallbackIcon),
            textOr(filesNode.get("license"), "")
        );
    }

    private static List<String> parseExtensionRefList(JsonNode node) {
        List<String> out = new ArrayList<>();
        if (node == null || !node.isArray()) {
            return out;
        }
        for (JsonNode item : node) {
            if (item.isTextual()) {
                String txt = item.asText("").trim();
                if (!txt.isEmpty()) {
                    out.add(txt);
                }
            } else if (item.isObject()) {
                String ns = textOr(item.get("namespace"), "");
                String ext = textOr(item.get("extension"), "");
                if (!ns.isEmpty() && !ext.isEmpty()) {
                    out.add((ns + "." + ext).toLowerCase(Locale.ROOT));
                }
            }
        }
        return out;
    }

    private static List<String> parseStringList(JsonNode node) {
        List<String> out = new ArrayList<>();
        if (node != null && node.isArray()) {
            for (JsonNode item : node) {
                String txt = item.asText("").trim();
                if (!txt.isEmpty()) {
                    out.add(txt);
                }
            }
        }
        return out;
    }

    private static Map<String, String> parseStringMap(JsonNode node) {
        Map<String, String> out = new LinkedHashMap<>();
        if (node != null && node.isObject()) {
            node.fields().forEachRemaining(e -> {
                if (e.getKey() != null && e.getValue() != null && e.getValue().isValueNode()) {
                    out.put(e.getKey(), e.getValue().asText(""));
                }
            });
        }
        return out;
    }

    private static String parseReplacementId(JsonNode replacementNode) {
        if (replacementNode == null || replacementNode.isNull()) {
            return "";
        }
        if (replacementNode.isObject()) {
            String ns = textOr(replacementNode.get("namespace"), "");
            String ext = textOr(replacementNode.get("extension"), "");
            if (!ns.isEmpty() && !ext.isEmpty()) {
                return ns + "." + ext;
            }
        }
        return textOr(replacementNode, "");
    }

    private static String textOr(JsonNode node, String fallback) {
        if (node == null || node.isNull() || node.isMissingNode()) {
            return fallback;
        }
        String raw = node.asText(fallback);
        return raw == null ? fallback : raw.trim();
    }

    private Duration effectiveTtl() {
        Duration d = cacheTtlSupplier.get();
        return (d == null || d.isNegative()) ? MarketplaceCacheRepository.DEFAULT_TTL : d;
    }

    private static boolean isCancelled(BooleanSupplier cancelRequested) {
        return cancelRequested != null && cancelRequested.getAsBoolean();
    }

    private static String encode(String value) {
        return URLEncoder.encode(value == null ? "" : value, StandardCharsets.UTF_8);
    }
}
