# RKCC Studio — Extension Contribution Compatibility (Milestone 05)

## 1. Compatibility Architecture Overview

```mermaid
flowchart LR
    Sources["VS Code Extension Sources<br/>(CLI / .vscode / Insiders / Custom Dir)"] --> Script["Capture Script<br/>(capture-vscode-extensions.py)"]
    Script --> Extract["Manifest Extraction<br/>(package.json + package.nls.json)"]
    Extract --> Analyze["Compatibility Analysis<br/>(ExtensionCompatibilityAnalyzer)"]
    Analyze --> Inventory["JSON Inventory v1.0.0<br/>(%LOCALAPPDATA%/RKCCStudio/extensions)"]
    Inventory --> Registry["Java Extension Registry<br/>(ExtensionInventoryRepository)"]
    Registry --> Hub["RKCC Studio Extensions Hub<br/>(Cards, Filters & Safe VSIX Inspector)"]
```

---

## 2. Explicit State vs. Category Separation

RKCC Studio separates discovery/manifest state from contribution category and never labels a detected contribution as active runtime support:

### States (`ExtensionStatus.CompatibilityState`)
- `DISCOVERED`: Identifier listed (e.g., via VS Code CLI) without a mapped local `package.json`.
- `MANIFEST_VALID`: Valid `package.json` with recognized metadata (e.g., pure extension pack).
- `IMPORT_CANDIDATE`: Pure declarative resources (`themes`, `iconThemes`, `productIconThemes`, `snippets`, `languages`, `grammars`) with zero executable JS entry points. Candidate for Milestone 06 import.
- `REQUIRES_HOST`: Declares `main`/`browser` JS entry points, imperative `activationEvents`, host-bound contributions (`commands`, `configuration`, `keybindings`, `views`, `menus`, `taskDefinitions`), LSP hints, DAP `debuggers`, or native binaries.
- `UNSUPPORTED`: Valid manifest whose declared contributions have no RKCC Studio importer or adapter.
- `UNKNOWN`: Valid manifest without recognized contributions or entry points.
- `INVALID`: Missing, unreadable, malformed, or schema-invalid `package.json`.

### Categories (`ExtensionStatus.CompatibilityCategory`)
- `THEME_CANDIDATE`, `ICON_THEME_CANDIDATE`, `SNIPPET_CANDIDATE`, `LANGUAGE_CONFIG_CANDIDATE`, `SYNTAX_GRAMMAR_CANDIDATE`
- `REQUIRES_JS_EXTENSION_HOST`, `REQUIRES_LANGUAGE_SERVER`, `REQUIRES_DEBUG_ADAPTER`, `REQUIRES_NATIVE_DEPENDENCY`
- `MIXED_CONTRIBUTIONS`, `UNSUPPORTED`, `UNKNOWN`, `INVALID`

---

## 3. Verified Local VS Code Machine Capture Baseline

Running `capture-vscode-extensions.py --source auto --verbose` on the development machine against local VS Code `1.148.0` (`45` CLI entries + `47` local directories):
- **Total Discovered**: `47` valid extension packages (`1` preserved multi-version duplicate: `openai.chatgpt@26.1106.51428` and `26.1120.50957`)
- **Declarative Import Candidates (`IMPORT_CANDIDATE`)**: `3` (`ms-vscode.cpptools-themes@2.0.0`, `mikestead.dotenv@1.0.1`, `onecentlin.laravel5-snippets@1.19.1`)
- **Host Runtime Required (`REQUIRES_HOST`)**: `43` (e.g. `ms-python.python`, `ms-vscode.cpptools`, `anthropic.claude-code`, `github.copilot-chat`, `dbaeumer.vscode-eslint`, `esbenp.prettier-vscode`)
- **Manifest Valid (`MANIFEST_VALID`)**: `1` (`onecentlin.laravel-extension-pack@1.3.0`)
- **Installed Inside RKCC Studio**: `0` (honestly disabled pending Milestone 06 declarative importer & future Extension Host)
