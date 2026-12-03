# RKCC Studio — Extensible Language Support Architecture (Milestone 04)

## 1. Modular Language Registry & Detection

Language capabilities are decoupled from editor widgets in `rkcc.studio.language`:

- `LanguageDefinition`: Immutable descriptor capturing language ID, display name, extensions, recognized filenames, shebang tokens, keywords, type keywords, boolean literals, `CommentConfiguration`, `BracketConfiguration`, `LanguageConfiguration`, and pluggable `SyntaxTokenizer`.
- `LanguageRegistry`: Thread-safe registry seeded with 17 built-in languages and exposing `registerLanguage(LanguageDefinition)` for extensions (`StudioExtensionContext`).
- `LanguageDetector`: Automatic detection in deterministic priority order:
  1. Manual document override (`DocumentModel.setManualLanguageId`)
  2. Recognized filenames (`.bashrc`, `.zshrc`, `.bash_profile`, `.env`, `.gitignore`, `.editorconfig`, `pom.xml`, `package.json`, `tsconfig.json`)
  3. File extensions
  4. Shebang inspection (`#!/usr/bin/env python3`, `#!/bin/bash`, `#!/usr/bin/env node`, `#!/usr/bin/env pwsh`)
  5. Graceful fallback to `Plain Text` (`plaintext`)
- **Interactive Selector**: `LanguagePickerOverlay` (accessible by clicking the active language badge in `StatusBar` or via `View > Change Language Mode...` / Command Palette) allows filtering and overriding or restoring auto-detection.

## 2. Built-in Supported Languages (17)

| ID | Language | Extensions / Filenames | Line Comment | Block Comment | Folding Strategy |
|---|---|---|---|---|---|
| `java` | Java | `.java` | `//` | `/* */` | Brace (`{ }`) |
| `python` | Python | `.py`, `.pyw`, `.pyi` + shebang | `#` | — | Indentation |
| `c` | C | `.c`, `.h` | `//` | `/* */` | Brace (`{ }`) |
| `cpp` | C++ | `.cpp`, `.cc`, `.cxx`, `.hpp`, `.hh`, `.hxx` | `//` | `/* */` | Brace (`{ }`) |
| `javascript` | JavaScript | `.js`, `.mjs`, `.cjs`, `.jsx` + shebang | `//` | `/* */` | Brace (`{ }`) |
| `typescript` | TypeScript | `.ts`, `.tsx`, `.mts`, `.cts` + shebang | `//` | `/* */` | Brace (`{ }`) |
| `html` | HTML | `.html`, `.htm`, `.xhtml` | — | `<!-- -->` | Brace |
| `css` | CSS | `.css`, `.scss` | — | `/* */` | Brace (`{ }`) |
| `json` | JSON | `.json`, `.jsonc`, `package.json`, `tsconfig.json` | — | — | Brace (`{ }`) |
| `xml` | XML | `.xml`, `.fxml`, `.pom`, `.xsd`, `.xsl`, `.svg`, `pom.xml` | — | `<!-- -->` | None |
| `markdown` | Markdown | `.md`, `.markdown` | — | `<!-- -->` | Heading (`#`) |
| `sql` | SQL | `.sql`, `.ddl`, `.dml` | `--` | `/* */` | None |
| `bash` | Bash | `.sh`, `.bash`, `.zsh`, `.bashrc`, `.zshrc` + shebang | `#` | — | Brace (`{ }`) |
| `powershell` | PowerShell | `.ps1`, `.psm1`, `.psd1` + shebang | `#` | `<# #>` | Brace (`{ }`) |
| `yaml` | YAML | `.yml`, `.yaml` | `#` | — | Indentation |
| `properties` | Properties | `.properties`, `.conf`, `.ini`, `.env`, `.gitignore` | `#` | — | None |
| `plaintext` | Plain Text | `.txt`, `.text`, `.log` | — | — | None |

## 3. Built-in Code Snippets (`SnippetRegistry`)

Original built-in snippets are registered per language for **Java** (`main`, `class`, `sout`, `fori`, `if`, `trycatch`), **Python** (`print`, `def`, `for`, `if`, `ifmain`), **C/C++** (`main`, `for`, `func`, `printf`/`cout`), and **HTML** (`html5`, `div`, `a`), accessible via `Ctrl+Space` or `Edit > Insert Snippet...`. Snippets preserve current line indentation, select primary tab stops (`${1:...}`), and integrate with Undo/Redo.
