package rkcc.studio.marketplace;

import rkcc.studio.extensions.ExtensionCompatibilityReport;
import rkcc.studio.extensions.ExtensionContribution;
import rkcc.studio.extensions.ExtensionDescriptor;
import rkcc.studio.extensions.ExtensionManifest;
import rkcc.studio.extensions.ExtensionStatus;

import java.util.ArrayList;
import java.util.List;

/**
 * Maps remote Open VSX metadata and locally inspected VSIX manifests onto accurate compatibility
 * classifications without guessing support from extension names or descriptions.
 */
public final class MarketplaceCompatibilityHelper {

    private MarketplaceCompatibilityHelper() {
    }

    public static MarketplaceModels.CompatibilityAssessment assessPreliminary(
        MarketplaceTargetPlatform packagePlatform,
        MarketplaceTargetPlatform hostPlatform,
        boolean deprecated,
        String replacementId
    ) {
        MarketplaceTargetPlatform effectiveTarget = packagePlatform == null
            ? MarketplaceTargetPlatform.UNIVERSAL : packagePlatform;
        MarketplaceTargetPlatform effectiveHost = hostPlatform == null
            ? MarketplaceTargetPlatform.detectHostPlatform() : hostPlatform;

        if (!effectiveTarget.isCompatibleWithHost(effectiveHost)) {
            return new MarketplaceModels.CompatibilityAssessment(
                MarketplaceModels.CompatibilityLevel.PLATFORM_INCOMPATIBLE,
                false,
                "Published build targets " + effectiveTarget.displayName()
                    + ", which is incompatible with current host (" + effectiveHost.displayName() + ").",
                List.of(),
                List.of("Target platform " + effectiveTarget.id()),
                ExtensionStatus.CompatibilityState.UNSUPPORTED,
                null
            );
        }

        String depNote = deprecated
            ? (" Extension is marked deprecated by publisher"
                + (replacementId != null && !replacementId.isBlank() ? " (replacement: " + replacementId + ")." : "."))
            : "";
        return new MarketplaceModels.CompatibilityAssessment(
            MarketplaceModels.CompatibilityLevel.COMPATIBILITY_UNKNOWN,
            true,
            "Provisional: Open VSX search metadata excludes full package.json contributions; download & inspect VSIX to verify." + depNote,
            List.of(),
            List.of(),
            ExtensionStatus.CompatibilityState.UNKNOWN,
            null
        );
    }

    public static MarketplaceModels.CompatibilityAssessment fromInspectedDescriptor(
        ExtensionDescriptor descriptor,
        MarketplaceTargetPlatform packagePlatform,
        MarketplaceTargetPlatform hostPlatform
    ) {
        MarketplaceTargetPlatform effectiveTarget = packagePlatform == null
            ? MarketplaceTargetPlatform.UNIVERSAL : packagePlatform;
        MarketplaceTargetPlatform effectiveHost = hostPlatform == null
            ? MarketplaceTargetPlatform.detectHostPlatform() : hostPlatform;

        if (!effectiveTarget.isCompatibleWithHost(effectiveHost)) {
            return new MarketplaceModels.CompatibilityAssessment(
                MarketplaceModels.CompatibilityLevel.PLATFORM_INCOMPATIBLE,
                false,
                "Package targets " + effectiveTarget.displayName() + " and cannot run on " + effectiveHost.displayName() + ".",
                List.of(),
                List.of("Target platform " + effectiveTarget.id()),
                ExtensionStatus.CompatibilityState.UNSUPPORTED,
                descriptor != null ? descriptor.compatibility() : null
            );
        }

        if (descriptor == null || !descriptor.manifest().manifestValid()) {
            return new MarketplaceModels.CompatibilityAssessment(
                MarketplaceModels.CompatibilityLevel.UNSUPPORTED,
                false,
                "Package manifest (package.json) is missing or invalid.",
                List.of(),
                List.of("Invalid package.json manifest"),
                ExtensionStatus.CompatibilityState.INVALID,
                descriptor != null ? descriptor.compatibility() : null
            );
        }

        ExtensionManifest manifest = descriptor.manifest();
        ExtensionCompatibilityReport report = descriptor.compatibility();

        List<String> supported = new ArrayList<>();
        List<String> unsupported = new ArrayList<>();

        for (ExtensionContribution contrib : manifest.contributionSummaries()) {
            switch (contrib.kind()) {
                case THEME -> supported.add("Color Themes (" + contrib.itemCount() + ")");
                case SNIPPET -> supported.add("Code Snippets (" + contrib.itemCount() + ")");
                case LANGUAGE_CONFIGURATION -> supported.add("Language Definitions (" + contrib.itemCount() + ")");
                case SYNTAX_GRAMMAR -> supported.add("TextMate Grammars metadata-only (" + contrib.itemCount() + "; regex execution not active)");
                case DEBUGGER -> unsupported.add("Debug Adapters (" + contrib.itemCount() + ") - DAP pending future milestone");
                case ICON_THEME, PRODUCT_ICON_THEME -> unsupported.add(contrib.contributionPoint() + " (" + contrib.itemCount() + ") - icon themes not activated yet");
                default -> unsupported.add(contrib.contributionPoint() + " (" + contrib.itemCount() + ") - requires JS Extension Host / workbench APIs");
            }
        }

        boolean hasMainOrBrowser = manifest.hasExecutableEntryPoint();
        if (hasMainOrBrowser) {
            unsupported.add("Executable JS entry point (main/browser) - JS Extension Host unavailable");
        }

        boolean hasDebugger = report.categories().contains(ExtensionStatus.CompatibilityCategory.REQUIRES_DEBUG_ADAPTER);
        boolean hasLsp = report.categories().contains(ExtensionStatus.CompatibilityCategory.REQUIRES_LANGUAGE_SERVER);
        boolean hasNative = report.categories().contains(ExtensionStatus.CompatibilityCategory.REQUIRES_NATIVE_DEPENDENCY);
        boolean requiresHost = report.state() == ExtensionStatus.CompatibilityState.REQUIRES_HOST || hasMainOrBrowser;

        MarketplaceModels.CompatibilityLevel level;
        if (!supported.isEmpty() && unsupported.isEmpty() && !requiresHost && !hasNative) {
            level = MarketplaceModels.CompatibilityLevel.SUPPORTED_DECLARATIVE;
        } else if (!supported.isEmpty() && (!unsupported.isEmpty() || requiresHost || hasNative)) {
            level = MarketplaceModels.CompatibilityLevel.PARTIALLY_SUPPORTED;
        } else if (hasDebugger) {
            level = MarketplaceModels.CompatibilityLevel.REQUIRES_DEBUGGER;
        } else if (hasLsp) {
            level = MarketplaceModels.CompatibilityLevel.REQUIRES_LANGUAGE_SERVER;
        } else if (requiresHost) {
            level = MarketplaceModels.CompatibilityLevel.REQUIRES_JS_HOST;
        } else if (report.state() == ExtensionStatus.CompatibilityState.UNSUPPORTED || hasNative) {
            level = MarketplaceModels.CompatibilityLevel.UNSUPPORTED;
        } else if (!manifest.extensionPack().isEmpty()) {
            level = MarketplaceModels.CompatibilityLevel.PARTIALLY_SUPPORTED;
            supported.add("Extension Pack manifest (" + manifest.extensionPack().size() + " members)");
        } else {
            level = MarketplaceModels.CompatibilityLevel.COMPATIBILITY_UNKNOWN;
        }

        String explanation = report.explanation() + (!supported.isEmpty()
            ? " Supported declarative resources can be activated safely without running JS code."
            : "");
        return new MarketplaceModels.CompatibilityAssessment(
            level,
            false,
            explanation.trim(),
            supported,
            unsupported,
            report.state(),
            report
        );
    }
}
