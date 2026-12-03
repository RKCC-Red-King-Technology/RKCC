# RKCC Studio — Extension Security & Trust Boundaries (Milestone 05)

## 1. Zero-Trust Assumption

Every discovered extension directory, manifest, JSON inventory, and `.vsix` archive is treated strictly as **untrusted input**. RKCC Studio Milestone 05 performs metadata capture and static archive inspection only.

**Important Honesty Boundary**: RKCC Studio does **not** currently claim or provide a runtime JavaScript sandbox for VS Code extensions. No Extension Host process executes third-party JavaScript during Milestone 05.

---

## 2. Hard Security Controls Implemented

### Python Capture & Java Manifest Parsing
- **Zero Code Execution**: Neither `capture-vscode-extensions.py` nor `ExtensionCompatibilityAnalyzer` ever imports, executes, or invokes `main`, `browser`, npm lifecycle scripts (`postinstall`, `vscode:prepublish`), or `contributes.commands` strings.
- **No Shell Concatenation**: Java launches Python exclusively with parameterized `ProcessBuilder(List<String>)` arguments (`shell=False` in Python's `code --list-extensions` subprocess call as well).
- **Read-Only Source Directories**: Original `%USERPROFILE%\.vscode\extensions` and user folders are never modified; complete third-party packages are never copied automatically.
- **Path & URL Sanitization**: Relative paths (`icon`, `main`, `browser`) containing `..`, leading `/`, or OS drive prefixes are rejected. External links (`repository`, `homepage`) are only clickable if scheme-validated (`https://` or `http://`).
- **Privacy Protection**: Personal settings files (`settings.json`), workspace state, auth tokens, and unrelated user folders are never scanned or serialized.

### Untrusted VSIX Archive Inspection (`VsixInspectionService`)
All `.vsix` packages are read strictly as Zip streams without extraction to disk, enforcing strict resource limits:
- Maximum archive file size: `100 MB` (`DEFAULT_MAX_ARCHIVE_BYTES`)
- Maximum entry count: `5,000` (`DEFAULT_MAX_ENTRY_COUNT`)
- Maximum total uncompressed size: `250 MB` (`DEFAULT_MAX_TOTAL_UNCOMPRESSED_BYTES`)
- Maximum `extension/package.json` decompressed read size: `2 MB` (measured byte-by-byte from the actual stream rather than trusting the ZIP header)
- Zip-bomb compression ratio guard (`50:1` above safety threshold)
- Immediate `IOException` rejection on **Zip Slip (`..`)**, **backslash traversal**, **leading `/`**, **Windows drive letters (`C:\...`)**, and **NUL bytes (`\0`)**
- Explicit reporting of detected `.exe`, `.dll`, `.bat`, `.cmd`, `.ps1`, `.sh`, `.msi`, `.so`, `.dylib`, `.node`, and JS entry files in `securityWarnings` without execution.

---

## 3. Storage Isolation

All RKCC Studio extension data is stored under the user-specific storage root:
- **Windows**: `%LOCALAPPDATA%\RKCCStudio\extensions` (`inventories/`, `packages/`, `resources/`, `config/`, `temp/`, `installed/`)
- **Linux / macOS**: `$XDG_DATA_HOME/rkcc-studio/extensions` or `~/Library/Application Support/RKCCStudio/extensions`

Permission failures during storage initialization or directory browsing fail safely with user-visible error/status messages without crashing the workbench.

---

## 4. Planned Future Trust Model (Milestone 06+)

Future declarative resource import (Milestone 06) and any future Extension Host runtime must require:
1. User-confirmed workspace/extension trust grants before importing or running anything.
2. Scoped filesystem and command capabilities (`StudioExtensionContext`) rather than ambient filesystem writes.
3. Explicit per-extension permission auditing when interacting with external language servers or debug adapters.
