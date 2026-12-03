# RKCC Studio — Workspace Management & Advanced File Explorer (Milestone 03)

## 1. Multi-Root Workspace Architecture

RKCC Studio manages active folders through `rkcc.studio.workspace.WorkspaceManager` and immutable `WorkspaceModel` snapshots:

- **Open Folder (`Ctrl+Shift+O` or `Ctrl+K, Ctrl+O`)**: Opens a native directory chooser and switches the active workspace root, prompting cleanly via `Save All` / `Discard Unsaved` / `Cancel` if unsaved documents are open.
- **Add Folder to Workspace...**: Appends additional root directories to the active workspace without replacing existing roots (`alpha-project (+1)` indicator in header, Explorer, and Status Bar).
- **Remove Folder from Workspace**: Removes a root directory from the workspace model cleanly without deleting any files or folders from disk.
- **Standalone File Editing**: Supports opening and editing individual files when no workspace folder is open.
- **Recent History**: `RecentProjectsStore` tracks recently opened projects and files in `~/.rkcc-studio/` across restarts.

## 2. Advanced File Explorer (`ExplorerTreeView`)

- **Lazy Hierarchical Loading**: Directory contents load incrementally on folder expansion (`LazyFileTreeItem` + `FileSystemService.listDirectoryChildren`), preserving responsiveness on large repositories and safely reporting inaccessible directories (`AccessDeniedException`).
- **Sorting & Filtering**: Folders sort before files, ordered case-insensitively alphabetically, with an optional Show/Hide Hidden Files toggle (`EditorPreferences.showHiddenFilesProperty`).
- **File-Type & Folder Icons**: `FileIconProvider` renders Midnight Violet Ikonli Codicons by file extension (`.java`, `.py`, `.c`/`.cpp`/`.h`, `.json`, `.md`, config, media, archive, binary, symlinks, root/open folders).
- **Active File Sync & Reveal**: Highlights the currently focused editor file, preserves expansion/selection across refreshes, and supports `Reveal Active File` and breadcrumb navigation.
- **Real Java NIO File Operations (`FileOperationService`)**:
  - `New File`, `New Folder`, `Duplicate`, `Rename (F2)`, `Copy (Ctrl+C)`, `Cut (Ctrl+X)`, `Paste (Ctrl+V)`, `Delete (Recycle Bin via Desktop.moveToTrash with permanent deletion fallback confirmation)`.
  - Pre-validates names against empty input, `.` / `..`, trailing periods/spaces, invalid characters (`<>:"|?*\/`), and Windows reserved device names (`CON`, `PRN`, `AUX`, `NUL`, `COM1-9`, `LPT1-9`).
  - Automatically rebases open `DocumentModel` paths on rename/move (`DocumentManager.rebaseOpenDocuments`) and guards against moving/copying a folder into itself or a descendant.
- **Drag-and-Drop**: Internal tree drag-and-drop moves items by default and copies when Ctrl is held (`TransferMode.COPY`), highlighting valid vs invalid drop targets. Dropping external OS files/folders imports into targeted directories or opens dropped files/roots in the IDE.

## 3. Live Filesystem Watching, Search, Breadcrumbs & Session Persistence

- **Debounced `FileWatcherService`**: Background daemon `WatchService` (`250ms` debounce) refreshes affected Explorer directories, auto-reloads unmodified open files modified externally, and prompts before reloading open files that contain unsaved local edits.
- **Quick File Search (`Ctrl+P` / `QuickFileSearchOverlay`)**: Indexes workspace files (skipping `.git`, `target`, `node_modules`, `build`, `out`, `__pycache__`) and ranks fuzzy/substring path matches asynchronously.
- **Workspace Text Search (`Ctrl+Shift+F` / `WorkspaceSearchPane`)**: Runs background multi-file text/regex/whole-word/case-sensitive searches with include/exclude globs, binary skipping, progress updates, cancellation, and one-click jump to file/line/column. (*Note: Multi-file Workspace Replace remains safely disabled/pending until preview diff support is implemented.*)
- **Breadcrumb Bar (`BreadcrumbBar`)**: Displays clickable workspace-relative segments above the active editor with quick sibling file dropdowns.
- **Session Persistence (`SessionPersistenceService`)**: Saves and restores workspace roots, open files, active document, cursor offsets, sidebar/dock layout, window size/maximized state, and `EditorPreferences` in `~/.rkcc-studio/session.properties` without modifying repository files.
- **Scoped Extension Context (`StudioExtensionContext`)**: Exposes read-only workspace/document snapshots, command registration, and file-type associations safely for upcoming extension milestones.
