# RKCC Studio — Keyboard Shortcuts

All shortcuts are centrally registered in `rkcc.studio.commands.ShortcutManager` and shared across menus, context menus, and `CommandPaletteOverlay`.

| Shortcut | Command ID | Action | Scope |
|---|---|---|---|
| `Ctrl+N` | `studio.file.new` | New File | Global |
| `Ctrl+O` | `studio.file.open` | Open File... | Global |
| `Ctrl+Shift+O` | `studio.workspace.openFolder` | Open Folder... | Global |
| `Ctrl+K, Ctrl+O` | `studio.workspace.openFolder` | Open Folder... (two-key chord) | Global |
| `Ctrl+P` | `studio.go.file` | Quick File Search (Go to File) | Global (active workspace) |
| `Ctrl+Shift+F` | `studio.edit.findInFiles` | Find in Files (Workspace Search) | Global |
| `F2` | `studio.explorer.rename` | Rename Selected Item | Explorer focused |
| `Delete` | `studio.explorer.delete` | Move Selected Item to Recycle Bin | Explorer focused |
| `Ctrl+C` | `studio.explorer.copy` | Copy Selected File or Folder | Explorer focused |
| `Ctrl+X` | `studio.explorer.cut` | Cut Selected File or Folder | Explorer focused |
| `Ctrl+V` | `studio.explorer.paste` | Paste File or Folder | Explorer focused |
| `F5` | `studio.explorer.refresh` | Refresh Explorer Tree | Global (active workspace) |
| `Ctrl+S` | `studio.file.save` | Save | Global (active document) |
| `Ctrl+Shift+S` | `studio.file.saveAs` | Save As... | Global (active document) |
| `Ctrl+K, S` | `studio.file.saveAll` | Save All (two-key chord) | Global |
| `Ctrl+W` | `studio.file.closeEditor` | Close Active Editor | Global |
| `Ctrl+Tab` | `studio.go.switchDocument` | Switch to Next Document Tab | Global |
| `Ctrl+Z` | `studio.edit.undo` | Undo | Editor focused |
| `Ctrl+Y` | `studio.edit.redo` | Redo | Editor focused |
| `Ctrl+Shift+Z` | `studio.edit.redo` | Redo (alternative) | Editor focused |
| `Ctrl+X` | `studio.edit.cut` | Cut to System Clipboard | Editor focused |
| `Ctrl+C` | `studio.edit.copy` | Copy to System Clipboard | Editor focused |
| `Ctrl+V` | `studio.edit.paste` | Paste from System Clipboard | Editor focused |
| `Ctrl+A` | `studio.edit.selectAll` | Select All | Editor focused |
| `Ctrl+/` | `studio.edit.toggleLineComment` | Toggle Line Comment | Editor focused |
| `Ctrl+Shift+/` | `studio.edit.toggleBlockComment` | Toggle Block Comment | Editor focused |
| `Ctrl+Shift+D` | `studio.selection.duplicateLine` | Duplicate Line | Editor focused |
| `Alt+Up` | `studio.selection.moveLineUp` | Move Line Up | Editor focused |
| `Alt+Down` | `studio.selection.moveLineDown` | Move Line Down | Editor focused |
| `Ctrl+Shift+K` | `studio.edit.deleteLine` | Delete Active Line(s) | Editor focused |
| `Ctrl+Shift+Enter` | `studio.edit.insertLineAbove` | Insert Line Above | Editor focused |
| `Ctrl+Enter` | `studio.edit.insertLineBelow` | Insert Line Below | Editor focused |
| `Ctrl+Shift+\` | `studio.go.matchingBracket` | Jump to Matching Bracket | Editor focused |
| `Ctrl+\` | `studio.view.splitHorizontal` | Split Editor Right | Global |
| `Ctrl+Space` | `studio.edit.insertSnippet` | Open Code Snippet Picker | Editor focused |
| `Tab` / `Shift+Tab` | — | Indent / Unindent Selection or Line | Editor focused |
| `Ctrl+F` | `studio.edit.find` | Open Find Bar | Global (active document) |
| `Ctrl+H` | `studio.edit.replace` | Open Find and Replace Bar | Global (active document) |
| `Ctrl+G` | `studio.go.line` | Go to Line... | Global (active document) |
| `Ctrl+B` | `studio.view.toggleSidebar` | Toggle Left Sidebar | Global |
| `Ctrl+J` | `studio.view.toggleDock` | Toggle Developer Dock | Global |
| `Ctrl+Shift+P` | `studio.view.commandPalette` | Open Command Palette | Global |
| `Ctrl+Shift+X` | `studio.view.extensions` | Open Extensions Hub | Global |
| `Ctrl+=` / `Ctrl+-` / `Ctrl+0` | `studio.view.zoom*` | Zoom In / Zoom Out / Reset Zoom | Global |
| `F11` | `studio.view.fullScreen` | Toggle Full Screen | Global |
| `Escape` | `studio.view.closePopup` | Close Command Palette / Find / Go to Line | Global |
