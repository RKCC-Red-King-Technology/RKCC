package rkcc.studio.services;

import rkcc.studio.commands.CommandRegistry;
import rkcc.studio.commands.ShortcutManager;
import rkcc.studio.compiler.execution.CompilerService;
import rkcc.studio.editor.DocumentManager;
import rkcc.studio.extensions.ExtensionCatalogService;
import rkcc.studio.extensions.ExtensionDiscoveryService;
import rkcc.studio.extensions.ExtensionStoragePaths;
import rkcc.studio.extensions.StudioExtensionContext;
import rkcc.studio.language.HighlightingService;
import rkcc.studio.language.LanguageDetector;
import rkcc.studio.language.LanguageRegistry;
import rkcc.studio.language.SnippetRegistry;
import rkcc.studio.marketplace.MarketplaceCacheRepository;
import rkcc.studio.marketplace.MarketplaceHttpClient;
import rkcc.studio.marketplace.MarketplaceService;
import rkcc.studio.marketplace.OpenVsxClient;
import rkcc.studio.marketplace.VsixDownloadService;
import rkcc.studio.search.QuickFileSearchService;
import rkcc.studio.search.WorkspaceSearchService;
import rkcc.studio.settings.EditorPreferences;
import rkcc.studio.settings.RecentProjectsStore;
import rkcc.studio.settings.SessionPersistenceService;
import rkcc.studio.settings.StudioSettings;
import rkcc.studio.ui.theme.ThemeManager;
import rkcc.studio.workspace.FileOperationService;
import rkcc.studio.workspace.WorkspaceManager;
import rkcc.studio.workspace.WorkspaceService;

import java.util.Objects;

/**
 * Lightweight dependency container wiring non-UI services for RKCC Studio.
 */
public final class ServiceRegistry {

    private final StudioSettings settings;
    private final EditorPreferences preferences;
    private final RecentProjectsStore recentProjectsStore;
    private final SessionPersistenceService sessionPersistenceService;
    private final WorkspaceService workspaceService;
    private final WorkspaceManager workspaceManager;
    private final FileOperationService fileOperationService;
    private final QuickFileSearchService quickFileSearchService;
    private final WorkspaceSearchService workspaceSearchService;
    private final DocumentManager documentManager;
    private final CommandRegistry commandRegistry;
    private final ShortcutManager shortcutManager;
    private final ExtensionCatalogService extensionCatalogService;
    private final StudioExtensionContext extensionContext;
    private final NotificationService notificationService;
    private final ThemeManager themeManager;
    private final LanguageRegistry languageRegistry;
    private final LanguageDetector languageDetector;
    private final HighlightingService highlightingService;
    private final SnippetRegistry snippetRegistry;
    private final CompilerService compilerService;
    private final MarketplaceService marketplaceService;

    public ServiceRegistry(
        StudioSettings settings,
        RecentProjectsStore recentProjectsStore,
        WorkspaceService workspaceService,
        CommandRegistry commandRegistry,
        ThemeManager themeManager
    ) {
        this(
            settings,
            new EditorPreferences(),
            recentProjectsStore,
            new SessionPersistenceService(),
            workspaceService,
            new WorkspaceManager(workspaceService),
            new FileOperationService(),
            new QuickFileSearchService(),
            new WorkspaceSearchService(),
            new DocumentManager(workspaceService),
            commandRegistry,
            new ShortcutManager(),
            new ExtensionCatalogService(new ExtensionDiscoveryService(
                ExtensionStoragePaths.defaultPaths(),
                Objects.requireNonNull(themeManager, "themeManager must not be null"),
                new SnippetRegistry(),
                new LanguageRegistry()
            )),
            new NotificationService(),
            themeManager
        );
    }

    public ServiceRegistry(
        StudioSettings settings,
        EditorPreferences preferences,
        RecentProjectsStore recentProjectsStore,
        SessionPersistenceService sessionPersistenceService,
        WorkspaceService workspaceService,
        WorkspaceManager workspaceManager,
        FileOperationService fileOperationService,
        QuickFileSearchService quickFileSearchService,
        WorkspaceSearchService workspaceSearchService,
        DocumentManager documentManager,
        CommandRegistry commandRegistry,
        ShortcutManager shortcutManager,
        ExtensionCatalogService extensionCatalogService,
        NotificationService notificationService,
        ThemeManager themeManager
    ) {
        this.settings = Objects.requireNonNull(settings, "settings must not be null");
        this.preferences = Objects.requireNonNull(preferences, "preferences must not be null");
        this.recentProjectsStore = Objects.requireNonNull(
            recentProjectsStore, "recentProjectsStore must not be null");
        this.sessionPersistenceService = Objects.requireNonNull(
            sessionPersistenceService, "sessionPersistenceService must not be null");
        this.workspaceService = Objects.requireNonNull(
            workspaceService, "workspaceService must not be null");
        this.workspaceManager = Objects.requireNonNull(
            workspaceManager, "workspaceManager must not be null");
        this.fileOperationService = Objects.requireNonNull(
            fileOperationService, "fileOperationService must not be null");
        this.quickFileSearchService = Objects.requireNonNull(
            quickFileSearchService, "quickFileSearchService must not be null");
        this.workspaceSearchService = Objects.requireNonNull(
            workspaceSearchService, "workspaceSearchService must not be null");
        this.documentManager = Objects.requireNonNull(
            documentManager, "documentManager must not be null");
        this.commandRegistry = Objects.requireNonNull(
            commandRegistry, "commandRegistry must not be null");
        this.shortcutManager = Objects.requireNonNull(
            shortcutManager, "shortcutManager must not be null");
        this.extensionCatalogService = Objects.requireNonNull(
            extensionCatalogService, "extensionCatalogService must not be null");
        this.notificationService = Objects.requireNonNull(
            notificationService, "notificationService must not be null");
        this.themeManager = Objects.requireNonNull(themeManager, "themeManager must not be null");
        LanguageRegistry langReg = extensionCatalogService.discoveryService().activationService() != null
            ? resolveSharedLanguageRegistry(extensionCatalogService) : new LanguageRegistry();
        this.languageRegistry = langReg;
        this.languageDetector = new LanguageDetector(this.languageRegistry);
        this.highlightingService = new HighlightingService();
        this.snippetRegistry = resolveSharedSnippetRegistry(extensionCatalogService);
        this.compilerService = new CompilerService();
        MarketplaceHttpClient marketplaceHttp = new MarketplaceHttpClient();
        ExtensionDiscoveryService discovery = extensionCatalogService.discoveryService();
        MarketplaceCacheRepository marketplaceCache = new MarketplaceCacheRepository(discovery.storagePaths());
        OpenVsxClient openVsx = new OpenVsxClient(
            marketplaceHttp,
            marketplaceCache,
            this.preferences::marketplaceRegistryUrl,
            () -> java.time.Duration.ofHours(this.preferences.marketplaceCacheTtlHours())
        );
        this.marketplaceService = new MarketplaceService(
            discovery,
            marketplaceHttp,
            marketplaceCache,
            openVsx,
            new VsixDownloadService(discovery.storagePaths(), marketplaceHttp)
        );
        this.extensionContext = new StudioExtensionContext(
            workspaceManager, documentManager, commandRegistry, this.languageRegistry, this.snippetRegistry);
    }

    public static ServiceRegistry createDefault() {
        StudioSettings settings = StudioSettings.defaults();
        RecentProjectsStore recentStore = new RecentProjectsStore(settings.maxRecentEntries());
        WorkspaceService workspaceService = new WorkspaceService(recentStore);
        CommandRegistry commandRegistry = new CommandRegistry();
        ThemeManager themeManager = new ThemeManager();
        return new ServiceRegistry(
            settings,
            recentStore,
            workspaceService,
            commandRegistry,
            themeManager
        );
    }

    public StudioSettings settings() {
        return settings;
    }

    public EditorPreferences preferences() {
        return preferences;
    }

    public RecentProjectsStore recentProjectsStore() {
        return recentProjectsStore;
    }

    public SessionPersistenceService sessionPersistenceService() {
        return sessionPersistenceService;
    }

    public WorkspaceService workspaceService() {
        return workspaceService;
    }

    public WorkspaceManager workspaceManager() {
        return workspaceManager;
    }

    public FileOperationService fileOperationService() {
        return fileOperationService;
    }

    public QuickFileSearchService quickFileSearchService() {
        return quickFileSearchService;
    }

    public WorkspaceSearchService workspaceSearchService() {
        return workspaceSearchService;
    }

    public StudioExtensionContext extensionContext() {
        return extensionContext;
    }

    public DocumentManager documentManager() {
        return documentManager;
    }

    public CommandRegistry commandRegistry() {
        return commandRegistry;
    }

    public ShortcutManager shortcutManager() {
        return shortcutManager;
    }

    public ExtensionCatalogService extensionCatalogService() {
        return extensionCatalogService;
    }

    public rkcc.studio.extensions.ExtensionDiscoveryService extensionDiscoveryService() {
        return extensionCatalogService.discoveryService();
    }

    public NotificationService notificationService() {
        return notificationService;
    }

    public ThemeManager themeManager() {
        return themeManager;
    }

    public LanguageRegistry languageRegistry() {
        return languageRegistry;
    }

    public LanguageDetector languageDetector() {
        return languageDetector;
    }

    public HighlightingService highlightingService() {
        return highlightingService;
    }

    public SnippetRegistry snippetRegistry() {
        return snippetRegistry;
    }

    public CompilerService compilerService() {
        return compilerService;
    }

    public MarketplaceService marketplaceService() {
        return marketplaceService;
    }

    private static LanguageRegistry resolveSharedLanguageRegistry(ExtensionCatalogService catalog) {
        return catalog.discoveryService().activationService().languageRegistry();
    }

    private static SnippetRegistry resolveSharedSnippetRegistry(ExtensionCatalogService catalog) {
        return catalog.discoveryService().activationService().snippetRegistry();
    }
}
