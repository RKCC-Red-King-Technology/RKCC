# RKCC Studio — Extension Architecture (Milestones 05–06)

## 1. End-to-End Discovery, Transactional Install & Activation Pipeline

```mermaid
flowchart LR
    S1["VS Code CLI, Local Folders & VSIX<br/>(Untrusted Read-Only Inputs)"] --> P["Capture Script & VSIX Inspector<br/>(M05 Read-Only Inventory)"]
    S1 --> VAL["Security Validator & Bounded JSONC<br/>(ExtensionPackageValidator / SecurityPolicy)"]
    VAL --> PLAN["Install Preview & Dependency Check<br/>(ExtensionInstallationPreviewDialog)"]
    PLAN --> TX["Transactional Staging & Rollback<br/>(ExtensionTransactionManager -> installed/)"]
    TX --> REG["Persistent Installed Registry<br/>(installed-extensions.json)"]
    REG --> ACT["Declarative Resource Activation<br/>(ThemeManager / SnippetRegistry / LanguageRegistry / Grammars)"]
    ACT --> UI["RKCC Studio Workbench<br/>(ExtensionsHubView, SettingsView & Live Editor)"]
```

---

## 2. Separated Java Components (`rkcc.studio.extensions`)

| Component | Responsibility |
|---|---|
| `ExtensionStatus`, `InstalledExtensionStatus`, `ExtensionSource`, `ExtensionContribution` | Separated compatibility vs. installed/activation states, pluggable sources, and future compiler-hook contracts |
| `ExtensionManifest`, `InstalledExtension`, `ExtensionDescriptor`, `ExtensionInventory`, `SemVerComparator` | Immutable models and SemVer ordering across captured and installed versions |
| `ExtensionStoragePaths` | Platform-specific isolated layout (`inventories/`, `registry/`, `installed/`, `resources/{themes,snippets,languages,grammars}`, `temp/`) |
| `ExtensionSecurityPolicy`, `ExtensionPackageValidator`, `ExtensionJsoncSupport`, `ExtensionOperationException` | Path traversal/UNC/ADS/reserved-name/symlink/JSON-depth (`<=32`)/size/ratio guards and bounded JSONC parser |
| `ExtensionCompatibilityAnalyzer` & `ExtensionDependencyResolver` | Manifest parsing, compatibility triage, `extensionDependencies` / `extensionPack` analysis, and cycle detection |
| `ExtensionRegistry`, `ExtensionInventoryRepository`, `InstalledExtensionRegistry`, `InstalledExtensionRepository` | Thread-safe in-memory state + atomic Jackson persistence for captured inventories and installed extensions |
| `ExtensionTransactionManager`, `ExtensionInstallationService`, `ExtensionLifecycleService` | Lock-serialized staging, backup promotion, rollback, abandoned-temp sweep, upgrade/downgrade/version switch, enable/disable/uninstall, and startup restore |
| `ExtensionThemeMapper`, `ExtensionSnippetImporter`, `ExtensionLanguageImporter`, `ExtensionGrammarImporter`, `ExtensionActivationService` | Safe declarative activation into `ThemeManager`, `SnippetRegistry`, `LanguageRegistry`, and validated grammar storage without script execution |
| `ExtensionSearchService`, `ExtensionCaptureService`, `VsixInspectionService`, `ExtensionDiscoveryService`, `ExtensionCatalogService`, `StudioExtensionContext` | Search/filter/sort, async Python discovery with Java fallback, read-only VSIX inspection, and scoped extension context API |

---

## 3. Pluggable Sources & Future Marketplace Policy

`ExtensionSource.ExtensionSourceProvider` decouples UI discovery from concrete ecosystems:
- **Implemented Now**: VS Code CLI (`VSCODE_CLI`), Local VS Code (`VSCODE_DEFAULT_DIR`), VS Code Insiders (`VSCODE_INSIDERS_DIR`), User Extension Directories (`USER_EXTENSIONS_DIR`), Safe VSIX Archives (`VSIX_PACKAGE`), and Imported Inventories (`IMPORTED_INVENTORY`).
- **Planned Future Sources**:
  - **Eclipse Open VSX (`OPEN_VSX_FUTURE`)**: Permitted REST API integration respecting Apache-2.0 registry rules and individual extension SPDX licenses (no Microsoft Marketplace scraping).
  - **Neovim Plugins (`NEOVIM_PLUGIN_FUTURE`)**: Local Neovim plugin metadata and Msgpack-RPC capabilities alongside `EditorSurface`.

---

## 4. Compiler-Centric Architecture Readiness (Proposed Enhancements)

In alignment with RKCC Studio's compiler-centric mission (and pending explicit supervisor approval in later milestones), `ExtensionContribution.CompilerExtensionHookDescriptor` and `StudioExtensionContext` keep cleanly typed extension points open for:
- Live lexer token and AST visualizers (`LanguageRegistry` token hooks).
- Compiler-stage diagnostics and `JavaCompiler` pass inspection.
- Intermediate Representation (IR), **MLIR**, and **LLVM** optimization pass viewers.
- Target **x86 assembly** emission, CPU register state, and memory visualization panels.

None of these advanced compiler visualizers are implemented or claimed during Milestone 05.
