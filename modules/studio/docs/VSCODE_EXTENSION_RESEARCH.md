# RKCC Studio — VS Code Extension Architecture Research (Milestone 05)

## 1. Research Objective & Scope

Before implementing extension discovery and metadata capture for RKCC Studio, we analyzed the actual structure of VS Code extensions (grounded in Microsoft's public VS Code extension documentation and locally installed extension manifests) alongside Neovim plugin architecture and the Eclipse Open VSX registry model.

The goal of this research is to establish clear engineering, security, and licensing boundaries so RKCC Studio captures real extension metadata honestly without assuming incompatible JavaScript runtimes work natively inside JavaFX.

---

## 2. VS Code Extension Package & Manifest Anatomy

A locally installed VS Code extension (under `%USERPROFILE%\.vscode\extensions\<publisher>.<name>-<version>[-<platform>]` on Windows or `~/.vscode/extensions/...` on Linux/macOS) or packaged `.vsix` archive (`extension/` inside ZIP) centers around `package.json`:

| Manifest Field | Purpose & Format | Security / Runtime Relevance |
|---|---|---|
| `name`, `publisher` | Combined canonical identifier `publisher.name` (lowercase normalized) | Must be treated as untrusted strings; validate against path traversal characters |
| `displayName`, `description`, `icon` | UI presentation fields; may contain `%key%` tokens resolved via `package.nls.json` | Do not fetch remote icons automatically; validate relative local icon paths |
| `version`, `engines.vscode` | Extension SemVer + minimum host API constraint (e.g., `^1.96.2`) | Multiple versions or platform-specific builds may coexist in the extensions directory |
| `license`, `repository`, `homepage`, `categories`, `keywords` | Licensing, upstream metadata, taxonomy (`Themes`, `Snippets`, `Programming Languages`, `Linters`, etc.) | External URLs must be scheme-validated (`https://` / `http://`) before opening |
| `main`, `browser` | JavaScript/TypeScript CommonJS/ESM bundle entry points (`./out/extension.js`, `./dist/browser.js`) | **Executable JS**: requires Node.js or Web Extension Host; never executed during RKCC discovery |
| `activationEvents` | Lazy startup triggers (`onLanguage:java`, `onCommand:...`, `onStartupFinished`, `workspaceContains:...`, `*`) | Informational trigger graph; indicates imperative JS lifecycle |
| `extensionDependencies`, `extensionPack` | Lists of required sibling `publisher.name` extensions or bundle packs | Requires dependency resolution across discovered inventory |
| `contributes` | Static JSON declarations of capabilities registered even before extension JS activates | Primary source for declarative resource analysis (`themes`, `languages`, `grammars`, `snippets`, etc.) |
| `scripts`, lifecycle hooks | Node/npm dev scripts (`vscode:prepublish`, `postinstall`, etc.) | **Never executed** by RKCC Studio during capture, inspection, or future import |

---

## 3. Declarative Contribution Points vs. Executable Runtime Features

VS Code separates declarative JSON contributions (`contributes`) from imperative runtime logic (`activate(context)`):

### Declarative Resources (Import Candidates in Future Milestones)
- **`contributes.themes`**: JSON/JSONC color theme definitions (`uiTheme`, `label`, `path` pointing to tokenColors + workbench color maps).
- **`contributes.iconThemes` / `contributes.productIconThemes`**: File icon & UI icon font mappings.
- **`contributes.languages` + configuration JSON**: Language IDs, extensions, filenames, aliases, and `language-configuration.json` (comments, brackets, auto-closing pairs, folding markers). Maps cleanly toward RKCC Studio's `LanguageDefinition` (`LanguageRegistry` from Milestone 04).
- **`contributes.grammars`**: TextMate `.tmLanguage.json` / `.plist` scopes (`scopeName`, `path`, `injectTo`) requiring an Oniguruma-compatible regex tokenizer adapter.
- **`contributes.snippets`**: JSON snippet tables (`prefix`, `body`, `description`) mapping closely to `SnippetRegistry` (`CodeSnippet`).

### Host / Protocol-Bound Features
- **`contributes.commands`, `menus`, `keybindings`, `views`, `viewsContainers`, `configuration`**: UI wiring declarations whose actual behavior typically invokes imperative handlers registered via `vscode.commands.registerCommand` inside `main`.
- **Extension Host Architecture**: VS Code runs extension JavaScript out-of-process in an isolated Node.js Extension Host connected to the UI workbench over a binary/JSON-RPC protocol (`vscode.*` API namespace: workspace, window, languages, debug, scm). JavaFX does **not** run Node.js `vscode.*` APIs natively.
- **Language Server Protocol (LSP)** (`vscode-languageclient` over stdio/pipes/sockets): Language extensions frequently spawn external language servers (`pylance`, `clangd`, `jdtls`, `intelephense`) managed by JS glue inside `main`. Future RKCC Studio support can integrate LSP servers directly from Java (`LSP4J`) independently of Node.js where server binaries/licenses permit.
- **Debug Adapter Protocol (DAP)** (`contributes.debuggers`): External debug adapter binaries orchestrated via extension host activation or explicit DAP transport.

---

## 4. VSIX Package Structure

A `.vsix` file is an Open Packaging Conventions (OPC) ZIP archive typically containing:
- `extension.vsixmanifest` (XML package identity, publisher, installation metadata, dependencies)
- `[Content_Types].xml`
- `extension/package.json` (+ `extension/package.nls*.json` and bundled extension payload files)

Because `.vsix` files are arbitrary ZIP archives from third parties, RKCC Studio treats them as **untrusted archives**: never extracting blindly, rejecting ZIP Slip (`..`), absolute paths, symlink entries, excessive entry counts, oversized entries, or zip-bomb compression ratios before reading `extension/package.json` directly from the archive stream.

---

## 5. VS Code Extensions vs. Neovim Plugins

RKCC Studio intentionally prepares a plugin-agnostic extension core rather than locking exclusively into VS Code idioms:

| Dimension | VS Code Extensions | Neovim Plugins |
|---|---|---|
| **Packaging & Metadata** | `package.json` + `.vsix` ZIP archive + `publisher.name` IDs | Git repos (`lazy.nvim`/`pack`), optional Lua specs, no central binary manifest |
| **Execution Model** | Out-of-process Node.js / Web Worker Extension Host + RPC | Embedded LuaJIT (`lua/`) + Vimscript (`plugin/`) + Msgpack-RPC remote plugins |
| **Syntax & Languages** | TextMate grammars + LSP (`vscode-languageclient`) | Tree-sitter queries (`highlights.scm`) + built-in `vim.lsp` |
| **UI & Workbench** | Webviews, TreeDataProvider, JSON contribution schemas | Buffers, floating windows, sign/extmark columns, statusline hooks |
| **Compiler Tooling Fit** | Task definitions, problems matcher, custom editors/webviews | Quickfix/loclist diagnostics, terminal/RPC tools |

Keeping RKCC Studio's `ExtensionDescriptor`, `ExtensionSource`, `ExtensionContribution`, and `StudioExtensionContext` independent allows future Neovim RPC adapters and compiler-centric RKCC plugins (AST/IR/MLIR/LLVM/x86 visualizers) to coexist cleanly.

---

## 6. Seven Distinct Extension Capabilities

RKCC Studio strictly separates these lifecycle stages rather than conflating discovery with execution:

1. **Extension Discovery**: Locating candidate extension directories/CLI lists/VSIX paths read-only.
2. **Extension Metadata Capture**: Parsing `package.json` + optional `package.nls.json` into a versioned JSON inventory.
3. **Extension Compatibility Classification**: Analyzing contribution keys, entry points, and requirements (`IMPORT_CANDIDATE`, `REQUIRES_HOST`, `UNSUPPORTED`, `UNKNOWN`, `INVALID`).
4. **Declarative Extension Resource Import** *(Planned Milestone 06)*: Safely importing verified JSON themes, language configurations, snippets, or grammars into RKCC storage.
5. **Extension Installation**: Placing validated, user-approved bundles inside RKCC Studio's dedicated storage area (`%LOCALAPPDATA%\RKCCStudio\extensions`).
6. **Extension Activation**: Loading imported declarative resources or launching an explicitly permitted host process on user/workspace triggers.
7. **Extension Execution & API Compatibility**: Executing runtime handlers (`vscode.*`, LSP, DAP, or native RKCC compiler APIs) inside an explicitly sandboxed and permission-gated host.

---

## 7. Licensing, Marketplace & Security Boundaries

- **Microsoft Visual Studio Marketplace Terms**: Automated scraping or unauthorized downloading from the Microsoft VS Code Marketplace for non-VS-Code products is avoided. RKCC Studio never scrapes marketplace HTML/private endpoints and never embeds fabricated marketplace download/star/verified badges.
- **Permitted Future Registries**: Future remote registry integration can use open, API-documented registries such as **Eclipse Open VSX** (`https://open-vsx.org/api/...`), subject to registry terms and individual extension SPDX/custom licenses.
- **Third-Party Extension Licenses**: Installed local VS Code extensions vary widely (MIT, Apache-2.0, GPL, or proprietary/source-available such as Pylance/C++ tools/Claude/Codex). Capture in Milestone 05 strictly reads metadata and leaves original files unmodified and uncopied.
- **Zero-Trust Execution Posture**: Discovery executes **only** RKCC Studio's vetted capture script and `code --list-extensions --show-versions` (when VS Code CLI is used); it never runs Node scripts, `postinstall` hooks, `main`/`browser` bundles, or extension-declared commands.

---

## 8. Primary References

- Visual Studio Code Extension API & Manifest Reference (`package.json`, Contribution Points, Activation Events, Extension Host, Language Extensions): `https://code.visualstudio.com/api`
- Language Server Protocol Specification (Microsoft): `https://microsoft.github.io/language-server-protocol/`
- Debug Adapter Protocol Specification (Microsoft): `https://microsoft.github.io/debug-adapter-protocol/`
- Eclipse Open VSX Registry API & Documentation: `https://github.com/eclipse/openvsx/wiki`
- Neovim Lua & RPC Architecture Documentation: `https://neovim.io/doc/user/api.html`
