# RKCC Studio — Extension Installation, Resources & Lifecycle Guide (Milestone 06)

RKCC Studio supports secure, user-confirmed installation of local `.vsix` packages and read-only import of local VS Code extension folders into isolated application storage, activating supported declarative contributions without ever executing third-party JavaScript, binaries, or installation hooks.

---

## 1. Storage Layout (`%LOCALAPPDATA%\RKCCStudio\extensions\`)

Every installed extension is isolated cleanly from user VS Code directories and project workspaces:

```text
%LOCALAPPDATA%\RKCCStudio\extensions\
├── inventories\
│   └── extensions-inventory.json       # Captured discovery metadata (M05)
├── registry\
│   └── installed-extensions.json       # Authoritative installed/enabled state + resource counts (M06)
├── installed\
│   └── <extensionId>\<version>\        # Immutable package payload per installed SemVer version
├── resources\
│   ├── themes\                         # Sanitized Midnight-Violet CSS theme overrides
│   ├── snippets\
│   ├── languages\
│   └── grammars\                       # Validated .tmLanguage.json / grammar files stored read-only
├── config\
└── temp\                               # Transactional staging & rollback backups (swept on startup)
```

- Original `%USERPROFILE%\.vscode\extensions` directories are **never modified**, moved, or deleted.
- Failed, rejected, or cancelled operations roll back atomically and clean staging/backup folders automatically.

---

## 2. Installing & Importing Extensions

### From Local `.vsix` Archive
1. Open **Extensions > Install Extension from VSIX...** (or click **Install from VSIX...** in the Extensions Hub / Sidebar).
2. RKCC Studio validates the archive structure (`Zip Slip`, size/entry/ratio limits, duplicate/case collisions, manifest schema, JSON nesting depth) before showing `ExtensionInstallationPreviewDialog`.
3. Inspect the preview dialog (ID, publisher, SemVer operation type: `Install VSIX Package`, `Upgrade`, `Downgrade`, or `Reinstall`, dependencies/pack members, supported declarative resources, unsupported host items, and destination path) and confirm to commit transactionally.

### From Discovered Local VS Code Folder (Read-Only Copy)
1. Select a local discovered extension with an available folder path and click **Import Selected** (or **Extensions > Import Local Extension...**).
2. The folder is walked with `NOFOLLOW_LINKS`, rejecting symlinks/junctions/reparse points and unsafe paths, and copied cleanly into `installed\<id>\<version>\`.

---

## 3. Declarative Resource Support vs. Honest Boundaries

| VS Code Contribution Point | Milestone 06 Status | Runtime Behavior in RKCC Studio |
|---|---|---|
| `contributes.themes` | **Active (`PARTIALLY_ACTIVE` / `ACTIVE`)** | Parses JSONC themes (`//`, `/* */`, trailing commas), validates strict `#RGB`/`#RRGGBB`/`#RRGGBBAA` hex tokens only, writes safe CSS overrides layered onto `Midnight Violet`, registers in `ThemeManager` & `SettingsView`. Disabling/uninstalling the active theme automatically restores **Midnight Violet**. |
| `contributes.snippets` | **Active** | Parses single & array prefixes, string & array bodies into `SnippetRegistry`, supports `$1`/`$0` stops, neutralizes unsafe `$TM_*` variables cleanly, and removes cleanly when disabled/uninstalled. |
| `contributes.languages` | **Active** | Registers extension/filename/alias definitions and safe `language-configuration.json` comments/brackets/auto-closing pairs in `LanguageRegistry`; immediately recalculates open editor tabs and reverts cleanly when disabled/uninstalled. |
| `contributes.grammars` | **Validated & Stored (Not Executed)** | Validated JSONC/plist grammars are stored in `resources/grammars/` with scope and pattern metadata reported honestly; runtime Oniguruma TextMate execution is **not** claimed in Milestone 06. |
| `main`, `browser`, `commands`, `views`, `debuggers`, LSP/DAP | **Unsupported (`REQUIRES_HOST` / Never Executed)** | Manifest metadata and host requirement warnings are surfaced accurately with zero JavaScript execution or native process spawning. |

---

## 4. Lifecycle Operations

- **Enable / Disable**: Toggles active contribution registration across `ThemeManager`, `SnippetRegistry`, and `LanguageRegistry` while preserving files on disk under `installed\`.
- **Upgrade / Downgrade / Version Switching**: Multiple SemVer versions coexist under `installed\<id>\<version>\`; upgrade occurs seamlessly when newer SemVer is detected, whereas downgrade/reinstall requires explicit confirmation. Any installed version can be activated from the Details Pane (`Installed Versions` selector).
- **Uninstall**: Deactivates contributions, restores **Midnight Violet** if the extension supplied the active theme, backs up and removes `installed\<id>\`, updates `installed-extensions.json` atomically, and rolls back on failure.
- **Startup Restoration**: Reloads `installed-extensions.json`, cleans abandoned `temp/stage-*` or `temp/backup-*` artifacts, disables entries whose files were deleted externally, re-activates enabled declarative resources, and applies the persisted color theme cleanly.
