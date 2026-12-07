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

## Milestone 07 — Compiler Diagnostics, LSP, Terminal & Version Control (Planned)
- TextMate/Oniguruma runtime syntax highlighting engine (if desired alongside `LexicalHighlighters`), `JavaCompiler` diagnostics, LSP4J client integration (`Go to Definition`, `Go to References`, `Go to Symbol`), real OS PTY integrated terminal, JGit repository status, and multi-file `Replace in Files` preview.
- **Compiler-Centric Studio Visualizations (Proposed — Awaiting Supervisor Approval)**: Live lexer token inspection, AST visualization, IR/MLIR/LLVM optimization pass visualization, x86 assembly emission, CPU register/memory view, and `JavaCompiler` hook panels.

## Future Specialized Integrations (Pending — Not Yet Implemented)
- **Neovim RPC Integration (`rkcc.studio.neovim`)**: Embedded Neovim Msgpack-RPC integration leveraging `EditorSurface` / `DocumentModel` and pluggable `ExtensionSource`.
- **Permission-Scoped Extension Host**: Explicit sandboxed runtime if third-party JS execution is introduced in future milestones.
