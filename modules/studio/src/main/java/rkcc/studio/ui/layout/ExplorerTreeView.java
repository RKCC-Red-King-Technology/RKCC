package rkcc.studio.ui.layout;

import javafx.application.Platform;
import javafx.beans.binding.Bindings;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.TextInputDialog;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.Tooltip;
import javafx.scene.control.TreeCell;
import javafx.scene.control.TreeItem;
import javafx.scene.control.TreeView;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.Dragboard;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.scene.input.TransferMode;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import org.kordamp.ikonli.codicons.Codicons;
import org.kordamp.ikonli.javafx.FontIcon;
import rkcc.studio.settings.EditorPreferences;
import rkcc.studio.ui.components.FileIconProvider;
import rkcc.studio.workspace.FileOperationService;
import rkcc.studio.workspace.FileSystemService;
import rkcc.studio.workspace.FileTreeModel;
import rkcc.studio.workspace.WorkspaceManager;
import rkcc.studio.workspace.WorkspaceModel;

import java.awt.Desktop;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Hierarchical lazy-loading filesystem explorer with multi-root support,
 * real NIO file operations, context menus, clipboard, keyboard shortcuts, and drag-and-drop.
 */
public final class ExplorerTreeView extends BorderPane {

    public interface Host {
        void onOpenFile(Path file);
        void onOpenFolderRequested();
        void onAddFolderRequested();
        void onRemoveRootRequested(Path root);
        boolean hasUnsavedChangesUnder(Path path);
        void onPathRebased(Path oldPath, Path newPath);
        void onPathDeleted(Path deletedPath);
        void onExternalDropOnEmpty(List<Path> externalPaths);
        void onStatusMessage(String message);
        void onError(String title, String message);
    }

    private enum ClipboardMode {
        COPY,
        CUT
    }

    private record ExplorerClipboard(ClipboardMode mode, Path sourcePath) {
    }

    private static final int MAX_EXPAND_ALL_NODES = 350;

    private final WorkspaceManager workspaceManager;
    private final FileOperationService fileOperationService;
    private final EditorPreferences preferences;
    private final Host host;

    private final TreeItem<FileTreeModel> virtualRoot = new TreeItem<>();
    private final TreeView<FileTreeModel> treeView = new TreeView<>(virtualRoot);
    private final VBox emptyStatePane = new VBox(10);
    private final Label workspaceTitleLabel = new Label("NO FOLDER OPEN");
    private final ToggleButton hiddenToggle = new ToggleButton();

    private Path activeFilePath;
    private ExplorerClipboard explorerClipboard;
    private Path activeDragSourcePath;

    public ExplorerTreeView(
        WorkspaceManager workspaceManager,
        FileOperationService fileOperationService,
        EditorPreferences preferences,
        Host host
    ) {
        this.workspaceManager = Objects.requireNonNull(workspaceManager, "workspaceManager must not be null");
        this.fileOperationService = Objects.requireNonNull(fileOperationService, "fileOperationService must not be null");
        this.preferences = Objects.requireNonNull(preferences, "preferences must not be null");
        this.host = Objects.requireNonNull(host, "host must not be null");

        getStyleClass().add("explorer-pane");

        setTop(buildToolbarHeader());
        setCenter(buildBodyStack());

        configureTreeView();
        preferences.showHiddenFilesProperty().addListener((obs, oldVal, newVal) -> {
            updateHiddenToggleIcon(newVal);
            refreshTree();
        });
        workspaceManager.addWorkspaceListener(workspace ->
            Platform.runLater(() -> rebuildWorkspaceTree(workspace, true)));

        rebuildWorkspaceTree(workspaceManager.currentWorkspace(), true);
    }

    private VBox buildToolbarHeader() {
        workspaceTitleLabel.getStyleClass().add("explorer-root-title");
        HBox.setHgrow(workspaceTitleLabel, Priority.ALWAYS);

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        Button newFileBtn = iconActionButton(Codicons.NEW_FILE, "New File...", e -> newFileInSelected());
        Button newFolderBtn = iconActionButton(Codicons.NEW_FOLDER, "New Folder...", e -> newFolderInSelected());
        Button expandAllBtn = iconActionButton(Codicons.EXPAND_ALL, "Expand Folders", e -> expandAll());
        Button collapseAllBtn = iconActionButton(Codicons.COLLAPSE_ALL, "Collapse All Folders", e -> collapseAll());
        Button revealBtn = iconActionButton(Codicons.GO_TO_FILE, "Reveal Active File", e -> {
            if (activeFilePath != null) {
                revealPath(activeFilePath);
            }
        });

        hiddenToggle.getStyleClass().add("explorer-action-button");
        hiddenToggle.selectedProperty().bindBidirectional(preferences.showHiddenFilesProperty());
        hiddenToggle.setTooltip(new Tooltip("Show or Hide Hidden Files"));
        updateHiddenToggleIcon(preferences.isShowHiddenFiles());

        Button refreshBtn = iconActionButton(Codicons.REFRESH, "Refresh Explorer (F5)", e -> refreshTree());

        HBox actions = new HBox(2, newFileBtn, newFolderBtn, expandAllBtn, collapseAllBtn, revealBtn, hiddenToggle, refreshBtn);
        actions.setAlignment(Pos.CENTER_RIGHT);

        HBox bar = new HBox(6, workspaceTitleLabel, spacer, actions);
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.setPadding(new Insets(6, 8, 6, 12));
        bar.getStyleClass().add("explorer-toolbar");

        return new VBox(bar);
    }

    private void updateHiddenToggleIcon(boolean showHidden) {
        FontIcon icon = new FontIcon(showHidden ? Codicons.EYE : Codicons.EYE_CLOSED);
        icon.getStyleClass().add("explorer-toolbar-icon");
        hiddenToggle.setGraphic(icon);
    }

    private Button iconActionButton(Codicons code, String tooltip, javafx.event.EventHandler<javafx.event.ActionEvent> handler) {
        Button button = new Button();
        FontIcon icon = new FontIcon(code);
        icon.getStyleClass().add("explorer-toolbar-icon");
        button.setGraphic(icon);
        button.setTooltip(new Tooltip(tooltip));
        button.getStyleClass().add("explorer-action-button");
        button.setOnAction(handler);
        return button;
    }

    private StackPane buildBodyStack() {
        emptyStatePane.setAlignment(Pos.TOP_LEFT);
        emptyStatePane.setPadding(new Insets(16));
        emptyStatePane.getStyleClass().add("explorer-empty-state");

        Label heading = new Label("You have not yet opened a folder.");
        heading.setWrapText(true);
        heading.getStyleClass().add("muted-text");

        Button openFolderBtn = new Button("Open Folder");
        openFolderBtn.getStyleClass().add("primary-button");
        openFolderBtn.setMaxWidth(Double.MAX_VALUE);
        openFolderBtn.setOnAction(e -> host.onOpenFolderRequested());

        Button addFolderBtn = new Button("Add Folder to Workspace");
        addFolderBtn.getStyleClass().add("secondary-button");
        addFolderBtn.setMaxWidth(Double.MAX_VALUE);
        addFolderBtn.setOnAction(e -> host.onAddFolderRequested());

        emptyStatePane.getChildren().addAll(heading, openFolderBtn, addFolderBtn);

        StackPane stack = new StackPane(treeView, emptyStatePane);
        VBox.setVgrow(stack, Priority.ALWAYS);
        return stack;
    }

    private void configureTreeView() {
        treeView.setShowRoot(false);
        treeView.getStyleClass().add("explorer-tree");
        treeView.setCellFactory(tv -> new ExplorerTreeCell());
        treeView.setContextMenu(buildEmptyAreaContextMenu());

        treeView.setOnMouseClicked(event -> {
            if (event.getButton() == MouseButton.PRIMARY && event.getClickCount() == 2) {
                TreeItem<FileTreeModel> selected = treeView.getSelectionModel().getSelectedItem();
                if (selected != null && selected.getValue() != null && !selected.getValue().directory()) {
                    host.onOpenFile(selected.getValue().path());
                }
            }
        });

        treeView.setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.ENTER) {
                TreeItem<FileTreeModel> selected = treeView.getSelectionModel().getSelectedItem();
                if (selected != null && selected.getValue() != null) {
                    if (selected.getValue().directory()) {
                        selected.setExpanded(!selected.isExpanded());
                    } else {
                        host.onOpenFile(selected.getValue().path());
                    }
                    event.consume();
                }
            }
        });

        // External file/folder drop on empty tree area
        treeView.setOnDragOver(event -> {
            if (activeDragSourcePath == null && event.getDragboard().hasFiles()) {
                event.acceptTransferModes(TransferMode.COPY);
                event.consume();
            }
        });
        treeView.setOnDragDropped(event -> {
            if (activeDragSourcePath == null && event.getDragboard().hasFiles()) {
                List<Path> paths = event.getDragboard().getFiles().stream()
                    .map(File::toPath)
                    .toList();
                host.onExternalDropOnEmpty(paths);
                event.setDropCompleted(true);
                event.consume();
            }
        });
    }

    public boolean isTreeFocused() {
        return treeView.isFocused()
            || (getScene() != null && getScene().getFocusOwner() != null
            && isDescendant(this, getScene().getFocusOwner()));
    }

    private static boolean isDescendant(javafx.scene.Parent parent, javafx.scene.Node node) {
        javafx.scene.Node current = node;
        while (current != null) {
            if (current == parent) {
                return true;
            }
            current = current.getParent();
        }
        return false;
    }

    public void focusTree() {
        Platform.runLater(treeView::requestFocus);
    }

    public void setActiveFile(Path filePath) {
        this.activeFilePath = filePath != null ? filePath.toAbsolutePath().normalize() : null;
        treeView.refresh();
    }

    public void refreshTree() {
        Set<Path> expandedPaths = collectExpandedPaths();
        Path selectedPath = selectedItemPath().orElse(null);
        rebuildWorkspaceTree(workspaceManager.currentWorkspace(), false);
        restoreExpandedPaths(expandedPaths);
        if (selectedPath != null) {
            selectPathIfLoaded(selectedPath);
        }
    }

    public void refreshDirectory(Path directory) {
        if (directory == null) {
            refreshTree();
            return;
        }
        Path normalized = directory.toAbsolutePath().normalize();
        Optional<LazyFileTreeItem> match = findLoadedItem(normalized);
        if (match.isPresent()) {
            LazyFileTreeItem item = match.get();
            Set<Path> expandedSubPaths = collectExpandedPaths();
            item.reloadChildren();
            restoreExpandedPaths(expandedSubPaths);
            treeView.refresh();
        } else {
            refreshTree();
        }
    }

    public void expandAll() {
        int[] expandedCount = {0};
        for (TreeItem<FileTreeModel> root : virtualRoot.getChildren()) {
            expandRecursive(root, 0, expandedCount);
        }
        if (expandedCount[0] >= MAX_EXPAND_ALL_NODES) {
            host.onStatusMessage("Expanded first " + MAX_EXPAND_ALL_NODES + " folders to keep UI responsive.");
        }
    }

    private void expandRecursive(TreeItem<FileTreeModel> item, int depth, int[] counter) {
        if (counter[0] >= MAX_EXPAND_ALL_NODES || depth > 6) {
            return;
        }
        FileTreeModel value = item.getValue();
        if (value == null || !value.directory() || value.inaccessible()) {
            return;
        }
        String name = value.displayName();
        if (depth > 0 && (".git".equals(name) || "node_modules".equals(name) || "target".equals(name))) {
            return;
        }
        item.setExpanded(true);
        counter[0]++;
        for (TreeItem<FileTreeModel> child : new ArrayList<>(item.getChildren())) {
            expandRecursive(child, depth + 1, counter);
        }
    }

    public void collapseAll() {
        for (TreeItem<FileTreeModel> root : virtualRoot.getChildren()) {
            collapseRecursive(root);
        }
    }

    private void collapseRecursive(TreeItem<FileTreeModel> item) {
        for (TreeItem<FileTreeModel> child : item.getChildren()) {
            collapseRecursive(child);
        }
        item.setExpanded(false);
    }

    public void revealPath(Path target) {
        if (target == null) {
            return;
        }
        Path normalized = target.toAbsolutePath().normalize();
        WorkspaceModel workspace = workspaceManager.currentWorkspace();
        Optional<Path> containingRoot = workspace.resolveContainingRoot(normalized);
        if (containingRoot.isEmpty()) {
            host.onStatusMessage("File is outside the current workspace.");
            return;
        }
        Path root = containingRoot.get();
        Optional<LazyFileTreeItem> rootItemOpt = findLoadedItem(root);
        if (rootItemOpt.isEmpty()) {
            return;
        }
        LazyFileTreeItem current = rootItemOpt.get();
        current.setExpanded(true);

        Path relative = root.relativize(normalized);
        Path running = root;
        for (Path segment : relative) {
            running = running.resolve(segment);
            current.ensureChildrenLoaded();
            Path expected = running;
            Optional<LazyFileTreeItem> next = current.getChildren().stream()
                .filter(c -> c instanceof LazyFileTreeItem)
                .map(c -> (LazyFileTreeItem) c)
                .filter(c -> expected.equals(c.getValue().path()))
                .findFirst();
            if (next.isEmpty()) {
                return;
            }
            current = next.get();
            if (current.getValue().directory()) {
                current.setExpanded(true);
            }
        }
        treeView.getSelectionModel().select(current);
        int row = treeView.getRow(current);
        if (row >= 0) {
            treeView.scrollTo(row);
        }
    }

    public void newFileInSelected() {
        Optional<Path> targetDirOpt = resolveTargetDirectoryForSelection();
        if (targetDirOpt.isEmpty()) {
            host.onOpenFolderRequested();
            return;
        }
        Path targetDir = targetDirOpt.get();
        promptValidatedName(
            "New File",
            "Create file in " + targetDir.getFileName(),
            "File name (e.g. Example.java):",
            "",
            targetDir,
            null
        ).ifPresent(name -> {
            try {
                Path created = fileOperationService.createFile(targetDir, name);
                refreshAndExpandDirectory(targetDir);
                revealPath(created);
                host.onOpenFile(created);
                host.onStatusMessage("Created file " + created.getFileName());
            } catch (IOException ex) {
                host.onError("Create File Failed", ex.getMessage());
            }
        });
    }

    public void newFolderInSelected() {
        Optional<Path> targetDirOpt = resolveTargetDirectoryForSelection();
        if (targetDirOpt.isEmpty()) {
            host.onOpenFolderRequested();
            return;
        }
        Path targetDir = targetDirOpt.get();
        promptValidatedName(
            "New Folder",
            "Create folder in " + targetDir.getFileName(),
            "Folder name:",
            "",
            targetDir,
            null
        ).ifPresent(name -> {
            try {
                Path created = fileOperationService.createFolder(targetDir, name);
                refreshAndExpandDirectory(targetDir);
                revealPath(created);
                host.onStatusMessage("Created folder " + created.getFileName());
            } catch (IOException ex) {
                host.onError("Create Folder Failed", ex.getMessage());
            }
        });
    }

    public void renameSelected() {
        Optional<FileTreeModel> selectedOpt = selectedModel();
        if (selectedOpt.isEmpty()) {
            return;
        }
        FileTreeModel selected = selectedOpt.get();
        if (selected.workspaceRoot()) {
            host.onStatusMessage("Workspace root folders cannot be renamed from Explorer.");
            return;
        }
        Path source = selected.path();
        Path parent = source.getParent();
        if (parent == null) {
            return;
        }
        promptValidatedName(
            "Rename",
            "Rename '" + selected.displayName() + "'",
            "New name:",
            selected.displayName(),
            parent,
            source
        ).ifPresent(newName -> {
            try {
                Path renamed = fileOperationService.rename(source, newName);
                host.onPathRebased(source, renamed);
                refreshDirectory(parent);
                revealPath(renamed);
                host.onStatusMessage("Renamed to " + renamed.getFileName());
            } catch (IOException ex) {
                host.onError("Rename Failed", ex.getMessage());
            }
        });
    }

    public void duplicateSelected() {
        Optional<FileTreeModel> selectedOpt = selectedModel();
        if (selectedOpt.isEmpty() || selectedOpt.get().directory()) {
            return;
        }
        Path source = selectedOpt.get().path();
        try {
            Path duplicated = fileOperationService.duplicateFile(source);
            refreshDirectory(source.getParent());
            revealPath(duplicated);
            host.onStatusMessage("Duplicated to " + duplicated.getFileName());
        } catch (IOException ex) {
            host.onError("Duplicate Failed", ex.getMessage());
        }
    }

    public void deleteSelected() {
        Optional<FileTreeModel> selectedOpt = selectedModel();
        if (selectedOpt.isEmpty()) {
            return;
        }
        FileTreeModel selected = selectedOpt.get();
        if (selected.workspaceRoot()) {
            host.onRemoveRootRequested(selected.path());
            return;
        }
        Path target = selected.path();
        boolean dirtyInside = host.hasUnsavedChangesUnder(target);
        boolean recycleSupported = fileOperationService.supportsRecycleBin();

        Alert confirm = new Alert(Alert.AlertType.CONFIRMATION);
        confirm.setTitle("Confirm Delete");
        confirm.setHeaderText(recycleSupported
            ? "Move '" + selected.displayName() + "' to Recycle Bin?"
            : "Permanently delete '" + selected.displayName() + "'?");
        String content = dirtyInside
            ? "Warning: one or more open editors under this item have unsaved changes.\n\nPath: " + target
            : "Path: " + target + (recycleSupported ? "" : "\n\nRecycle Bin is unavailable; deletion cannot be undone.");
        confirm.setContentText(content);

        ButtonType deleteBtn = new ButtonType(
            recycleSupported ? "Move to Recycle Bin" : "Delete Permanently",
            ButtonBar.ButtonData.OK_DONE
        );
        confirm.getButtonTypes().setAll(deleteBtn, ButtonType.CANCEL);

        if (confirm.showAndWait().orElse(ButtonType.CANCEL) != deleteBtn) {
            return;
        }
        try {
            FileOperationService.DeletionOutcome outcome = fileOperationService.delete(target, !recycleSupported);
            host.onPathDeleted(target);
            if (explorerClipboard != null && FileSystemService.isSameOrDescendant(target, explorerClipboard.sourcePath())) {
                explorerClipboard = null;
            }
            refreshDirectory(target.getParent());
            host.onStatusMessage(outcome == FileOperationService.DeletionOutcome.MOVED_TO_TRASH
                ? "Moved '" + selected.displayName() + "' to Recycle Bin"
                : "Permanently deleted '" + selected.displayName() + "'");
        } catch (IOException ex) {
            host.onError("Delete Failed", ex.getMessage());
        }
    }

    public void copySelectedToClipboard() {
        selectedModel().filter(m -> !m.workspaceRoot()).ifPresent(model -> {
            explorerClipboard = new ExplorerClipboard(ClipboardMode.COPY, model.path());
            putSystemClipboardFiles(List.of(model.path()));
            treeView.refresh();
            host.onStatusMessage("Copied " + model.displayName());
        });
    }

    public void cutSelectedToClipboard() {
        selectedModel().filter(m -> !m.workspaceRoot()).ifPresent(model -> {
            explorerClipboard = new ExplorerClipboard(ClipboardMode.CUT, model.path());
            putSystemClipboardFiles(List.of(model.path()));
            treeView.refresh();
            host.onStatusMessage("Cut " + model.displayName());
        });
    }

    public void pasteIntoSelected() {
        Optional<Path> targetDirOpt = resolveTargetDirectoryForSelection();
        if (targetDirOpt.isEmpty()) {
            return;
        }
        Path targetDir = targetDirOpt.get();

        if (explorerClipboard != null && Files.exists(explorerClipboard.sourcePath())) {
            executeClipboardTransfer(explorerClipboard.sourcePath(), targetDir, explorerClipboard.mode());
            return;
        }

        Clipboard sysClipboard = Clipboard.getSystemClipboard();
        if (sysClipboard.hasFiles() && !sysClipboard.getFiles().isEmpty()) {
            for (File file : sysClipboard.getFiles()) {
                executeClipboardTransfer(file.toPath(), targetDir, ClipboardMode.COPY);
            }
        }
    }

    private void executeClipboardTransfer(Path source, Path targetDir, ClipboardMode mode) {
        try {
            Path normSource = source.toAbsolutePath().normalize();
            Path normDir = targetDir.toAbsolutePath().normalize();
            Path candidate = normDir.resolve(normSource.getFileName());
            boolean overwrite = false;
            if (mode == ClipboardMode.CUT && Files.exists(candidate) && !candidate.equals(normSource)) {
                overwrite = confirmOverwrite(normSource.getFileName().toString(), normDir);
                if (!overwrite) {
                    return;
                }
            } else if (mode == ClipboardMode.COPY && Files.exists(candidate) && !normDir.equals(normSource.getParent())) {
                overwrite = confirmOverwrite(normSource.getFileName().toString(), normDir);
                if (!overwrite) {
                    return;
                }
            }

            if (mode == ClipboardMode.CUT) {
                Path moved = fileOperationService.moveToDirectory(normSource, normDir, overwrite);
                host.onPathRebased(normSource, moved);
                explorerClipboard = null;
                refreshDirectory(normSource.getParent());
                refreshAndExpandDirectory(normDir);
                revealPath(moved);
                host.onStatusMessage("Moved to " + normDir.relativize(moved));
            } else {
                Path copied = fileOperationService.copyToDirectory(normSource, normDir, overwrite);
                refreshAndExpandDirectory(normDir);
                revealPath(copied);
                host.onStatusMessage("Copied " + copied.getFileName());
            }
        } catch (IOException ex) {
            host.onError("Paste Failed", ex.getMessage());
        }
    }

    private void rebuildWorkspaceTree(WorkspaceModel workspace, boolean expandPrimaryRoots) {
        virtualRoot.getChildren().clear();
        boolean empty = workspace == null || workspace.isEmpty();
        emptyStatePane.setVisible(empty);
        emptyStatePane.setManaged(empty);
        treeView.setVisible(!empty);
        treeView.setManaged(!empty);

        if (empty) {
            workspaceTitleLabel.setText("NO FOLDER OPEN");
            return;
        }

        workspaceTitleLabel.setText(workspace.displayName().toUpperCase());
        for (Path root : workspace.rootFolders()) {
            FileTreeModel model = FileTreeModel.ofPath(root, true);
            LazyFileTreeItem rootItem = new LazyFileTreeItem(model);
            virtualRoot.getChildren().add(rootItem);
            if (expandPrimaryRoots && virtualRoot.getChildren().size() <= 2) {
                rootItem.setExpanded(true);
            }
        }
    }

    private void refreshAndExpandDirectory(Path dir) {
        refreshDirectory(dir);
        findLoadedItem(dir.toAbsolutePath().normalize()).ifPresent(item -> item.setExpanded(true));
    }

    private Optional<Path> resolveTargetDirectoryForSelection() {
        Optional<FileTreeModel> selected = selectedModel();
        if (selected.isPresent()) {
            FileTreeModel model = selected.get();
            return Optional.of(model.directory() ? model.path() : model.path().getParent());
        }
        return workspaceManager.currentWorkspace().primaryRoot();
    }

    private Optional<FileTreeModel> selectedModel() {
        TreeItem<FileTreeModel> item = treeView.getSelectionModel().getSelectedItem();
        return item != null ? Optional.ofNullable(item.getValue()) : Optional.empty();
    }

    private Optional<Path> selectedItemPath() {
        return selectedModel().map(FileTreeModel::path);
    }

    private Set<Path> collectExpandedPaths() {
        Set<Path> expanded = new HashSet<>();
        for (TreeItem<FileTreeModel> root : virtualRoot.getChildren()) {
            collectExpandedRecursive(root, expanded);
        }
        return expanded;
    }

    private void collectExpandedRecursive(TreeItem<FileTreeModel> item, Set<Path> expanded) {
        if (item.isExpanded() && item.getValue() != null) {
            expanded.add(item.getValue().path());
            for (TreeItem<FileTreeModel> child : item.getChildren()) {
                collectExpandedRecursive(child, expanded);
            }
        }
    }

    private void restoreExpandedPaths(Set<Path> expandedPaths) {
        if (expandedPaths.isEmpty()) {
            return;
        }
        for (TreeItem<FileTreeModel> root : virtualRoot.getChildren()) {
            restoreExpandedRecursive(root, expandedPaths);
        }
    }

    private void restoreExpandedRecursive(TreeItem<FileTreeModel> item, Set<Path> expandedPaths) {
        if (item.getValue() != null && expandedPaths.contains(item.getValue().path())) {
            item.setExpanded(true);
            for (TreeItem<FileTreeModel> child : item.getChildren()) {
                restoreExpandedRecursive(child, expandedPaths);
            }
        }
    }

    private Optional<LazyFileTreeItem> findLoadedItem(Path path) {
        for (TreeItem<FileTreeModel> root : virtualRoot.getChildren()) {
            Optional<LazyFileTreeItem> found = findLoadedRecursive(root, path);
            if (found.isPresent()) {
                return found;
            }
        }
        return Optional.empty();
    }

    private Optional<LazyFileTreeItem> findLoadedRecursive(TreeItem<FileTreeModel> item, Path path) {
        if (item instanceof LazyFileTreeItem lazy && path.equals(lazy.getValue().path())) {
            return Optional.of(lazy);
        }
        for (TreeItem<FileTreeModel> child : item.getChildren()) {
            Optional<LazyFileTreeItem> found = findLoadedRecursive(child, path);
            if (found.isPresent()) {
                return found;
            }
        }
        return Optional.empty();
    }

    private void selectPathIfLoaded(Path target) {
        findLoadedItem(target).ifPresent(item -> treeView.getSelectionModel().select(item));
    }

    private Optional<String> promptValidatedName(
        String title,
        String header,
        String content,
        String initialValue,
        Path parentDir,
        Path existingSource
    ) {
        TextInputDialog dialog = new TextInputDialog(initialValue);
        dialog.setTitle(title);
        dialog.setHeaderText(header);
        dialog.setContentText(content);

        Label errorLabel = new Label();
        errorLabel.getStyleClass().add("error-text");
        errorLabel.setStyle("-fx-text-fill: #F87171; -fx-font-size: 11px;");
        if (dialog.getDialogPane().getContent() instanceof javafx.scene.layout.Pane pane) {
            pane.getChildren().add(errorLabel);
        } else {
            VBox box = new VBox(8, dialog.getDialogPane().getContent(), errorLabel);
            dialog.getDialogPane().setContent(box);
        }

        var okButton = dialog.getDialogPane().lookupButton(ButtonType.OK);
        Runnable validate = () -> {
            String candidate = dialog.getEditor().getText();
            try {
                FileSystemService.validateItemName(candidate);
                Path target = parentDir.resolve(candidate.trim()).toAbsolutePath().normalize();
                if (Files.exists(target) && (existingSource == null || !target.equals(existingSource))) {
                    errorLabel.setText("An item with this name already exists.");
                    okButton.setDisable(true);
                    return;
                }
                errorLabel.setText("");
                okButton.setDisable(false);
            } catch (IOException ex) {
                errorLabel.setText(ex.getMessage());
                okButton.setDisable(true);
            }
        };

        dialog.getEditor().textProperty().addListener((obs, oldV, newV) -> validate.run());
        validate.run();

        Platform.runLater(() -> {
            dialog.getEditor().requestFocus();
            int dot = initialValue != null ? initialValue.lastIndexOf('.') : -1;
            if (dot > 0) {
                dialog.getEditor().selectRange(0, dot);
            } else {
                dialog.getEditor().selectAll();
            }
        });

        return dialog.showAndWait().map(String::trim);
    }

    private boolean confirmOverwrite(String itemName, Path targetDir) {
        Alert confirm = new Alert(Alert.AlertType.CONFIRMATION);
        confirm.setTitle("Confirm Replace");
        confirm.setHeaderText("'" + itemName + "' already exists in " + targetDir.getFileName());
        confirm.setContentText("Do you want to replace the existing item?");
        ButtonType replaceBtn = new ButtonType("Replace", ButtonBar.ButtonData.OK_DONE);
        confirm.getButtonTypes().setAll(replaceBtn, ButtonType.CANCEL);
        return confirm.showAndWait().orElse(ButtonType.CANCEL) == replaceBtn;
    }

    private static void putSystemClipboardFiles(List<Path> paths) {
        ClipboardContent content = new ClipboardContent();
        content.putFiles(paths.stream().map(Path::toFile).toList());
        content.putString(paths.stream().map(Path::toString).collect(Collectors.joining(System.lineSeparator())));
        Clipboard.getSystemClipboard().setContent(content);
    }

    private static void copyStringToClipboard(String text) {
        ClipboardContent content = new ClipboardContent();
        content.putString(text);
        Clipboard.getSystemClipboard().setContent(content);
    }

    private void revealInOsExplorer(Path path) {
        try {
            Path target = Files.isDirectory(path) ? path : path.getParent();
            if (target != null && Desktop.isDesktopSupported()) {
                Desktop.getDesktop().open(target.toFile());
            }
        } catch (Exception ex) {
            host.onError("Reveal in File Explorer Failed", ex.getMessage());
        }
    }

    private ContextMenu buildEmptyAreaContextMenu() {
        MenuItem newFile = new MenuItem("New File...");
        newFile.setOnAction(e -> newFileInSelected());

        MenuItem newFolder = new MenuItem("New Folder...");
        newFolder.setOnAction(e -> newFolderInSelected());

        MenuItem addFolder = new MenuItem("Add Folder to Workspace...");
        addFolder.setOnAction(e -> host.onAddFolderRequested());

        MenuItem collapseAll = new MenuItem("Collapse All");
        collapseAll.setOnAction(e -> collapseAll());

        MenuItem refresh = new MenuItem("Refresh Tree");
        refresh.setOnAction(e -> refreshTree());

        return new ContextMenu(newFile, newFolder, new SeparatorMenuItem(), addFolder, collapseAll, refresh);
    }

    private ContextMenu buildItemContextMenu(FileTreeModel model) {
        ContextMenu menu = new ContextMenu();
        if (model.workspaceRoot()) {
            MenuItem newFile = new MenuItem("New File...");
            newFile.setOnAction(e -> newFileInSelected());
            MenuItem newFolder = new MenuItem("New Folder...");
            newFolder.setOnAction(e -> newFolderInSelected());
            MenuItem paste = new MenuItem("Paste");
            paste.setDisable(explorerClipboard == null && !Clipboard.getSystemClipboard().hasFiles());
            paste.setOnAction(e -> pasteIntoSelected());
            MenuItem refresh = new MenuItem("Refresh Folder");
            refresh.setOnAction(e -> refreshDirectory(model.path()));
            MenuItem removeRoot = new MenuItem("Remove Folder from Workspace");
            removeRoot.setOnAction(e -> host.onRemoveRootRequested(model.path()));
            MenuItem copyPath = new MenuItem("Copy Path");
            copyPath.setOnAction(e -> copyStringToClipboard(model.path().toString()));
            MenuItem revealOs = new MenuItem("Reveal in File Explorer");
            revealOs.setOnAction(e -> revealInOsExplorer(model.path()));

            menu.getItems().addAll(
                newFile, newFolder, paste, new SeparatorMenuItem(),
                refresh, removeRoot, new SeparatorMenuItem(),
                copyPath, revealOs
            );
            return menu;
        }

        if (model.directory()) {
            MenuItem newFile = new MenuItem("New File...");
            newFile.setOnAction(e -> newFileInSelected());
            MenuItem newFolder = new MenuItem("New Folder...");
            newFolder.setOnAction(e -> newFolderInSelected());
            MenuItem copy = new MenuItem("Copy");
            copy.setOnAction(e -> copySelectedToClipboard());
            MenuItem cut = new MenuItem("Cut");
            cut.setOnAction(e -> cutSelectedToClipboard());
            MenuItem paste = new MenuItem("Paste");
            paste.setDisable(explorerClipboard == null && !Clipboard.getSystemClipboard().hasFiles());
            paste.setOnAction(e -> pasteIntoSelected());
            MenuItem rename = new MenuItem("Rename (F2)");
            rename.setOnAction(e -> renameSelected());
            MenuItem delete = new MenuItem("Delete");
            delete.setOnAction(e -> deleteSelected());
            MenuItem copyPath = new MenuItem("Copy Path");
            copyPath.setOnAction(e -> copyStringToClipboard(model.path().toString()));
            MenuItem copyRel = new MenuItem("Copy Relative Path");
            copyRel.setOnAction(e -> copyStringToClipboard(
                workspaceManager.currentWorkspace().relativePathDisplay(model.path())));
            MenuItem revealOs = new MenuItem("Reveal in File Explorer");
            revealOs.setOnAction(e -> revealInOsExplorer(model.path()));

            menu.getItems().addAll(
                newFile, newFolder, new SeparatorMenuItem(),
                copy, cut, paste, new SeparatorMenuItem(),
                rename, delete, new SeparatorMenuItem(),
                copyPath, copyRel, revealOs
            );
            return menu;
        }

        MenuItem open = new MenuItem("Open");
        open.setOnAction(e -> host.onOpenFile(model.path()));
        MenuItem duplicate = new MenuItem("Duplicate");
        duplicate.setOnAction(e -> duplicateSelected());
        MenuItem copy = new MenuItem("Copy");
        copy.setOnAction(e -> copySelectedToClipboard());
        MenuItem cut = new MenuItem("Cut");
        cut.setOnAction(e -> cutSelectedToClipboard());
        MenuItem rename = new MenuItem("Rename (F2)");
        rename.setOnAction(e -> renameSelected());
        MenuItem delete = new MenuItem("Delete");
        delete.setOnAction(e -> deleteSelected());
        MenuItem copyPath = new MenuItem("Copy Path");
        copyPath.setOnAction(e -> copyStringToClipboard(model.path().toString()));
        MenuItem copyRel = new MenuItem("Copy Relative Path");
        copyRel.setOnAction(e -> copyStringToClipboard(
            workspaceManager.currentWorkspace().relativePathDisplay(model.path())));
        MenuItem revealOs = new MenuItem("Reveal in File Explorer");
        revealOs.setOnAction(e -> revealInOsExplorer(model.path()));

        menu.getItems().addAll(
            open, duplicate, new SeparatorMenuItem(),
            copy, cut, new SeparatorMenuItem(),
            rename, delete, new SeparatorMenuItem(),
            copyPath, copyRel, revealOs
        );
        return menu;
    }

    /**
     * Lazy-loading tree item that defers child directory reads until expanded.
     */
    private final class LazyFileTreeItem extends TreeItem<FileTreeModel> {

        private boolean childrenLoaded = false;

        LazyFileTreeItem(FileTreeModel value) {
            super(value);
            if (value.directory() && !value.inaccessible()) {
                expandedProperty().addListener((obs, wasExpanded, isExpanded) -> {
                    if (isExpanded && !childrenLoaded) {
                        ensureChildrenLoaded();
                    }
                });
            }
        }

        @Override
        public boolean isLeaf() {
            FileTreeModel value = getValue();
            return value == null || !value.directory() || value.inaccessible();
        }

        void ensureChildrenLoaded() {
            if (!childrenLoaded) {
                reloadChildren();
            }
        }

        void reloadChildren() {
            childrenLoaded = true;
            FileTreeModel value = getValue();
            if (value == null || !value.directory()) {
                return;
            }
            try {
                List<Path> children = FileSystemService.listDirectoryChildren(
                    value.path(), preferences.isShowHiddenFiles());
                List<TreeItem<FileTreeModel>> items = new ArrayList<>(children.size());
                for (Path child : children) {
                    items.add(new LazyFileTreeItem(FileTreeModel.ofPath(child, false)));
                }
                getChildren().setAll(items);
            } catch (IOException ex) {
                FileTreeModel updated = new FileTreeModel(
                    value.path(),
                    value.displayName() + " (Access Denied)",
                    true,
                    value.workspaceRoot(),
                    value.symbolicLink(),
                    true
                );
                setValue(updated);
                getChildren().clear();
            }
        }
    }

    /**
     * Custom tree cell rendering icons, active file highlighting, tooltips, context menus, and drag-and-drop.
     */
    private final class ExplorerTreeCell extends TreeCell<FileTreeModel> {

        private final Tooltip reusableTooltip = new Tooltip();

        ExplorerTreeCell() {
            getStyleClass().add("explorer-tree-cell");

            setOnDragDetected(event -> {
                FileTreeModel item = getItem();
                if (item == null || item.workspaceRoot()) {
                    return;
                }
                activeDragSourcePath = item.path();
                Dragboard db = startDragAndDrop(TransferMode.COPY_OR_MOVE);
                ClipboardContent content = new ClipboardContent();
                content.putFiles(List.of(item.path().toFile()));
                db.setContent(content);
                event.consume();
            });

            setOnDragDone(event -> {
                activeDragSourcePath = null;
                clearDropFeedback();
                event.consume();
            });

            setOnDragOver(event -> {
                clearDropFeedback();
                FileTreeModel targetModel = getItem();
                if (targetModel == null) {
                    return;
                }
                Path targetDir = targetModel.directory() ? targetModel.path() : targetModel.path().getParent();
                if (targetDir == null) {
                    return;
                }

                if (activeDragSourcePath != null) {
                    boolean copy = event.getTransferMode() == TransferMode.COPY;
                    boolean valid = isValidInternalDrop(activeDragSourcePath, targetDir, copy);
                    if (valid) {
                        event.acceptTransferModes(copy ? TransferMode.COPY : TransferMode.MOVE);
                        getStyleClass().add("explorer-drop-valid");
                    } else {
                        getStyleClass().add("explorer-drop-invalid");
                    }
                    event.consume();
                } else if (event.getDragboard().hasFiles()) {
                    event.acceptTransferModes(TransferMode.COPY);
                    getStyleClass().add("explorer-drop-valid");
                    event.consume();
                }
            });

            setOnDragExited(event -> clearDropFeedback());

            setOnDragDropped(event -> {
                clearDropFeedback();
                FileTreeModel targetModel = getItem();
                if (targetModel == null) {
                    return;
                }
                Path targetDir = targetModel.directory() ? targetModel.path() : targetModel.path().getParent();
                if (targetDir == null) {
                    return;
                }

                boolean completed = false;
                if (activeDragSourcePath != null) {
                    ClipboardMode mode = event.getTransferMode() == TransferMode.COPY
                        ? ClipboardMode.COPY : ClipboardMode.CUT;
                    if (isValidInternalDrop(activeDragSourcePath, targetDir, mode == ClipboardMode.COPY)) {
                        executeClipboardTransfer(activeDragSourcePath, targetDir, mode);
                        completed = true;
                    }
                    activeDragSourcePath = null;
                } else if (event.getDragboard().hasFiles()) {
                    List<Path> external = event.getDragboard().getFiles().stream()
                        .map(File::toPath)
                        .toList();
                    if (!external.isEmpty()) {
                        for (Path ext : external) {
                            executeClipboardTransfer(ext, targetDir, ClipboardMode.COPY);
                        }
                        completed = true;
                    }
                }
                event.setDropCompleted(completed);
                event.consume();
            });
        }

        private void clearDropFeedback() {
            getStyleClass().removeAll("explorer-drop-valid", "explorer-drop-invalid");
        }

        private boolean isValidInternalDrop(Path source, Path targetDir, boolean isCopy) {
            if (source == null || targetDir == null) {
                return false;
            }
            if (Files.isDirectory(source) && FileSystemService.isSameOrDescendant(source, targetDir)) {
                return false;
            }
            if (!isCopy && targetDir.equals(source.getParent())) {
                return false;
            }
            return Files.isDirectory(targetDir);
        }

        @Override
        protected void updateItem(FileTreeModel item, boolean empty) {
            super.updateItem(item, empty);
            getStyleClass().removeAll(
                "explorer-cell-active",
                "explorer-cell-root",
                "explorer-cell-cut",
                "explorer-cell-inaccessible",
                "explorer-drop-valid",
                "explorer-drop-invalid"
            );

            if (empty || item == null) {
                setText(null);
                setGraphic(null);
                setTooltip(null);
                setContextMenu(null);
                return;
            }

            setText(item.displayName());
            boolean expanded = getTreeItem() != null && getTreeItem().isExpanded();
            setGraphic(FileIconProvider.forTreeNode(item, expanded));

            if (item.workspaceRoot()) {
                getStyleClass().add("explorer-cell-root");
            }
            if (activeFilePath != null && activeFilePath.equals(item.path())) {
                getStyleClass().add("explorer-cell-active");
            }
            if (explorerClipboard != null
                && explorerClipboard.mode() == ClipboardMode.CUT
                && item.path().equals(explorerClipboard.sourcePath())) {
                getStyleClass().add("explorer-cell-cut");
            }
            if (item.inaccessible()) {
                getStyleClass().add("explorer-cell-inaccessible");
            }

            String rel = workspaceManager.currentWorkspace().relativePathDisplay(item.path());
            String tip = item.workspaceRoot()
                ? item.path().toString()
                : rel + "\n" + item.path();
            if (item.symbolicLink()) {
                tip += "\n(Symbolic Link)";
            }
            reusableTooltip.setText(tip);
            setTooltip(reusableTooltip);
            setContextMenu(buildItemContextMenu(item));
        }
    }
}
