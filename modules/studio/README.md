# RKCC Studio

RKCC Studio is a modular Java 21 / JavaFX desktop code editor built under `modules/studio/` as the next-generation editing environment for the RKCC project.

## Technology Stack

- **JDK**: Java 21 LTS
- **UI Toolkit**: JavaFX `21.0.8` (`javafx-base`, `javafx-graphics`, `javafx-controls`)
- **Code Surface**: RichTextFX `0.11.7` (`CodeArea`, `UndoUtils.plainTextUndoManager`, `LineNumberFactory`, `VirtualizedScrollPane`)
- **Vector Icons**: Ikonli `12.4.0` (`ikonli-javafx`, `ikonli-codicons-pack`)
- **Build & Launch**: Apache Maven (`javafx-maven-plugin` `0.0.8`)
- **JSON Processing**: Jackson Databind `2.19.2` (extension inventory & manifest inspection)
- **Extension Capture CLI**: Python 3 standard library script (`scripts/capture-vscode-extensions.py`)
- **Testing**: JUnit 5 (`junit-jupiter` `5.11.4`) + Python `unittest`
- **Theme**: External JavaFX CSS (`Midnight Violet`)

## Quick Start

Compile and run the full test suite from `modules/studio/`:

```powershell
cd modules/studio
mvn clean verify
```

Launch RKCC Studio:

```powershell
cd modules/studio
mvn javafx:run
```

## Milestone Summary

- **Milestone 01**: Legacy Swing editor review (`src/java/editor/`), isolated `modules/studio/` Maven setup, Midnight Violet theme, native `1440 x 900` window, Welcome screen, and basic file actions.
- **Milestone 02**: Complete 9-menu IDE bar, RichTextFX text editing engine (indentation, auto-indent, word wrap, line operations, comment toggling, zoom), native OS clipboard integration, per-document independent Undo/Redo, multi-tab management with dirty-state confirmation, UTF-8 file handling with line-ending preservation, inline Find & Replace + Go to Line, right-click editor context menu, centralized `CommandRegistry` + `ShortcutManager` (with `Ctrl+K, S` chord), Command Palette, Activity Rail + collapsible/resizable Sidebar & Developer Dock, Extensions Hub foundation, and dynamic Status Bar.
- **Milestone 03**: Intelligent multi-root workspace management (`WorkspaceManager`, `SessionPersistenceService`), lazy hierarchical `ExplorerTreeView` with context menus, real Java NIO file/folder operations (Recycle Bin trash + Windows filename validation + open-tab rebasing), internal & external drag-and-drop, debounced `FileWatcherService` reload/conflict handling, Quick File Search (`Ctrl+P`), background Workspace Text Search (`Ctrl+Shift+F`), dynamic `BreadcrumbBar`, Explorer keyboard bindings, and scoped `StudioExtensionContext`.
- **Milestone 04**: Extensible 17-language system (`LanguageRegistry`, `LanguageDetector`, `HighlightingService`, `LexicalHighlighters`, `SnippetRegistry`), Midnight Violet lexical syntax palette, lexical-aware smart bracket matching & auto-closing pairs, gutter code folding (brace, Python indentation, Markdown headings), interactive Canvas minimap, horizontal/vertical Split Editor Groups sharing synchronized `DocumentModel` state, Sticky Scroll headers, viewport visual guides (indent guides, column ruler, visible/trailing whitespace), searchable Language (`StatusBar` button) and Snippet (`Ctrl+Space`) pickers, and expanded persisted `SettingsView`.
- **Milestone 05**: VS Code extension discovery and metadata capture pipeline (`scripts/capture-vscode-extensions.py` supporting CLI, default, Insiders, custom dirs, JSON/CSV, filters, and duplicate version preservation), preliminary compatibility analyzer (`IMPORT_CANDIDATE`, `REQUIRES_HOST`, `INVALID`, etc.), hardened read-only VSIX inspector (`VsixInspectionService` with Zip Slip & zip-bomb limits), Jackson `ExtensionInventoryRepository`, async Java `ExtensionCaptureService` with cancellation & Java fallback, and functional Midnight Violet `ExtensionsHubView` with live search, sorting, filtering, manifest inspection, and user-specific extension storage (`%LOCALAPPDATA%\RKCCStudio\extensions`).
- **Milestone 06**: Hardened transactional `.vsix` installation and read-only local directory import (`ExtensionSecurityPolicy`, `ExtensionPackageValidator`, `ExtensionTransactionManager`, `ExtensionInstallationService`, `ExtensionLifecycleService`), persistent installed extension registry (`registry/installed-extensions.json`), startup recovery and active restoration, SemVer upgrades/downgrades/version switching, real declarative integration for VS Code Color Themes (`ExtensionThemeMapper` + `ThemeManager` with Midnight Violet fallback), Snippets (`ExtensionSnippetImporter`), Language Configurations (`ExtensionLanguageImporter` with live open-tab recalculation), validated TextMate grammar storage (`ExtensionGrammarImporter`), dependency/extension-pack inspection (`ExtensionDependencyResolver`), `ExtensionInstallationPreviewDialog`, lifecycle UI actions in `ExtensionsHubView` & `SettingsView`, and Menu/Command Palette/Sidebar integration.
- **Milestone 06B**: Compiler integration & team readiness workbench (`rkcc.studio.compiler.*`, `rkcc.studio.ui.compiler.*`) featuring `CompilerProvider` abstraction (`RkccJavaCompilerProvider`, `RkccBooleanProvider` for `modules/boolean`, `StandardJavaProvider` for JDK `javac`/`java`), Schema v1 capability handshake & `CompilerStageJsonExporter` JSON parsing, local toolchain detection (`ToolchainDetector`), two-tier portable `.rkcc-compiler.json` vs local developer overrides, safe `.rkcc-build` cleanup, async `ProcessBuilder` runner with `Stop` cancellation, `CompilerExplorerPane` (`Assembly`, `Tokens`, `AST`, `IR / Analysis`, `Artifacts`), Developer Dock compiler views (`Problems`, `Compiler Output`, `Command Console`, `Performance` BarChart, `Benchmarks` with warm-up/mean/median/stddev & CSV/JSON export), capability-gated Acceleration & Optimization UI contracts, `NewJavaProjectDialog`, `--compiler` CLI flag, and full team onboarding docs (`Ankit`, `Janesh`, `Jatin`, `Ayush`, `Riya`, `Krishna`).
- **Milestone 07**: Production-grade Open VSX Registry Marketplace integration (`rkcc.studio.marketplace`, `rkcc.studio.ui.extensions`) featuring `OpenVsxClient` (`/api/-/search`, versions, target platforms, README/Changelog/SHA-256), hardened `MarketplaceHttpClient` (`java.net.http.HttpClient`, TLS, HTTPS CDN redirects, `429 Retry-After`), atomic TTL disk cache (`MarketplaceCacheRepository`) with offline fallback, streamed `.vsix` downloads with SHA-256 digest checks (`VsixDownloadService`), dependency planning and SemVer update checks (`MarketplaceService`), script-free `MarketplaceMarkdownRenderer`, bounded raster `MarketplaceIconLoader`, and integrated `Marketplace` & `Updates` controls inside `ExtensionsHubView` and `SettingsView`.

## Documentation Index

- [Milestone 07 Final Report](docs/M07_FINAL_REPORT.md)
- [Milestone 07 Open VSX Architecture](docs/M07_OPENVSX_ARCHITECTURE.md)
- [Milestone 07 Testing Report](docs/M07_TESTING_REPORT.md)
- [Milestone 06B Final Report](docs/M06B_FINAL_REPORT.md)
- [Milestone 06B Compiler Architecture](docs/M06B_COMPILER_ARCHITECTURE.md)
- [Milestone 06B Compiler Integration](docs/M06B_COMPILER_INTEGRATION.md)
- [Milestone 06B Toolchain & Config](docs/M06B_TOOLCHAIN_CONFIGURATION.md)
- [Milestone 06B Compiler Explorer](docs/M06B_COMPILER_EXPLORER.md)
- [Milestone 06B Acceleration Infrastructure](docs/M06B_ACCELERATION_INFRASTRUCTURE.md)
- [Milestone 06B Optimization Infrastructure](docs/M06B_OPTIMIZATION_INFRASTRUCTURE.md)
- [Milestone 06B Performance Benchmarking](docs/M06B_PERFORMANCE_BENCHMARKING.md)
- [Milestone 06B JSON Integration Protocol](docs/M06B_INTEGRATION_PROTOCOL.md)
- [Milestone 06B Team Developer Guide](docs/M06B_COMPILER_DEVELOPER_GUIDE.md)
- [Milestone 06B Team Integration Matrix](docs/M06B_TEAM_INTEGRATION_MATRIX.md)
- [Milestone 06B Testing Report](docs/M06B_TESTING_REPORT.md)
- [Milestone 06B Known Limitations](docs/M06B_KNOWN_LIMITATIONS.md)
- [Milestone 06B Team Handover](docs/M06B_TEAM_HANDOVER.md)
- [Development Rules (`AGENTS.md`)](AGENTS.md)
- [VS Code Extension Architecture Research](docs/VSCODE_EXTENSION_RESEARCH.md)
- [Extension Capture Script Guide](docs/EXTENSION_CAPTURE.md)
- [Extension Installation & Lifecycle Guide](docs/EXTENSION_INSTALLATION.md)
- [Extension Architecture](docs/EXTENSION_ARCHITECTURE.md)
- [Extension Inventory Schema](docs/EXTENSION_INVENTORY_SCHEMA.md)
- [Extension Compatibility](docs/EXTENSION_COMPATIBILITY.md)
- [Extension Security & Trust Boundaries](docs/EXTENSION_SECURITY.md)
- [Language Support](docs/LANGUAGE_SUPPORT.md)
- [Syntax Highlighting](docs/SYNTAX_HIGHLIGHTING.md)
- [Editor Architecture & Neovim Readiness](docs/EDITOR_ARCHITECTURE.md)
- [Performance Report](docs/PERFORMANCE_REPORT.md)
- [Workspace Management & Explorer](docs/WORKSPACE_MANAGEMENT.md)
- [Feature Matrix](docs/FEATURE_MATRIX.md)
- [Keyboard Shortcuts](docs/KEYBOARD_SHORTCUTS.md)
- [Architecture](docs/ARCHITECTURE.md)
- [Existing Editor Review](docs/EXISTING_EDITOR_REVIEW.md)
- [UI Design System](docs/UI_DESIGN_SYSTEM.md)
- [Roadmap](docs/ROADMAP.md)
- [Progress](docs/PROGRESS.md)
- [Work Log](docs/WORK_LOG.md)
