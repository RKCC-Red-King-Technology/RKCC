package rkcc.studio.extensions;

import rkcc.studio.language.CodeSnippet;
import rkcc.studio.language.LanguageDefinition;
import rkcc.studio.language.LanguageRegistry;
import rkcc.studio.language.SnippetRegistry;
import rkcc.studio.ui.theme.ThemeManager;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Coordinates safe declarative contribution activation and deactivation across ThemeManager,
 * SnippetRegistry, LanguageRegistry, and grammar storage without ever executing extension code.
 */
public final class ExtensionActivationService {

    public record ContributedResourceDetail(
        String resourceType,
        String resourceName,
        String associatedLanguage,
        String validationStatus,
        String supportStatus,
        String activationStatus,
        String notes
    ) {
    }

    public record ActivationOutcome(
        InstalledExtensionStatus.ContributionActivationStatus activationStatus,
        InstalledExtension.ResourceCounts resourceCounts,
        List<ContributedResourceDetail> resourceDetails,
        List<String> unsupportedContributions,
        List<String> warnings
    ) {
    }

    private final ExtensionStoragePaths storagePaths;
    private final ThemeManager themeManager;
    private final SnippetRegistry snippetRegistry;
    private final LanguageRegistry languageRegistry;
    private final ExtensionThemeMapper themeMapper;
    private final ExtensionSnippetImporter snippetImporter;
    private final ExtensionLanguageImporter languageImporter;
    private final ExtensionGrammarImporter grammarImporter;

    private final Map<String, List<ContributedResourceDetail>> activeDetailsByExtId = new LinkedHashMap<>();
    private final Map<String, List<ExtensionGrammarImporter.ImportedGrammarDescriptor>> grammarsByExtId =
        new LinkedHashMap<>();

    public ExtensionActivationService(
        ExtensionStoragePaths storagePaths,
        ThemeManager themeManager,
        SnippetRegistry snippetRegistry,
        LanguageRegistry languageRegistry
    ) {
        this.storagePaths = Objects.requireNonNull(storagePaths, "storagePaths must not be null");
        this.themeManager = Objects.requireNonNull(themeManager, "themeManager must not be null");
        this.snippetRegistry = Objects.requireNonNull(snippetRegistry, "snippetRegistry must not be null");
        this.languageRegistry = Objects.requireNonNull(languageRegistry, "languageRegistry must not be null");
        this.themeMapper = new ExtensionThemeMapper(this.storagePaths);
        this.snippetImporter = new ExtensionSnippetImporter();
        this.languageImporter = new ExtensionLanguageImporter();
        this.grammarImporter = new ExtensionGrammarImporter(this.storagePaths);
    }

    public SnippetRegistry snippetRegistry() {
        return snippetRegistry;
    }

    public LanguageRegistry languageRegistry() {
        return languageRegistry;
    }

    public synchronized ActivationOutcome activateExtension(InstalledExtension extension) {
        Objects.requireNonNull(extension, "extension must not be null");
        String extKey = extension.extensionId().toLowerCase(Locale.ROOT);
        deactivateExtension(extKey);

        if (!extension.enabled()) {
            return new ActivationOutcome(
                InstalledExtensionStatus.ContributionActivationStatus.DISABLED,
                InstalledExtension.ResourceCounts.zero(),
                buildDisabledResourceDetails(extension),
                computeUnsupportedPoints(extension.manifest()),
                List.of("Extension is disabled; declarative contributions remain inactive.")
            );
        }

        List<ContributedResourceDetail> details = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        int themesCount = 0;
        int snippetsCount = 0;
        int languagesCount = 0;
        int grammarsCount = 0;

        try {
            var themeResult = themeMapper.parseAndRegisterThemes(extension, themeManager);
            warnings.addAll(themeResult.warnings());
            themesCount = themeResult.registeredThemes().size();
            for (ThemeManager.ThemeOption theme : themeResult.registeredThemes()) {
                details.add(new ContributedResourceDetail(
                    "Color Theme",
                    theme.displayName(),
                    "—",
                    "Valid (" + theme.paletteTokens().size() + " workbench + "
                        + theme.syntaxColors().size() + " syntax token(s))",
                    theme.unsupportedProperties().isEmpty() ? "Supported" : "Partially Supported",
                    "Active",
                    theme.unsupportedProperties().isEmpty()
                        ? "Selectable in Settings & Manage Extension Themes."
                        : theme.unsupportedProperties().size() + " VS Code color key(s) omitted safely."
                ));
            }

            var snippetResult = snippetImporter.parseAndRegisterSnippets(extension, snippetRegistry);
            warnings.addAll(snippetResult.warnings());
            snippetsCount = snippetResult.registeredSnippets().size();
            for (CodeSnippet snippet : snippetResult.registeredSnippets()) {
                details.add(new ContributedResourceDetail(
                    "Code Snippet",
                    snippet.prefix() + " — " + snippet.title(),
                    snippet.languageId(),
                    "Valid",
                    "Supported",
                    "Active",
                    "Available in Snippet Picker (Ctrl+Space)."
                ));
            }

            var langResult = languageImporter.parseAndRegisterLanguages(extension, languageRegistry);
            warnings.addAll(langResult.warnings());
            languagesCount = langResult.registeredLanguages().size();
            for (LanguageDefinition lang : langResult.registeredLanguages()) {
                details.add(new ContributedResourceDetail(
                    "Language Configuration",
                    lang.displayName() + " (" + lang.id() + ")",
                    lang.id(),
                    "Valid (" + lang.extensions().size() + " ext, " + lang.filenames().size() + " filename)",
                    "Supported",
                    "Active",
                    "Comments, bracket matching, and auto-closing pairs active."
                ));
            }

            var grammarResult = grammarImporter.inspectAndStoreGrammars(extension);
            warnings.addAll(grammarResult.warnings());
            grammarsCount = grammarResult.grammars().size();
            grammarsByExtId.put(extKey, grammarResult.grammars());
            for (var g : grammarResult.grammars()) {
                details.add(new ContributedResourceDetail(
                    "TextMate Grammar",
                    g.scopeName(),
                    g.languageId(),
                    "Stored (" + g.format() + ", " + g.patternCount() + " patterns)",
                    "Unsupported Execution",
                    "Metadata Only",
                    g.statusNote()
                ));
            }
        } catch (ExtensionOperationException ex) {
            deactivateExtension(extKey);
            warnings.add("Declarative activation failed: " + ex.getMessage());
            return new ActivationOutcome(
                InstalledExtensionStatus.ContributionActivationStatus.FAILED,
                InstalledExtension.ResourceCounts.zero(),
                details,
                computeUnsupportedPoints(extension.manifest()),
                warnings
            );
        }

        List<String> unsupported = computeUnsupportedPoints(extension.manifest());
        for (String u : unsupported) {
            details.add(new ContributedResourceDetail(
                "Host / Unsupported",
                u,
                "—",
                "Parsed",
                "Requires Host / Unsupported",
                "Inactive",
                "Requires VS Code Extension Host runtime (not executed in Milestone 06)."
            ));
        }

        int workingDeclarative = themesCount + snippetsCount + languagesCount;
        boolean hasHostLimitation = extension.manifest().hasExecutableEntryPoint()
            || !extension.manifest().activationEvents().isEmpty()
            || !unsupported.isEmpty()
            || grammarsCount > 0;

        InstalledExtensionStatus.ContributionActivationStatus status;
        if (workingDeclarative > 0 && !hasHostLimitation) {
            status = InstalledExtensionStatus.ContributionActivationStatus.ACTIVE;
        } else if (workingDeclarative > 0) {
            status = InstalledExtensionStatus.ContributionActivationStatus.PARTIALLY_ACTIVE;
        } else if (extension.compatibilityState() == ExtensionStatus.CompatibilityState.REQUIRES_HOST
            || extension.manifest().hasExecutableEntryPoint()) {
            status = InstalledExtensionStatus.ContributionActivationStatus.HOST_REQUIRED;
        } else if (!unsupported.isEmpty() || grammarsCount > 0) {
            status = InstalledExtensionStatus.ContributionActivationStatus.UNSUPPORTED;
        } else {
            status = InstalledExtensionStatus.ContributionActivationStatus.NONE;
        }

        activeDetailsByExtId.put(extKey, List.copyOf(details));
        return new ActivationOutcome(
            status,
            new InstalledExtension.ResourceCounts(themesCount, snippetsCount, languagesCount, grammarsCount),
            details,
            unsupported,
            warnings
        );
    }

    public synchronized void deactivateExtension(String extensionId) {
        if (extensionId == null || extensionId.isBlank()) {
            return;
        }
        String extKey = extensionId.trim().toLowerCase(Locale.ROOT);
        themeManager.unregisterThemesForExtension(extKey);
        snippetRegistry.unregisterExtensionSnippets(extKey);
        languageRegistry.unregisterExtensionLanguages(extKey);
        grammarsByExtId.remove(extKey);
        activeDetailsByExtId.remove(extKey);
    }

    public synchronized List<ContributedResourceDetail> resourceDetailsFor(InstalledExtension ext) {
        if (ext == null) {
            return List.of();
        }
        List<ContributedResourceDetail> active = activeDetailsByExtId.get(ext.extensionId().toLowerCase(Locale.ROOT));
        if (active != null && !active.isEmpty()) {
            return active;
        }
        return buildDisabledResourceDetails(ext);
    }

    public synchronized List<ExtensionGrammarImporter.ImportedGrammarDescriptor> grammarsFor(String extensionId) {
        if (extensionId == null || extensionId.isBlank()) {
            return List.of();
        }
        return grammarsByExtId.getOrDefault(extensionId.trim().toLowerCase(Locale.ROOT), List.of());
    }

    public static List<String> computeUnsupportedPoints(ExtensionManifest manifest) {
        List<String> unsupported = new ArrayList<>();
        if (manifest.mainEntryPoint() != null) {
            unsupported.add("JS Main Entry Point (" + manifest.mainEntryPoint() + ")");
        }
        if (manifest.browserEntryPoint() != null) {
            unsupported.add("Web Browser Entry Point (" + manifest.browserEntryPoint() + ")");
        }
        for (String pt : manifest.detectedContributionPoints()) {
            if (!"themes".equals(pt) && !"snippets".equals(pt) && !"languages".equals(pt)
                && !"grammars".equals(pt)) {
                unsupported.add("contributes." + pt);
            }
        }
        return Collections.unmodifiableList(unsupported);
    }

    private static List<ContributedResourceDetail> buildDisabledResourceDetails(InstalledExtension ext) {
        List<ContributedResourceDetail> list = new ArrayList<>();
        String actState = ext.enabled() ? "Inactive" : "Disabled";
        for (String pt : ext.manifest().detectedContributionPoints()) {
            String typeLabel = switch (pt) {
                case "themes" -> "Color Theme";
                case "snippets" -> "Code Snippet";
                case "languages" -> "Language Configuration";
                case "grammars" -> "TextMate Grammar";
                default -> "Host Contribution (" + pt + ")";
            };
            String support = switch (pt) {
                case "themes", "snippets", "languages" -> "Supported (When Enabled)";
                case "grammars" -> "Metadata Storage Only";
                default -> "Requires Host / Unsupported";
            };
            list.add(new ContributedResourceDetail(typeLabel, pt, "—", "Installed", support, actState, ""));
        }
        return list;
    }
}
