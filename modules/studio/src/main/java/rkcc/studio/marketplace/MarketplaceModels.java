package rkcc.studio.marketplace;

import rkcc.studio.extensions.ExtensionCompatibilityReport;
import rkcc.studio.extensions.ExtensionStatus;
import rkcc.studio.extensions.InstalledExtensionStatus;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Immutable domain models for Open VSX Registry discovery, metadata, package downloads,
 * compatibility assessment, progress reporting, caching, and update synchronization.
 */
public final class MarketplaceModels {

    private MarketplaceModels() {
    }

    public record ExtensionId(String namespace, String name) {
        public ExtensionId {
            namespace = sanitizeSegment(namespace, "namespace");
            name = sanitizeSegment(name, "name");
        }

        public static ExtensionId parse(String fullId) {
            Objects.requireNonNull(fullId, "fullId must not be null");
            String trimmed = fullId.trim();
            int dot = trimmed.indexOf('.');
            if (dot <= 0 || dot >= trimmed.length() - 1) {
                throw new IllegalArgumentException("Expected publisher.extension format, got: " + fullId);
            }
            return new ExtensionId(trimmed.substring(0, dot), trimmed.substring(dot + 1));
        }

        public String canonicalId() {
            return (namespace + "." + name).toLowerCase(Locale.ROOT);
        }

        @Override
        public String toString() {
            return canonicalId();
        }

        private static String sanitizeSegment(String value, String field) {
            if (value == null || value.isBlank()) {
                throw new IllegalArgumentException(field + " must not be blank");
            }
            String trimmed = value.trim();
            if (trimmed.contains("..") || trimmed.contains("/") || trimmed.contains("\\")) {
                throw new IllegalArgumentException("Unsafe characters in " + field + ": " + trimmed);
            }
            return trimmed;
        }
    }

    public enum OperationState {
        IDLE("Idle", false),
        RESOLVING_METADATA("Resolving metadata...", true),
        DOWNLOADING("Downloading VSIX package...", true),
        INSPECTING_PACKAGE("Inspecting VSIX archive...", true),
        CHECKING_COMPATIBILITY("Analyzing compatibility...", true),
        RESOLVING_DEPENDENCIES("Resolving dependencies...", true),
        AWAITING_CONFIRMATION("Awaiting user confirmation", false),
        INSTALLING("Installing extension...", false),
        ACTIVATING_RESOURCES("Activating supported resources...", false),
        INSTALLED("Installed", false),
        CANCELLED("Cancelled", false),
        FAILED("Failed", false);

        private final String label;
        private final boolean busy;

        OperationState(String label, boolean busy) {
            this.label = label;
            this.busy = busy;
        }

        public String label() {
            return label;
        }

        public boolean busy() {
            return busy;
        }
    }

    public record OperationProgress(
        OperationState state,
        String extensionId,
        String message,
        long bytesDownloaded,
        long totalBytes,
        boolean cancellable
    ) {
        public OperationProgress {
            state = state == null ? OperationState.IDLE : state;
            extensionId = extensionId == null ? "" : extensionId;
            message = message == null ? state.label() : message;
        }

        public double fractionOrIndeterminate() {
            if (state != OperationState.DOWNLOADING) {
                return state.busy() ? -1.0 : (state == OperationState.INSTALLED ? 1.0 : 0.0);
            }
            if (totalBytes <= 0 || bytesDownloaded < 0) {
                return -1.0;
            }
            return Math.min(1.0, (double) bytesDownloaded / totalBytes);
        }
    }

    public enum ErrorCategory {
        NETWORK("Network unreachable"),
        TIMEOUT("Request timed out"),
        RATE_LIMITED("Registry rate limited"),
        CLIENT_ERROR("Invalid request or not found"),
        SERVER_ERROR("Registry server error"),
        INVALID_RESPONSE("Malformed registry response"),
        SECURITY_BLOCKED("Blocked by security policy"),
        CANCELLED("Operation cancelled");

        private final String label;

        ErrorCategory(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    public record RegistryError(
        ErrorCategory category,
        int httpStatus,
        long retryAfterSeconds,
        String message,
        boolean recoverable
    ) {
        public RegistryError {
            category = category == null ? ErrorCategory.NETWORK : category;
            message = message == null ? category.label() : message;
        }
    }

    public record PackageAssets(
        String downloadUrl,
        String sha256Url,
        String manifestUrl,
        String readmeUrl,
        String changelogUrl,
        String iconUrl,
        String licenseUrl
    ) {
        public PackageAssets {
            downloadUrl = emptyIfNull(downloadUrl);
            sha256Url = emptyIfNull(sha256Url);
            manifestUrl = emptyIfNull(manifestUrl);
            readmeUrl = emptyIfNull(readmeUrl);
            changelogUrl = emptyIfNull(changelogUrl);
            iconUrl = emptyIfNull(iconUrl);
            licenseUrl = emptyIfNull(licenseUrl);
        }
    }

    public record ExtensionVersion(
        String version,
        MarketplaceTargetPlatform targetPlatform,
        String timestamp,
        boolean preRelease,
        boolean verifiedPublisher,
        boolean deprecated,
        String replacementId,
        String license,
        String homepageUrl,
        String repositoryUrl,
        Map<String, String> engines,
        List<String> dependencies,
        List<String> bundledExtensions,
        PackageAssets assets,
        String downloadSha256Hex
    ) {
        public ExtensionVersion {
            version = emptyIfNull(version);
            targetPlatform = targetPlatform == null ? MarketplaceTargetPlatform.UNIVERSAL : targetPlatform;
            timestamp = emptyIfNull(timestamp);
            replacementId = emptyIfNull(replacementId);
            license = emptyIfNull(license);
            homepageUrl = emptyIfNull(homepageUrl);
            repositoryUrl = emptyIfNull(repositoryUrl);
            engines = engines == null ? Map.of() : Map.copyOf(engines);
            dependencies = dependencies == null ? List.of() : List.copyOf(dependencies);
            bundledExtensions = bundledExtensions == null ? List.of() : List.copyOf(bundledExtensions);
            assets = assets == null ? new PackageAssets("", "", "", "", "", "", "") : assets;
            downloadSha256Hex = emptyIfNull(downloadSha256Hex);
        }
    }

    public enum CompatibilityLevel {
        SUPPORTED_DECLARATIVE("Supported Declarative", true),
        PARTIALLY_SUPPORTED("Partially Supported", true),
        REQUIRES_JS_HOST("Requires JS Host", false),
        REQUIRES_LANGUAGE_SERVER("Requires Language Server", false),
        REQUIRES_DEBUGGER("Requires Debugger", false),
        PLATFORM_INCOMPATIBLE("Platform Incompatible", false),
        UNSUPPORTED("Unsupported", false),
        COMPATIBILITY_UNKNOWN("Compatibility Unknown (Uninspected)", false);

        private final String displayLabel;
        private final boolean hasSupportedResources;

        CompatibilityLevel(String displayLabel, boolean hasSupportedResources) {
            this.displayLabel = displayLabel;
            this.hasSupportedResources = hasSupportedResources;
        }

        public String displayLabel() {
            return displayLabel;
        }

        public boolean hasSupportedResources() {
            return hasSupportedResources;
        }
    }

    public record CompatibilityAssessment(
        CompatibilityLevel level,
        boolean provisional,
        String summary,
        List<String> supportedContributions,
        List<String> unsupportedContributions,
        ExtensionStatus.CompatibilityState baseState,
        ExtensionCompatibilityReport inspectedReport
    ) {
        public CompatibilityAssessment {
            level = level == null ? CompatibilityLevel.COMPATIBILITY_UNKNOWN : level;
            summary = emptyIfNull(summary);
            supportedContributions = supportedContributions == null ? List.of() : List.copyOf(supportedContributions);
            unsupportedContributions = unsupportedContributions == null ? List.of() : List.copyOf(unsupportedContributions);
            baseState = baseState == null ? ExtensionStatus.CompatibilityState.UNKNOWN : baseState;
        }
    }

    public record ExtensionSummary(
        ExtensionId id,
        String displayName,
        String description,
        String version,
        MarketplaceTargetPlatform targetPlatform,
        String iconUrl,
        long downloadCount,
        Double averageRating,
        Integer reviewCount,
        String timestamp,
        List<String> categories,
        boolean verifiedPublisher,
        boolean deprecated,
        String replacementId,
        Map<String, String> allVersions,
        PackageAssets assets,
        CompatibilityAssessment preliminaryCompatibility
    ) {
        public ExtensionSummary {
            Objects.requireNonNull(id, "id must not be null");
            displayName = (displayName == null || displayName.isBlank()) ? id.name() : displayName;
            description = emptyIfNull(description);
            version = emptyIfNull(version);
            targetPlatform = targetPlatform == null ? MarketplaceTargetPlatform.UNIVERSAL : targetPlatform;
            iconUrl = emptyIfNull(iconUrl);
            timestamp = emptyIfNull(timestamp);
            categories = categories == null ? List.of() : List.copyOf(categories);
            replacementId = emptyIfNull(replacementId);
            allVersions = allVersions == null ? Map.of() : Map.copyOf(allVersions);
            assets = assets == null ? new PackageAssets("", "", "", "", "", iconUrl, "") : assets;
            preliminaryCompatibility = preliminaryCompatibility == null
                ? new CompatibilityAssessment(
                    CompatibilityLevel.COMPATIBILITY_UNKNOWN,
                    true,
                    "Provisional: package manifest has not been downloaded/inspected yet.",
                    List.of(),
                    List.of(),
                    ExtensionStatus.CompatibilityState.UNKNOWN,
                    null
                )
                : preliminaryCompatibility;
        }
    }

    public record ExtensionDetails(
        ExtensionSummary summary,
        ExtensionVersion selectedVersion,
        List<ExtensionVersion> versions,
        List<MarketplaceTargetPlatform> availablePlatforms,
        String readmeMarkdown,
        String changelogMarkdown,
        boolean readmeMissing,
        boolean changelogMissing,
        boolean fromCache,
        Instant fetchedAt
    ) {
        public ExtensionDetails {
            Objects.requireNonNull(summary, "summary must not be null");
            versions = versions == null ? List.of() : List.copyOf(versions);
            availablePlatforms = availablePlatforms == null ? List.of() : List.copyOf(availablePlatforms);
            readmeMarkdown = emptyIfNull(readmeMarkdown);
            changelogMarkdown = emptyIfNull(changelogMarkdown);
            fetchedAt = fetchedAt == null ? Instant.now() : fetchedAt;
        }
    }

    public enum SortBy {
        RELEVANCE("relevance", "Relevance"),
        DOWNLOAD_COUNT("downloadCount", "Downloads"),
        RATING("rating", "Rating"),
        TIMESTAMP("timestamp", "Recently Updated");

        private final String apiValue;
        private final String label;

        SortBy(String apiValue, String label) {
            this.apiValue = apiValue;
            this.label = label;
        }

        public String apiValue() {
            return apiValue;
        }

        public String label() {
            return label;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    public enum SortDirection {
        DESC("desc", "Descending"),
        ASC("asc", "Ascending");

        private final String apiValue;
        private final String label;

        SortDirection(String apiValue, String label) {
            this.apiValue = apiValue;
            this.label = label;
        }

        public String apiValue() {
            return apiValue;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    public enum CompatibilityFilter {
        ALL("All Results"),
        INSTALLED("Installed Only"),
        UPDATES_AVAILABLE("Updates Available"),
        SUPPORTED_OR_PARTIAL("Compatible / Partial"),
        REQUIRES_HOST("Requires Host"),
        UNSUPPORTED("Unsupported / Incompatible");

        private final String label;

        CompatibilityFilter(String label) {
            this.label = label;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    public record SearchRequest(
        String query,
        String category,
        SortBy sortBy,
        SortDirection sortDirection,
        MarketplaceTargetPlatform targetPlatform,
        int offset,
        int size,
        boolean includeAllVersions
    ) {
        public SearchRequest {
            query = emptyIfNull(query).trim();
            category = emptyIfNull(category).trim();
            sortBy = sortBy == null ? SortBy.RELEVANCE : sortBy;
            sortDirection = sortDirection == null ? SortDirection.DESC : sortDirection;
            offset = Math.max(0, offset);
            size = Math.max(1, Math.min(50, size));
        }

        public static SearchRequest defaults() {
            return new SearchRequest(
                "", "", SortBy.DOWNLOAD_COUNT, SortDirection.DESC,
                MarketplaceTargetPlatform.detectHostPlatform(), 0, 20, false
            );
        }
    }

    public record Pagination(int offset, int pageSize, int totalSize) {
        public boolean hasMore() {
            return offset + pageSize < totalSize;
        }
    }

    public record SearchResponse(
        SearchRequest request,
        List<ExtensionSummary> extensions,
        Pagination pagination,
        boolean fromCache,
        Instant fetchedAt,
        RegistryError error
    ) {
        public SearchResponse {
            extensions = extensions == null ? List.of() : List.copyOf(extensions);
            pagination = pagination == null ? new Pagination(0, extensions.size(), extensions.size()) : pagination;
            fetchedAt = fetchedAt == null ? Instant.now() : fetchedAt;
        }

        public boolean isSuccess() {
            return error == null;
        }
    }

    public record DownloadResult(
        Path tempVsixFile,
        long bytesDownloaded,
        String localSha256Hex,
        String expectedSha256Hex,
        boolean checksumVerified,
        String sourceUrl
    ) {
    }

    public record UpdateCandidate(
        ExtensionId id,
        String displayName,
        String installedVersion,
        String availableVersion,
        MarketplaceTargetPlatform targetPlatform,
        boolean preRelease,
        InstalledExtensionStatus.LifecycleState installedStatus,
        ExtensionVersion releaseMetadata
    ) {
    }

    public record CachedMetadata(
        String cacheKey,
        Instant fetchedAt,
        Instant expiresAt,
        boolean stale
    ) {
    }

    public record InstallRequest(
        ExtensionId extensionId,
        String version,
        MarketplaceTargetPlatform targetPlatform,
        boolean includeDependencies
    ) {
    }

    public record DependencyPlanNode(
        String extensionId,
        boolean alreadyInstalled,
        boolean extensionPackItem,
        boolean cycleDetected,
        CompatibilityLevel compatibility,
        String resolvedVersion,
        String statusNote
    ) {
    }

    private static String emptyIfNull(String s) {
        return s == null ? "" : s;
    }
}
