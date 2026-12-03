# RKCC Studio — Extension Capture Script Guide (Milestone 05)

## 1. Script Location & Runtime Requirements

- **Location**: `modules/studio/scripts/capture-vscode-extensions.py`
- **Interpreter**: Python 3.9+ using Python Standard Library only (no `pip` packages required).
- **Execution Posture**: Strictly read-only against local extension folders. Never installs VS Code or third-party extensions, never collects user settings, tokens, or credentials, and never executes extension JavaScript or npm scripts.

---

## 2. Discovery Sources

1. **`code --list-extensions --show-versions`** (`VSCODE_CLI`): Queries active VS Code extensions when `code` / `code.cmd` is on `PATH` (15s timeout, `shell=False`).
2. **Default VS Code Directory** (`VSCODE_DEFAULT_DIR`):
   - Windows: `%USERPROFILE%\.vscode\extensions`
   - Linux/macOS: `~/.vscode/extensions`
3. **VS Code Insiders Directory** (`VSCODE_INSIDERS_DIR`, opt-in via `--source insiders` or `--source all`):
   - Windows: `%USERPROFILE%\.vscode-insiders\extensions`
   - Linux/macOS: `~/.vscode-insiders/extensions`
4. **User-Supplied Compatible Directories** (`USER_EXTENSIONS_DIR`): Repeatable `--extensions-dir <PATH>` argument.

---

## 3. Command-Line Options

| Flag | Default | Description |
|---|---|---|
| `--source` | `auto` | Comma-separated or repeatable: `auto`, `all`, `cli`, `vscode`, `insiders`, `dir` |
| `--extensions-dir` | `[]` | Repeatable custom extension folder path |
| `--output` | User storage path | Output file path (`-` writes raw payload to `stdout`, summary to `stderr`) |
| `--format` | `json` | Output serialization: `json` or `csv` |
| `--include` | `[]` | Include only IDs/names/publishers matching wildcard/substring |
| `--exclude` | `[]` | Exclude matching IDs/names/publishers |
| `--dry-run` | `false` | Execute discovery and print summary without writing inventory file |
| `--verbose` | `false` | Print per-extension compatibility summary and capture warnings |
| `-h`, `--help` | — | Display CLI help and usage examples |

### Exit Codes
- `0`: Discovery succeeded (including clean empty directories or individual invalid extension manifests recorded inside the inventory).
- `2`: Invalid CLI arguments (`--source` / `--format` syntax error).
- `3`: Filesystem write error when persisting output inventory.

---

## 4. Documented Execution Examples

```powershell
# 1. Dry-run discovery with full per-extension classification summary
python modules/studio/scripts/capture-vscode-extensions.py --dry-run --verbose

# 2. Capture to RKCC Studio's default Windows user extension storage
python modules/studio/scripts/capture-vscode-extensions.py --source auto --verbose

# 3. Export only theme or snippet candidates from a custom folder to CSV
python modules/studio/scripts/capture-vscode-extensions.py --source dir --extensions-dir D:\ext --include "*theme*" --format csv --output D:\themes.csv

# 4. Run automated Python discovery & inventory tests
python -m unittest discover -s modules/studio/scripts -v
```
