# RKCC Studio — Architecture (Milestone 07)

## 1. Module Isolation & Build Structure

RKCC Studio lives in `modules/studio/` as an independent Maven project (`rkcc.studio:rkcc-studio`) targeting Java 21 LTS. Legacy code under `src/java/editor/` and compiler modules such as `modules/boolean/` remain untouched.

## 2. Package Boundaries

| Package | Status | Key Types & Responsibility |
|---|---|---|
| `rkcc.studio.app` | Active | `StudioLauncher`, `StudioApplication` (multi-window + CLI workspace/file launch), `StudioMetadata`. |
| `rkcc.studio.editor` | Active | Engine-independent editing model & pure operations: `EditorSurface`, `DocumentModel` (shared sync + manual language override), `DocumentManager`, `LineEnding`, `LanguageMode`, `TextEditOperations`, `SearchEngine`. |
| `rkcc.studio.language` | Active | Extensible language system: `LanguageDefinition`, `LanguageRegistry`, `LanguageDetector`, `HighlightingService`, `LexicalHighlighters`, `CommentConfiguration`, `BracketConfiguration`, `LanguageConfiguration`, `BracketMatcher`, `AutoClosingEditHelper`, `FoldingEngine`, `StructureNavigator`, `SnippetRegistry`, `CodeSnippet`. |
| `rkcc.studio.ui.editor` | Active | `RichTextEditorSurface` adapting `CodeArea` with folding gutter, `StyleSpanMerger`, `CodeMinimap`, `EditorGuideCanvas`, `StickyScrollHeader`, and shared sync. |
| `rkcc.studio.ui` | Active | `MainShell`, `EditorWorkspacePane` & `EditorGroupPane` (split editor groups + shared `DocumentModel` tabs), `WelcomeView`, `ExtensionsHubView`, `SettingsView`. |
| `rkcc.studio.ui.components` | Active | `StudioLogo`, `ActionRowButton`, `ShortcutBadge`, `StatusBar` (clickable language mode selector), `FindReplaceBar`, `GoToLineBar`, `CommandPaletteOverlay`, `QuickFileSearchOverlay`, `LanguagePickerOverlay`, `SnippetPickerOverlay`, `BreadcrumbBar`, `FileIconProvider`. |
| `rkcc.studio.ui.layout` | Active | `WorkspaceHeader`, `StudioMenuBar`, `ActivityRail`, `SidebarPane`, `ExplorerTreeView`, `WorkspaceSearchPane`, `DeveloperDock`. |
| `rkcc.studio.ui.theme` | Active | `StudioTheme` tokens and `ThemeManager` external CSS loader. |
| `rkcc.studio.commands` | Active | `StudioCommands`, `StudioCommand`, `CommandRegistry`, `ShortcutManager` (centralized dispatch + chords + editor/explorer-scoped bindings). |
| `rkcc.studio.workspace` | Active | `WorkspaceModel`, `WorkspaceManager`, `WorkspaceService`, `FileSystemService`, `FileOperationService`, `FileTreeModel`, `FileWatcherService`, `FileDocumentData`, `WorkspaceSummary`, `RecentEntry`. |
| `rkcc.studio.search` | Active | `QuickFileSearchService` (`Ctrl+P` index & ranking), `WorkspaceSearchService` (background multi-file regex/glob search with cancellation). |
| `rkcc.studio.settings` | Active | `StudioSettings`, `EditorPreferences` (full font/line-spacing/minimap/folding/guides/sticky-scroll settings), `RecentProjectsStore`, `SessionState`, `SessionPersistenceService`. |
| `rkcc.studio.services` | Active | `ServiceRegistry`, `NotificationService` (real timestamped event log + status updates). |
| `rkcc.studio.extensions` | Active | `ExtensionDiscoveryService`, `ExtensionCaptureService`, `ExtensionInventoryRepository`, `ExtensionCompatibilityAnalyzer`, `ExtensionSecurityPolicy`, `ExtensionPackageValidator`, `ExtensionTransactionManager`, `ExtensionInstallationService`, `ExtensionLifecycleService`, `ExtensionActivationService`, `ExtensionDependencyResolver`, `ExtensionThemeMapper`, `ExtensionSnippetImporter`, `ExtensionLanguageImporter`, `ExtensionGrammarImporter`, `InstalledExtensionRegistry`, `InstalledExtensionRepository`, `ExtensionRegistry`, `ExtensionSearchService`, `VsixInspectionService`, `ExtensionStoragePaths`, `StudioExtensionContext`. |
| `rkcc.studio.marketplace` | Active | Open VSX integration layer: `MarketplaceModels`, `MarketplaceTargetPlatform`, `MarketplaceRegistryProvider`, `OpenVsxClient`, `MarketplaceHttpClient`, `MarketplaceCacheRepository`, `MarketplaceCompatibilityHelper`, `VsixDownloadService`, and `MarketplaceService`. |
| `rkcc.studio.ui.extensions` | Active | `ExtensionCardListCell`, `ExtensionDetailsPane`, `MarketplaceCardListCell`, `MarketplaceDetailsPane`, `MarketplaceIconLoader`, `MarketplaceMarkdownRenderer`, and `ExtensionInstallationPreviewDialog` (SHA-256 + dependency/compatibility/resource breakdown & lifecycle controls). |
| `rkcc.studio.compiler.*` | Active | `capabilities`, `diagnostics`, `artifacts`, `acceleration`, `optimization`, `benchmark`, `configuration`, `toolchain`, `execution` (`CompilerService`, `CompilerProcessManager`), and `provider` (`RkccJavaCompilerProvider`, `RkccBooleanProvider`, `StandardJavaProvider`). |
| `rkcc.studio.ui.compiler` | Active | `CompilerToolbar`, `CompilerExplorerPane`, `DeveloperDockCompilerTabs`, `CompilerDeveloperToolsPane`, and `NewJavaProjectDialog`. |
| `rkcc.studio.terminal` | Reserved | Planned future milestone PTY/process terminal integration (M06B ships non-PTY Command Console cleanly in `DeveloperDockCompilerTabs`). |
| `rkcc.studio.git` | Reserved | Planned future milestone JGit integration. |
| `rkcc.studio.neovim` | Reserved | Planned future Neovim RPC client integration (`EditorSurface` contract ready). |
| `rkcc.studio.diagnostics` | Reserved | Planned future milestone LSP4J protocol client diagnostics integration. |

## 3. Decoupling for Future Integrations

- **Neovim Readiness**: `DocumentModel`, `DocumentManager`, `TextEditOperations`, and `SearchEngine` have zero JavaFX node dependencies, and UI commands operate against `EditorSurface`, enabling an alternate Neovim-backed surface in future milestones without rewriting menus, tabs, or shortcuts.
- **Single-Path Command Execution**: Menus, keyboard shortcuts (`ShortcutManager`), right-click context menus, and `CommandPaletteOverlay` all invoke `CommandRegistry` using `StudioCommands` IDs so business logic is never duplicated.
- **Per-Document Undo Isolation**: Each open `DocumentModel` binds to its own `RichTextEditorSurface` with `UndoUtils.plainTextUndoManager`, preserving independent undo/redo stacks, caret offsets, and selections across tab switches and isolating search-highlight styling from undo history.
