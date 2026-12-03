# RKCC Studio — Extension Architecture (Milestone 05)

## 1. End-to-End Discovery Pipeline

```mermaid
flowchart LR
    S1["VS Code CLI & Local Directories<br/>(Read-Only Sources)"] --> P["Python Capture Script<br/>(capture-vscode-extensions.py)"]
    P --> M["Manifest Extraction & NLS<br/>(package.json / package.nls.json)"]
    M --> C["Compatibility Analysis<br/>(Declarative vs. Host Requirements)"]
    C --> J["Versioned JSON Inventory<br/>(%LOCALAPPDATA%/RKCCStudio/extensions)"]
    J --> R["Java Extension Registry & Repository<br/>(Jackson Parsing & Search Service)"]
    R --> UI["RKCC Studio Extensions Hub<br/>(Cards, Filters & Safe VSIX Inspector)"]
```

---

## 2. Separated Java Components (`rkcc.studio.extensions`)

| Component | Responsibility |
|---|---|
| `ExtensionStatus`, `ExtensionSource`, `ExtensionContribution` | Enums, lifecycle state separation, pluggable `ExtensionSourceProvider`, and future compiler-hook contracts |
| `ExtensionManifest`, `ExtensionCompatibilityReport`, `ExtensionDescriptor`, `ExtensionInventory` | Immutable domain models matching Inventory Schema `1.0.0` |
| `ExtensionStoragePaths` | Platform-specific isolated directory structure (`inventories/`, `packages/`, `resources/`, `config/`, `temp/`, `installed/`) |
| `ExtensionCompatibilityAnalyzer` | Jackson untrusted `package.json` parser, path/URL sanitizer, and preliminary compatibility classification |
| `ExtensionRegistry` | Thread-safe in-memory index preserving multi-version extensions cleanly and separating captured vs. RKCC-installed entries |
| `ExtensionInventoryRepository` | Atomic Jackson JSON serialization & resilient malformed-record handling |
| `ExtensionSearchService` | Fast search across ID/name/publisher/description/category/contributions, filters, and sorting |
| `PythonEnvironmentDetector` & `ExtensionCaptureService` | Safe `ProcessBuilder` integration with timeouts, cancellation, stderr/stdout logging, and pure-Java fallback when Python is missing |
| `VsixInspectionService` | Hardened ZIP-stream VSIX manifest inspector with Zip Slip & zip-bomb guards |
| `ExtensionDiscoveryService` & `ExtensionCatalogService` | Unified facade coordinating persistence reload, async discovery, VSIX inspection, and Extensions Hub views |
| `StudioExtensionContext` | Permission-scoped API surface wrapping `LanguageRegistry`, `SnippetRegistry`, `CommandRegistry`, and read-only workspace/document snapshots |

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
