# RKCC Studio — Development Roadmap

## Milestone 01 — Architecture Review & Desktop Foundation (Completed)
- Factual architecture review of `src/java/editor`.
- Isolated Maven module under `modules/studio/` (Java 21, JavaFX 21, RichTextFX, Ikonli, JUnit 5).
- Midnight Violet external CSS design system, vector logo, native `1440 x 900` window, and Welcome screen.

## Milestone 02 — Complete IDE Components & Functional Text Editing Engine (Completed)
- Complete 9-menu bar (`File`, `Edit`, `Selection`, `View`, `Go`, `Run`, `Terminal`, `Extensions`, `Help`) with honest planned-milestone labels on unavailable actions.
- RichTextFX editing engine (`RichTextEditorSurface`) decoupled behind `EditorSurface` with line numbers, current-line highlight, word wrap, Tab/Shift+Tab indentation, Enter auto-indent, line operations, comment toggling, and zoom.
- Native OS clipboard (`Cut`, `Copy`, `Paste`, `Select All`) and per-document independent Undo/Redo.
- Multi-tab management (`DocumentManager`, `EditorWorkspacePane`) with dirty indicators, cursor/selection preservation, and unsaved confirmation prompts.
- UTF-8 file I/O preserving `LF`/`CRLF`/`CR` line endings and stripping UTF-8 BOM cleanly.
- Inline Find & Replace, Go to Line, right-click context menu, dynamic Status Bar, Command Palette, Activity Rail, collapsible/resizable Sidebar & Developer Dock, Settings view, and Extensions Hub foundation.

## Milestone 03 — Advanced File Explorer & Intelligent Workspace Management (Completed)
- Multi-root workspace lifecycle (`WorkspaceModel`, `WorkspaceManager`, `Add/Remove Folder`, unsaved confirmation on workspace switch/close).
- Lazy hierarchical `ExplorerTreeView` with context menus, sorting, hidden-file toggle, file-type icons, active highlight, tooltips, keyboard navigation (`F2`, `Delete`, `Ctrl+C/X/V`, `F5`), and internal + external drag-and-drop.
- Real Java NIO `FileOperationService` with Windows filename validation, recursion/self-move guards, Recycle Bin deletion (`Desktop.moveToTrash`), and open-document path rebasing.
- Debounced `FileWatcherService` (`WatchService`) with safe reload and dirty-buffer conflict resolution.
- `QuickFileSearchOverlay` (`Ctrl+P`), background `WorkspaceSearchPane` (`Ctrl+Shift+F`), dynamic `BreadcrumbBar`, `SessionPersistenceService`, and scoped `StudioExtensionContext`.

## Milestone 04 — Advanced Code Editing, Syntax Highlighting & Extensible Language Support (Completed)
- Extensible `LanguageRegistry`, `LanguageDetector` (extension, filename, shebang, manual override, Plain Text fallback), `HighlightingService`, and `SnippetRegistry`.
- Fast single-pass `LexicalHighlighters` across 17 languages (`Java`, `Python`, `C`, `C++`, `JavaScript`, `TypeScript`, `HTML`, `CSS`, `JSON`, `XML`, `Markdown`, `SQL`, `Bash`, `PowerShell`, `YAML`, `Properties`, `Plain Text`) with Midnight Violet syntax palette and background stale-version cancellation.
- Smart bracket matching, pair depth colorization, jump-to-bracket, automatic bracket/quote closing, selection wrapping, and Backspace pair deletion.
- Language-aware indentation, line/block comments, delete/insert line operations, whitespace trimming, and tab/space indentation conversions.
- Real code folding (`Fold`/`Unfold` blocks & All across Brace, Indentation, and Markdown), interactive `CodeMinimap`, viewport `EditorGuideCanvas`, `StickyScrollHeader`, clickable Status Bar `LanguagePickerOverlay`, `SnippetPickerOverlay`, and horizontal/vertical Split Editor Groups sharing synchronized `DocumentModel` state.

## Milestone 05 — VS Code Extension Capture, Discovery & Compatibility Foundation (Completed)
- Standalone Python 3 stdlib capture script (`scripts/capture-vscode-extensions.py`) with CLI discovery, directory scanning, NLS localization resolution, duplicate/multi-version preservation, preliminary compatibility classification, and atomic JSON/CSV inventory emission.
- Hardened read-only VSIX archive inspector (`VsixInspectionService`), Jackson inventory persistence (`ExtensionInventoryRepository`), async Java capture orchestration with cancellation & Python-missing fallback (`ExtensionCaptureService`), and dedicated user extension storage (`%LOCALAPPDATA%\RKCCStudio\extensions`).
- Upgraded functional Midnight Violet `ExtensionsHubView` (`ExtensionCardListCell`, `ExtensionDetailsPane`, search/filtering/sorting, manifest inspection, commands/menus/sidebar integration).

## Milestone 06 — Secure Extension Installation, Declarative Resource Integration & Extension Lifecycle Management (Completed)
- Hardened untrusted VSIX archive validation & read-only local directory import (`ExtensionSecurityPolicy`, `ExtensionPackageValidator`, `ExtensionJsoncSupport`).
- Transactional staging, rollback backup, operation lock serialization, SemVer upgrades/downgrades/version switching, persistent `installed-extensions.json`, and startup recovery (`ExtensionTransactionManager`, `ExtensionInstallationService`, `ExtensionLifecycleService`).
- Real declarative integration for VS Code color themes (`ExtensionThemeMapper` + `ThemeManager` with Midnight Violet fallback), snippets (`ExtensionSnippetImporter`), language configurations (`ExtensionLanguageImporter` with live open-tab recalculation), and validated grammar storage (`ExtensionGrammarImporter`).
- Dependency/extension pack analyzer (`ExtensionDependencyResolver`), `ExtensionInstallationPreviewDialog`, full UI lifecycle actions, Settings Color Theme selector & preferences persistence.

## Milestone 06B — Compiler Integration, Acceleration/Optimization Contracts & Benchmarking (Completed)
- Modular `rkcc.studio.compiler.*` layer supporting `StandardJavaProvider`, `RkccBooleanProvider` (`modules/boolean`), and Schema v1 `RkccJavaCompilerProvider` (`modules/javacompiler`).
- Bounded `CompilerProcessManager` with `Stop` cancellation (`Shift+F6`), `ToolchainDetector`, `SafeBuildCleanupService`, `PortableCompilerConfigRepository`, and `JavaProjectTemplateService`.
- Full workbench UI: `CompilerToolbar`, `CompilerExplorerPane` (`Assembly`, `Tokens`, `AST`, `IR / Analysis`, `Artifacts`), `DeveloperDockCompilerTabs` (`Problems`, `Compiler Output`, `Command Console`, `Performance` BarChart, `Benchmarks` with warm-up/mean/median/stddev & CSV/JSON export), `CompilerDeveloperToolsPane`, `NewJavaProjectDialog`, and `--compiler` startup flag.
- Capability-gated Acceleration (Ankit) & Optimization (Janesh) contracts with `AssemblyComparison` diff view and complete 6-member team onboarding documentation.

## Milestone 07 — Production-Grade Open VSX Marketplace Integration (Completed)
- Hardened Open VSX REST integration (`OpenVsxClient`, `MarketplaceHttpClient`, `MarketplaceCacheRepository`, `VsixDownloadService`, `MarketplaceService`).
- Streamed bounded VSIX downloads with SHA-256 verification fed directly into M06's transactional `ExtensionInstallationService`.
- Integrated `Marketplace` & `Updates` workflows into `ExtensionsHubView` with `MarketplaceCardListCell`, `MarketplaceDetailsPane`, script-free `MarketplaceMarkdownRenderer`, bounded raster `MarketplaceIconLoader`, dependency/checksum preview, update checks, and Open VSX `SettingsView` preferences.

## Milestones 08–15 — Compiler Visualizers, Language Servers, Terminal, Git & Platform Extensions (Planned)
- **M08 — LSP4J Language Intelligence & TextMate Runtime**: Real `Go to Definition`, `Find References`, `Hover`, and Oniguruma TextMate grammar execution alongside `LexicalHighlighters`, plus Live IR/CFG/Memory visualizers.
- **M09 — Embedded Neovim RPC Runtime**: Connect Neovim Msgpack-RPC surface behind `EditorSurface` abstraction.
- **M10 — Full Interactive OS PTY Terminal**: Replace non-PTY Command Console with `Pty4J` interactive shell sessions and split terminals.
- **M11 — Source Control Integration (`JGit`) & Multi-File Replace**: Full `Git` diff gutters, staging, branching, and previewed `Replace in Files`.
- **M12 — Debug Adapter Protocol (DAP) & Stepping Debugger**: Breakpoints, stack frames, variable watch, and register inspection.
- **M13 — Permission-Scoped JS Extension Host**: Opt-in isolated runtime for VS Code JS extensions flagged `REQUIRES_EXTENSION_HOST`.
- **M14 — Advanced Compiler Hub & Telemetry Views**: Multi-pass visual timelines and deep static analysis inspection views.
- **M15 — Cross-Platform Native Packaging (`jpackage`) & Team CI Pipeline**: Signed installers for Windows/Linux/macOS with bundled RKCC toolchains.
