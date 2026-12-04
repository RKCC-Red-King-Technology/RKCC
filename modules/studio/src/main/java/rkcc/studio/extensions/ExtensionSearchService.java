package rkcc.studio.extensions;

import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Search, filtering, and sorting engine over discovered extensions.
 */
public final class ExtensionSearchService {

    public enum Filter {
        ALL("All Extensions"),
        INSTALLED("Installed Extensions"),
        ENABLED("Enabled Extensions"),
        DISABLED("Disabled Extensions"),
        IMPORT_CANDIDATES("Import Candidates"),
        THEMES("Themes"),
        ICON_THEMES("Icon Themes"),
        SNIPPETS("Snippets"),
        LANGUAGES("Language Support"),
        GRAMMARS("Syntax Grammars"),
        REQUIRES_HOST("Requires Host"),
        UNSUPPORTED("Unsupported"),
        UNKNOWN("Unknown"),
        INVALID("Invalid Manifests");

        private final String displayLabel;

        Filter(String displayLabel) {
            this.displayLabel = displayLabel;
        }

        public String displayLabel() {
            return displayLabel;
        }
    }

    public enum SortOrder {
        NAME("Name (A–Z)"),
        PUBLISHER("Publisher (A–Z)"),
        VERSION("Version"),
        COMPATIBILITY("Compatibility");

        private final String displayLabel;

        SortOrder(String displayLabel) {
            this.displayLabel = displayLabel;
        }

        public String displayLabel() {
            return displayLabel;
        }
    }

    public List<ExtensionDescriptor> query(
        List<ExtensionDescriptor> source,
        String searchQuery,
        Filter filter,
        ExtensionSource.Kind sourceFilter,
        SortOrder sortOrder
    ) {
        return query(source, searchQuery, filter, sourceFilter, sortOrder, null);
    }

    public List<ExtensionDescriptor> query(
        List<ExtensionDescriptor> source,
        String searchQuery,
        Filter filter,
        ExtensionSource.Kind sourceFilter,
        SortOrder sortOrder,
        InstalledExtensionRegistry installedRegistry
    ) {
        Objects.requireNonNull(source, "source must not be null");
        String needle = searchQuery == null ? "" : searchQuery.trim().toLowerCase(Locale.ROOT);
        Filter effectiveFilter = filter == null ? Filter.ALL : filter;
        SortOrder effectiveSort = sortOrder == null ? SortOrder.NAME : sortOrder;

        return source.stream()
            .filter(ext -> matchesFilter(ext, effectiveFilter, installedRegistry))
            .filter(ext -> sourceFilter == null || ext.installationSource() == sourceFilter)
            .filter(ext -> needle.isEmpty() || matchesQuery(ext, needle))
            .sorted(comparatorFor(effectiveSort))
            .toList();
    }

    public boolean matchesFilter(ExtensionDescriptor ext, Filter filter) {
        return matchesFilter(ext, filter, null);
    }

    public boolean matchesFilter(
        ExtensionDescriptor ext,
        Filter filter,
        InstalledExtensionRegistry installedRegistry
    ) {
        var compat = ext.compatibility();
        var cats = compat.categories();
        var points = ext.manifest().detectedContributionPoints();
        var installedOpt = installedRegistry != null
            ? installedRegistry.findById(ext.extensionId())
            : java.util.Optional.<InstalledExtension>empty();

        return switch (filter) {
            case ALL -> true;
            case INSTALLED -> ext.installedInRkcc() || installedOpt.isPresent();
            case ENABLED -> installedOpt.map(InstalledExtension::enabled).orElse(false);
            case DISABLED -> installedOpt.map(i -> !i.enabled()).orElse(false);
            case IMPORT_CANDIDATES -> compat.state() == ExtensionStatus.CompatibilityState.IMPORT_CANDIDATE;
            case THEMES -> cats.contains(ExtensionStatus.CompatibilityCategory.THEME_CANDIDATE)
                || points.contains("themes");
            case ICON_THEMES -> cats.contains(ExtensionStatus.CompatibilityCategory.ICON_THEME_CANDIDATE)
                || points.contains("iconThemes") || points.contains("productIconThemes");
            case SNIPPETS -> cats.contains(ExtensionStatus.CompatibilityCategory.SNIPPET_CANDIDATE)
                || points.contains("snippets");
            case LANGUAGES -> cats.contains(ExtensionStatus.CompatibilityCategory.LANGUAGE_CONFIG_CANDIDATE)
                || cats.contains(ExtensionStatus.CompatibilityCategory.REQUIRES_LANGUAGE_SERVER)
                || points.contains("languages");
            case GRAMMARS -> cats.contains(ExtensionStatus.CompatibilityCategory.SYNTAX_GRAMMAR_CANDIDATE)
                || points.contains("grammars");
            case REQUIRES_HOST -> compat.state() == ExtensionStatus.CompatibilityState.REQUIRES_HOST;
            case UNSUPPORTED -> compat.state() == ExtensionStatus.CompatibilityState.UNSUPPORTED;
            case UNKNOWN -> compat.state() == ExtensionStatus.CompatibilityState.UNKNOWN
                || compat.state() == ExtensionStatus.CompatibilityState.DISCOVERED
                || compat.state() == ExtensionStatus.CompatibilityState.MANIFEST_VALID;
            case INVALID -> compat.state() == ExtensionStatus.CompatibilityState.INVALID
                || !ext.manifest().manifestValid();
        };
    }

    public boolean matchesQuery(ExtensionDescriptor ext, String needle) {
        ExtensionManifest m = ext.manifest();
        return containsIgnoreCase(m.displayName(), needle)
            || containsIgnoreCase(m.name(), needle)
            || containsIgnoreCase(m.extensionId(), needle)
            || containsIgnoreCase(m.publisher(), needle)
            || containsIgnoreCase(m.description(), needle)
            || containsIgnoreCase(ext.compatibility().primaryCategory().displayLabel(), needle)
            || containsIgnoreCase(ext.compatibility().state().displayLabel(), needle)
            || m.categories().stream().anyMatch(c -> containsIgnoreCase(c, needle))
            || m.keywords().stream().anyMatch(k -> containsIgnoreCase(k, needle))
            || m.detectedContributionPoints().stream().anyMatch(p -> containsIgnoreCase(p, needle));
    }

    private static Comparator<ExtensionDescriptor> comparatorFor(SortOrder sortOrder) {
        return switch (sortOrder) {
            case NAME -> Comparator
                .comparing((ExtensionDescriptor d) -> d.displayName().toLowerCase(Locale.ROOT))
                .thenComparing(d -> d.version().toLowerCase(Locale.ROOT));
            case PUBLISHER -> Comparator
                .comparing((ExtensionDescriptor d) -> d.publisher().toLowerCase(Locale.ROOT))
                .thenComparing(d -> d.displayName().toLowerCase(Locale.ROOT));
            case VERSION -> Comparator
                .comparing(ExtensionSearchService::compareVersionsReversed)
                .thenComparing(d -> d.displayName().toLowerCase(Locale.ROOT));
            case COMPATIBILITY -> Comparator
                .comparingInt((ExtensionDescriptor d) -> statePriority(d.compatibility().state()))
                .thenComparing(d -> d.displayName().toLowerCase(Locale.ROOT));
        };
    }

    private static String compareVersionsReversed(ExtensionDescriptor d) {
        String[] parts = d.version().split("[^0-9A-Za-z]+");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < Math.min(parts.length, 4); i++) {
            String p = parts[i];
            if (p.matches("\\d+")) {
                try {
                    long val = Math.min(999_999L, Long.parseLong(p));
                    sb.append(String.format("%06d.", 999_999L - val));
                    continue;
                } catch (NumberFormatException ignored) {
                    // Fallback below
                }
            }
            sb.append(p.toLowerCase(Locale.ROOT)).append('.');
        }
        return sb.toString();
    }

    private static int statePriority(ExtensionStatus.CompatibilityState state) {
        return switch (state) {
            case IMPORT_CANDIDATE -> 0;
            case MANIFEST_VALID -> 1;
            case REQUIRES_HOST -> 2;
            case DISCOVERED -> 3;
            case UNSUPPORTED -> 4;
            case UNKNOWN -> 5;
            case INVALID -> 6;
        };
    }

    private static boolean containsIgnoreCase(String value, String needle) {
        return value != null && value.toLowerCase(Locale.ROOT).contains(needle);
    }
}
