# RKCC Studio — Extension Contribution Compatibility (Milestones 05–06)

## 1. Compatibility & Activation Separation

```mermaid
flowchart LR
    Sources["VS Code Sources & .vsix"] --> Analyze["Preliminary Compatibility<br/>(ExtensionCompatibilityAnalyzer)"]
    Analyze --> Install["Validated Staging & Install<br/>(ExtensionInstallationService)"]
    Install --> Lifecycle["Installed Lifecycle State<br/>(INSTALLED / ENABLED / DISABLED / BROKEN)"]
    Lifecycle --> Act["Contribution Activation State<br/>(ACTIVE_DECLARATIVE / PARTIALLY_ACTIVE / REQUIRES_EXTENSION_HOST / FAILED)"]
```

---

## 2. Explicit State Classifications

RKCC Studio maintains strict honesty between **discovery compatibility**, **installation lifecycle**, and **runtime contribution activation**:

### Discovery Compatibility States (`ExtensionStatus.CompatibilityState`)
- `DISCOVERED`, `MANIFEST_VALID`, `IMPORT_CANDIDATE`, `REQUIRES_HOST`, `UNSUPPORTED`, `UNKNOWN`, `INVALID`

### Installed Activation States (`InstalledExtensionStatus.ContributionActivationStatus`)
- `ACTIVE_DECLARATIVE`: All declared contributions (`themes`, `snippets`, `languages`) validated and actively integrated into Studio registries.
- `PARTIALLY_ACTIVE`: Supported declarative subsets are active while stored TextMate grammars (`grammars`) or imperative host contributions remain inactive/unexecuted.
- `REQUIRES_EXTENSION_HOST`: Package installed into `installed/` for inspection, but its `main`/`browser`/command/LSP/DAP features require an unimplemented JS Extension Host (zero JS executed).
- `DISABLED`: Installed files retained on disk, all active contributions deactivated cleanly.
- `FAILED`: Stored package or manifest failed startup integrity verification.

---

## 3. Verified Capture & Integration Matrix

- **Local VS Code Baseline (`1.148.0`)**: `47` discovered extensions (`45` CLI + `47` directories), `3` pure `IMPORT_CANDIDATE` packages (`ms-vscode.cpptools-themes`, `mikestead.dotenv`, `onecentlin.laravel5-snippets`), `43` `REQUIRES_HOST`, `1` `MANIFEST_VALID` (`onecentlin.laravel-extension-pack`).
- **Declarative Milestone 06 Support**:
  - `themes` -> Active (`ThemeManager` CSS tokens + Midnight Violet fallback)
  - `snippets` -> Active (`SnippetRegistry` prefix/body expansion + uninstall cleanup)
  - `languages` -> Active (`LanguageRegistry` extensions/aliases/comments/brackets + open tab refresh)
  - `grammars` -> Validated & stored cleanly (`resources/grammars/`), `executionSupported = false` (no runtime TextMate engine in Milestone 06).
