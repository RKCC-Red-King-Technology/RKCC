# RKCC Studio — Editor Architecture & Neovim Readiness (Milestone 04)

## 1. Layered Separation of Concerns

Milestone 04 keeps non-UI editing logic, language analysis, and workspace state strictly separated from JavaFX rendering:

- **Document State (`rkcc.studio.editor.DocumentModel`, `DocumentManager`)**: Holds normalized LF text, dirty state, line ending, encoding, language override, caret/anchor offsets, and shared `TextSyncEvent` broadcasts across split editor groups. Zero JavaFX node references.
- **Pure Transformations (`TextEditOperations`)**: Pure string/offset operations for indentation, auto-indent, line duplication, move up/down, delete line, insert line above/below, line comments, block comments, whitespace trimming, and tab/space conversions.
- **Language Analysis (`rkcc.studio.language`)**: Pure domain types (`LanguageRegistry`, `LanguageDetector`, `HighlightingService`, `BracketMatcher`, `AutoClosingEditHelper`, `FoldingEngine`, `StructureNavigator`, `SnippetRegistry`) operate purely on character buffers and offsets.
- **UI Rendering & Split Groups (`rkcc.studio.ui.editor`, `EditorGroupPane`, `EditorWorkspacePane`)**:
  - `RichTextEditorSurface` implements `EditorSurface`, composing `CodeArea`, `EditorGutter` (line numbers + folding chevrons), `EditorGuideCanvas` (viewport-only indentation guides, column ruler, whitespace glyphs), `StickyScrollHeader`, and `CodeMinimap`.
  - `EditorWorkspacePane` coordinates split `EditorGroupPane` containers (`HORIZONTAL` / `VERTICAL`) sharing `DocumentModel` instances with live synchronization and safe last-view close confirmation.

## 2. Code Folding & Line Number Integrity

Code folding uses RichTextFX's built-in paragraph collapse style (`codeArea.foldParagraphs` / `unfoldParagraphs`) driven by `FoldingEngine` (`BRACE`, `INDENTATION`, `MARKDOWN_HEADING`). Folded source text is **never deleted or mutated** in `DocumentModel`, preserving exact line numbers, undo/redo stacks, and full file saves.

## 3. Multi-Cursor Honest Evaluation (Pending Limitation)

RichTextFX `0.11.7`'s `CodeArea` is bound to a single `CaretSelectionBind` and renders zero-width carets via a single `CaretNode`. Maintaining secondary zero-width carets reliably across `VirtualizedScrollPane` scrolling, wrapped lines, and empty lines without fragile internal skin hacks is outside RichTextFX's built-in surface contract. Therefore, `Add Cursor Above`, `Add Cursor Below`, `Select Next Occurrence`, and `Select All Occurrences` remain honestly marked `Pending` rather than shipping fragile or non-editable fake cursors.

## 4. Neovim Integration Readiness

Future Neovim Msgpack-RPC (`rkcc.studio.neovim`) can plug directly into the existing boundaries without rewriting menus, tabs, workspace explorer, or shortcuts:
- A `NeovimEditorSurface` can implement `EditorSurface` cleanly while forwarding keystrokes and buffer updates to Neovim RPC.
- `DocumentModel`, `LanguageDetector`, `CommandRegistry`, `WorkspaceManager`, and `SessionPersistenceService` remain completely reusable as the desktop shell coordinator.
- *Status Note*: Neovim RPC integration is **architecturally prepared, not yet implemented**.
