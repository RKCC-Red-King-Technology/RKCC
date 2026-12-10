# RKCC Studio — Extension Security & Trust Boundaries (Milestones 05–06)

## 1. Zero-Trust Assumption

Every discovered extension directory, manifest, JSON inventory, declarative contribution file, and `.vsix` archive is treated strictly as **untrusted input**.

**Important Honesty Boundary**: RKCC Studio does **not** execute third-party JavaScript (`main`, `browser`, `activationEvents`), npm scripts, native executables, or install hooks during discovery, installation, activation, or startup restoration.

---

## 2. Hard Security Controls Implemented

### Python Capture & Manifest Parsing (M05)
- **Zero Code Execution**: Neither `capture-vscode-extensions.py` nor `ExtensionCompatibilityAnalyzer` invokes extension entry points, npm lifecycle scripts (`postinstall`, `vscode:prepublish`), or commands.
- **No Shell Concatenation**: Java launches Python via parameterized `ProcessBuilder(List<String>)`; Python uses `shell=False`.
- **Read-Only Source Directories**: Original `%USERPROFILE%\.vscode\extensions` and user folders are never altered; URL links validate `https://` / `http://` schemes before opening.

### Package Validation & Transactional Staging (`ExtensionSecurityPolicy` & `ExtensionPackageValidator`, M06)
- **Strict Path & Identifier Containment**: Extension IDs, SemVer version segments, and all extracted/copied/contributed relative paths (`package.json`, theme paths, snippet files, language configs, grammars) must resolve strictly within approved storage (`ExtensionSecurityPolicy.resolveContainedChild`). Rejects **Zip Slip (`..`)**, backslashes/leading `/`, Windows drive letters (`C:\`), UNC prefixes (`\\`), NUL bytes (`\0`), NTFS alternate data streams (`:`), trailing dots/spaces, and Windows reserved device names (`CON`, `PRN`, `AUX`, `NUL`, `COM1–9`, `LPT1–9`).
- **Archive & Copy Integrity**: Detects duplicate normalized ZIP entry paths and case-insensitive collisions on Windows/macOS; rejects symlinks, junctions, and NTFS reparse points (`NOFOLLOW_LINKS` + `BasicFileAttributes.isOther()`).
- **Resource & Complexity Bounds**: Enforces streaming byte counters (`100 MB` archive, `250 MB` total uncompressed, `5,000` entries, `50:1` compression ratio threshold, `2 MB` manifest, `8 MB` declarative resource files) and maximum JSON nesting depth (`<= 32` levels) rather than trusting ZIP central-directory headers.
- **Declarative Sanitization**:
  - **Themes (`ExtensionThemeMapper`)**: Accepts `#RGB`, `#RRGGBB`, and `#RRGGBBAA` hex tokens only; rejects CSS injection strings, `expression()`, `url()`, or non-hex selectors.
  - **Languages (`ExtensionLanguageImporter`)**: Validates safe pattern lengths (`<= 256` chars) and `PatternSyntaxException` before compiling bounded folding markers.
  - **Snippets (`ExtensionSnippetImporter`)**: Neutralizes unsupported host/environment variables (`$TM_*`) rather than evaluating shell expressions.
- **Atomic Staging, Rollback & Crash Sweeps (`ExtensionTransactionManager`)**: Serialized transaction lock rejects concurrent mutations (`CONCURRENT_OPERATION`), stages into `temp/`, promotes with rollback backup on error or cancellation, and sweeps abandoned temp trees cleanly at startup.

---

## 3. Storage Isolation

All RKCC Studio extension data resides under the user-specific storage root:
- **Windows**: `%LOCALAPPDATA%\RKCCStudio\extensions` (`inventories/`, `registry/`, `installed/`, `resources/`, `temp/`, `config/`)
- **Linux / macOS**: `$XDG_DATA_HOME/rkcc-studio/extensions` or `~/Library/Application Support/RKCCStudio/extensions`

---

## 4. User-Confirmed Trust Model

1. All `.vsix` installs and local folder imports present `ExtensionInstallationPreviewDialog` (source, action/SemVer delta, dependencies, supported vs. unsupported host items, warnings, and destination folder) requiring explicit user confirmation before writing `installed/`.
2. Uninstalling an installed extension requires confirmation and uses backup-assisted rollback if registry persistence fails.
3. Future Node/Extension Host or LSP/DAP integrations remain separate permission-gated capabilities (`StudioExtensionContext`) pending future milestones.
