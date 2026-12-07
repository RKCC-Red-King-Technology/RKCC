# RKCC Studio — UI Design System (`Midnight Violet`)

## 1. Visual Identity

RKCC Studio uses the **Midnight Violet** dark theme: a low-glare slate surface hierarchy accented with restrained violet highlights, crisp `1px` structural borders, vector-only iconography (Ikonli Codicons + JavaFX `SVGPath`), and disciplined desktop spacing.

## 2. Color Tokens

All tokens are defined in `src/main/resources/rkcc/studio/theme/midnight-violet.css` and mirrored in `StudioTheme.MIDNIGHT_VIOLET`:

| Token | CSS Variable | Hex | Role |
|---|---|---|---|
| Editor Background | `-rkcc-bg-editor` | `#111318` | Primary canvas, active tab, and code editing surface |
| Sidebar Background | `-rkcc-bg-sidebar` | `#191C23` | Activity rail, sidebar, tab strip, dock, context menus, status bar |
| Toolbar Background | `-rkcc-bg-toolbar` | `#20232C` | Top header, Find/Replace bar, Command Palette container, keycaps |
| Elevated Surface | `-rkcc-bg-elevated` | `#252833` | Hover states, active rail icons, tags, badges |
| Primary Accent | `-rkcc-accent-primary` | `#A78BFA` | Active tab indicator, focus rings, caret, icons |
| Secondary Accent | `-rkcc-accent-secondary` | `#C4B5FD` | Hover icons, dirty markers, Welcome heading, category labels |
| Primary Text | `-rkcc-text-primary` | `#E4E4E7` | Titles, filenames, menu labels, code text |
| Secondary Text | `-rkcc-text-secondary` | `#9296A5` | Descriptions, paths, line numbers, keycaps, output logs |
| Borders | `-rkcc-border` | `#303441` | `1px` crisp dividers, split pane borders, surface outlines |
| Success | `-rkcc-success` | `#7DD3A5` | Ready status indicator |
| Warning | `-rkcc-warning` | `#FBBF24` | Pending integration indicators and chord prompt |
| Error | `-rkcc-error` | `#F87171` | Error status indicator |
| Selection | `-rkcc-selection` | `#30283E` | Text selection, active list rows, pressed states |

## 3. Milestone 04 Workbench Layout & Syntax Color System

- **Syntax Palette (`midnight-violet.css`)**:
  - Keywords / Tags / Headings: `#C4B5FD` (bold)
  - Strings / Characters: `#7DD3A5`
  - Types / Classes: `#67D4D1`
  - Functions / Attributes / JSON Keys: `#82AAFF`
  - Numbers / Booleans: `#F6C177`
  - Annotations / Escapes: `#FBBF24`
  - Comments: `#858B9C` (italic)
  - Operators: `#D8DEE9`
  - Default Source Text: `#E4E4E7`
- **Editor Surface Aids**:
  - **Custom Gutter**: Right-aligned absolute or relative line numbers + `CHEVRON_DOWN`/`CHEVRON_RIGHT` fold toggles.
  - **Interactive Minimap (`CodeMinimap`)**: Syntax-tinted compact `Canvas` overview with draggable `#A78BFA` viewport lens.
  - **Sticky Scroll (`StickyScrollHeader`)**: Clickable enclosing class/method/section headers pinned cleanly below tabs.
  - **Visual Guides (`EditorGuideCanvas`)**: Visible-paragraph indentation guides, optional column ruler, and space/tab/trailing whitespace glyphs.
  - **Split Editor Groups (`EditorGroupPane`)**: Horizontal & vertical split dividers, independent tab headers (`Split Right`, `Split Down`, `Close Group`), and `#A78BFA` active-group top border accent.
  - **Searchable Overlays**: `LanguagePickerOverlay` (clickable from Status Bar language button) and `SnippetPickerOverlay` (`Ctrl+Space`).

## 4. Milestone 05 Extensions Hub Design (`ExtensionsHubView`)

- **Extension Cards (`ExtensionCardListCell`)**: Virtualized `#191C23` cards with `#303441` borders, `#252833` hover surface, `#30283E` / `#A78BFA` selected highlight, category-matched Ikonli vector badge, inline `#C4B5FD` search highlights, and honest semantic pills (`ext-badge-import` `#7DD3A5`, `ext-badge-host` `#FBBF24`, `ext-badge-invalid` `#F87171`, `ext-badge-manifest` `#C4B5FD`). Zero fabricated ratings, download counts, or remote images.
- **Details & Lifecycle Controls (`ExtensionDetailsPane` & `ExtensionInstallationPreviewDialog`)**: Full compatibility rationale, contribution point tags, `ExtensionInstallationPreviewDialog` confirmation dialog, active version switcher (`Installed Versions`), inline `Enable` / `Disable` / `Uninstall` / `Reinstall` lifecycle actions, contributed resource breakdown, and validated read-only JSON preview (`#101218`).

## 5. Milestone 06 Dynamic Color Theme Layering & Settings UI

- **Validated CSS Token Overrides (`ThemeManager`)**: Imported extension themes generate strictly hex-validated CSS override files layered on top of `midnight-violet.css`, guaranteeing graceful **Midnight Violet** fallback whenever disabled, uninstalled, or reset.
- **Settings Color Theme & Extension Preferences (`SettingsView`)**: Promoted at the top of `Settings` with live `Color Theme` switcher, `Restore Midnight Violet` button, and persisted extension notification/warning toggles.
