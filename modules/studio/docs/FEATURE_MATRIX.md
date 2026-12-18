# RKCC Studio — Feature Matrix (Milestone 07)

Status legend:
- **IMPLEMENTED**: Complete, interactive, and verified in Milestones 01–04.
- **PARTIALLY IMPLEMENTED**: Core or single-level functionality works; advanced/multi-file scope planned in later milestones.
- **UI READY**: Interface, navigation, and honest empty/compatibility views exist; runtime backend planned in later milestones.
- **PENDING**: Not yet implemented; clearly disabled/annotated in UI.

| Area | Feature | Status | Target Milestone | Notes |
|---|---|---|---|---|
| **Application & Chrome** | Native Window (`1440x900`, min `1000x650`) | IMPLEMENTED | M01–M04 | `StageStyle.DECORATED`, High-DPI aware, bounds persisted |
| | Midnight Violet External CSS Theme & Syntax Palette | IMPLEMENTED | M01–M04 | Core UI tokens + 18 `syn-*` syntax token classes in `midnight-violet.css` |
| | Multi-Window (`New Window`), Full Screen (`F11`), Focus Mode | IMPLEMENTED | M02 | `StudioApplication.openNewWindow()` |
| **Menu Bar** | File Menu (New, Open, Add Folder, Recent, Save/As/All, Auto Save, Close, Exit) | IMPLEMENTED | M02/M03 | Multi-root `Add Folder to Workspace...`, `Ctrl+K, S` & `Ctrl+K, Ctrl+O` |
| | Edit Menu (Undo/Redo, Clipboard, Find/Replace, Find in Files, Comments, Snippets, Trim, Indent) | PARTIALLY IMPLEMENTED | M02–M05 | Line/Block comments, Snippets, Trim/Convert `IMPLEMENTED`; `Replace in Files` `PENDING` (M05) |
| | Selection Menu (All, Expand/Shrink, Duplicate, Move Up/Down, Delete Line, Insert Above/Below) | PARTIALLY IMPLEMENTED | M02/M04 | Multi-cursor (`Add Cursor Above/Below`, `Ctrl+D`, `Ctrl+Shift+L`) `PENDING` |
| | View Menu (Palette, Change Language, Rail/Dock, Split Right/Down, Minimap, Guides, Folding, Zoom) | IMPLEMENTED | M02–M04 | All M04 code views wired to `CommandRegistry` |
| | Go Menu (`Go to File`, `Go to Line`, `Jump to Matching Bracket`, `Switch Document`) | PARTIALLY IMPLEMENTED | M02–M05 | Bracket jump `IMPLEMENTED`; Symbol/Def/Refs/Nav Back-Fwd `PENDING` (M05) |
| | Run & Terminal Menus | IMPLEMENTED | M06B | Real `Compile`, `Run`, `Compile & Run`, `Stop`, `Clean`, `Rebuild`, `Benchmark`, `Command Console` & `Compiler Tools` |
| | Extensions Menu & Help Menu | IMPLEMENTED | M02/M05 | Real Extensions discovery/import/VSIX/directory/compatibility commands + Help dialogs |
| **Language & Syntax** | Extensible `LanguageRegistry` & 17-Language `LanguageDetector` | IMPLEMENTED | M04 | Extension, filename, shebang detection, manual override, `Plain Text` fallback |
| | Searchable Language Selector (`LanguagePickerOverlay`) | IMPLEMENTED | M04 | Clickable `StatusBar` language badge & `View > Change Language Mode...` |
| | Single-Pass Lexical Syntax Highlighting (`HighlightingService`) | IMPLEMENTED | M04 | Java, Python, C, C++, JS, TS, HTML, CSS, JSON, XML, MD, SQL, Bash, PS1, YAML, Properties |
| | Smart Bracket Matching, Unmatched Highlight, Depth Colorization & Auto-Closing | IMPLEMENTED | M04 | Lexical-aware (`BracketMatcher`, `AutoClosingEditHelper`) |
| **Advanced Editing** | Gutter Code Folding (`BRACE`, `INDENTATION`, `MARKDOWN_HEADING`) | IMPLEMENTED | M04 | Non-destructive RichTextFX `foldParagraphs`; preserves text, line numbers & Undo |
| | Interactive Canvas Minimap (`CodeMinimap`) | IMPLEMENTED | M04 | Syntax-colored overview, viewport lens click/drag, width & toggle preferences |
| | Horizontal & Vertical Split Editor Groups (`EditorGroupPane`) | IMPLEMENTED | M04 | Independent tabs & carets + synchronized shared `DocumentModel` editing |
| | Searchable Code Snippets (`SnippetRegistry` / `Ctrl+Space`) | IMPLEMENTED | M04 | Built-in Java, Python, C, C++, HTML snippets with placeholder selection |
| | Sticky Scroll (`StickyScrollHeader`) & Guides (`EditorGuideCanvas`) | IMPLEMENTED | M04 | Enclosing scope header, indent guides, column ruler, trailing/all whitespace |
| | Multi-Cursor Editing (`Add Cursor Above/Below`, `Ctrl+D`, `Ctrl+Shift+L`) | PENDING | Future | RichTextFX `0.11.7` single-caret `CaretSelectionBind` limitation |
| **Workspace & Search** | Multi-Root Explorer, Real NIO File Ops, DnD, `FileWatcherService`, `BreadcrumbBar` | IMPLEMENTED | M03 | Lazy tree, Recycle Bin trash, Windows validation, reload/conflict prompts |
| | `QuickFileSearchOverlay` (`Ctrl+P`) & `WorkspaceSearchPane` (`Ctrl+Shift+F`) | IMPLEMENTED | M03 | Fuzzy quick open + background regex/glob text search |
| **Settings & Future** | Session & Full Editor Preferences Persistence (`SessionPersistenceService`) | IMPLEMENTED | M03/M04 | Saves layout, workspace, open files, fonts, minimap, folding, guides + `Restore Defaults` |
| **Extensions & Capture** | Python VS Code Extension Capture Script (`capture-vscode-extensions.py`) | IMPLEMENTED | M05 | CLI (`--source`, `--output`, `--format`, `--dry-run`, `--include/exclude`), NLS, duplicate versions, JSON/CSV |
| | Preliminary Extension Compatibility Analyzer (`ExtensionCompatibilityAnalyzer`) | IMPLEMENTED | M05 | Separates `DISCOVERED`, `MANIFEST_VALID`, `IMPORT_CANDIDATE`, `REQUIRES_HOST`, `UNSUPPORTED`, `UNKNOWN`, `INVALID` |
| | Hardened Read-Only `.vsix` Archive Inspector (`VsixInspectionService`) | IMPLEMENTED | M05 | Zip Slip, absolute path, entry/size/ratio bounds, malformed ZIP/JSON, executable artifact audit |
| | Functional `ExtensionsHubView`, Cards, Filters, Sorting & Manifest Inspector | IMPLEMENTED | M05–M06 | Async discovery, Installed/Enabled/Disabled filters, inline lifecycle actions, counters, preview dialog |
| | Secure VSIX Install, Local Import, Lifecycle, Rollback & Version Switching | IMPLEMENTED | M06 | `ExtensionPackageValidator`, `ExtensionTransactionManager`, SemVer upgrades/downgrades, dependency check |
| | Declarative Resource Integration (`themes`, `snippets`, `languages`, `grammars`) | PARTIALLY IMPLEMENTED | M06 | Themes/Snippets/Languages active + removable; TextMate `.tmLanguage.json` validated & stored (`executionSupported=false`) |
| | Settings Color Theme Selector & Extension Preference Persistence | IMPLEMENTED | M06 | Live ThemeManager dropdown + `Restore Midnight Violet` + persisted `session.properties` |
| | VS Code JS Extension Host Runtime & TextMate Grammar Engine | PENDING | Future | Never executed in M06; clearly flagged `REQUIRES_EXTENSION_HOST` / `GRAMMAR_STORAGE_ONLY` |
| | `StudioExtensionContext` (Language, Snippet, Command & Read-Only Workspace API) | IMPLEMENTED / EXTENSIBLE | M03–M05 | Scoped registration + future compiler visualization hook descriptors |
| **Compiler & Benchmarking** | `CompilerProvider` Registry (`StandardJava`, `RkccBoolean`, `RkccJava`) | IMPLEMENTED | M06B | Standard Java & `modules/boolean` functional locally; `modules/javacompiler` Schema v1 ready |
| | `CompilerExplorerPane` (`Assembly`, `Tokens`, `AST`, `IR / Analysis`, `Artifacts`) | IMPLEMENTED | M06B | Renders verified backend NASM + `--json` exports without duplicating frontend parsing |
| | Developer Dock (`Problems`, `Compiler Output`, `Command Console`, `Performance`, `Benchmarks`) | IMPLEMENTED | M06B | Clickable `Problems`, filtered logs, BarChart, warm-up/iterations, CSV/JSON export |
| | Capability-Gated Acceleration & Optimization Contracts | UI / CONTRACT READY | M06B | Disabled cleanly when unsupported; unlocks automatically via Schema v1 JSON handshake |
| | Portable `.rkcc-compiler.json` vs Local Overrides & Safe Cleanup | IMPLEMENTED | M06B | Machine-independent team config vs `~/.rkcc-studio/compiler-local.properties` |
| | Open VSX Registry Marketplace, Live Search, README & SHA-256 Downloads | IMPLEMENTED | M07 | `OpenVsxClient`, `MarketplaceCacheRepository` (TTL + offline fallback), `VsixDownloadService`, sanitized Markdown README/Changelog, raster icons, and Update checks |
| | Source Control (`JGit`), `LSP4J`, OS PTY Terminal, Neovim RPC | PENDING | M08–M15 | Planned in `ROADMAP.md`; not claimed until implemented |
