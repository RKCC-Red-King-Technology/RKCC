package rkcc.studio.marketplace;

import java.util.List;
import java.util.function.BooleanSupplier;

/**
 * Pluggable extension registry provider contract decoupling marketplace services and UI from any
 * single remote registry implementation.
 */
public interface MarketplaceRegistryProvider {

    String id();

    String displayName();

    String baseUrl();

    List<String> supportedCategories();

    MarketplaceModels.SearchResponse search(
        MarketplaceModels.SearchRequest request,
        boolean forceRefresh,
        BooleanSupplier cancelRequested
    );

    MarketplaceModels.ExtensionDetails fetchDetails(
        MarketplaceModels.ExtensionId id,
        String preferredVersion,
        MarketplaceTargetPlatform targetPlatform,
        boolean fetchDocs,
        boolean forceRefresh,
        BooleanSupplier cancelRequested
    );

    MarketplaceModels.ExtensionVersion resolvePackageVersion(
        MarketplaceModels.ExtensionId id,
        String version,
        MarketplaceTargetPlatform targetPlatform,
        BooleanSupplier cancelRequested
    );
}
