package rkcc.studio.workspace;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * Coordinates single-root and multi-root workspace opening, adding/removing folders,
 * closing workspaces, and notifying workspace change subscribers.
 */
public final class WorkspaceManager {

    private final WorkspaceService workspaceService;
    private final List<Consumer<WorkspaceModel>> listeners = new CopyOnWriteArrayList<>();
    private WorkspaceModel currentWorkspace = WorkspaceModel.empty();

    public WorkspaceManager(WorkspaceService workspaceService) {
        this.workspaceService = Objects.requireNonNull(workspaceService, "workspaceService must not be null");
    }

    public WorkspaceModel currentWorkspace() {
        return currentWorkspace;
    }

    public void addWorkspaceListener(Consumer<WorkspaceModel> listener) {
        if (listener != null) {
            listeners.add(listener);
        }
    }

    public void removeWorkspaceListener(Consumer<WorkspaceModel> listener) {
        listeners.remove(listener);
    }

    public WorkspaceModel openFolder(Path folder) throws IOException {
        WorkspaceSummary summary = workspaceService.openFolder(folder);
        currentWorkspace = new WorkspaceModel(List.of(summary.rootPath()));
        notifyListeners();
        return currentWorkspace;
    }

    public WorkspaceModel openFolders(List<Path> folders) throws IOException {
        Objects.requireNonNull(folders, "folders must not be null");
        List<Path> valid = new ArrayList<>();
        for (Path folder : folders) {
            Path normalized = folder.toAbsolutePath().normalize();
            if (Files.isDirectory(normalized)) {
                valid.add(normalized);
            }
        }
        if (valid.isEmpty()) {
            closeWorkspace();
            return currentWorkspace;
        }
        workspaceService.openFolder(valid.get(0));
        currentWorkspace = new WorkspaceModel(valid);
        notifyListeners();
        return currentWorkspace;
    }

    public WorkspaceModel addFolder(Path folder) throws IOException {
        Objects.requireNonNull(folder, "folder must not be null");
        Path normalized = folder.toAbsolutePath().normalize();
        if (!Files.isDirectory(normalized)) {
            throw new IOException("Selected path is not an accessible directory: " + normalized);
        }
        if (currentWorkspace.isEmpty()) {
            return openFolder(normalized);
        }
        List<Path> updated = new ArrayList<>(currentWorkspace.rootFolders());
        if (!updated.contains(normalized)) {
            updated.add(normalized);
            workspaceService.recordFolderRecent(normalized);
            currentWorkspace = new WorkspaceModel(updated);
            notifyListeners();
        }
        return currentWorkspace;
    }

    public WorkspaceModel removeFolder(Path folder) {
        if (folder == null || currentWorkspace.isEmpty()) {
            return currentWorkspace;
        }
        Path normalized = folder.toAbsolutePath().normalize();
        List<Path> remaining = currentWorkspace.rootFolders().stream()
            .filter(root -> !root.equals(normalized))
            .toList();
        if (remaining.isEmpty()) {
            closeWorkspace();
        } else {
            currentWorkspace = new WorkspaceModel(remaining);
            notifyListeners();
        }
        return currentWorkspace;
    }

    public void closeWorkspace() {
        workspaceService.closeWorkspace();
        currentWorkspace = WorkspaceModel.empty();
        notifyListeners();
    }

    private void notifyListeners() {
        WorkspaceModel snapshot = currentWorkspace;
        for (Consumer<WorkspaceModel> listener : listeners) {
            listener.accept(snapshot);
        }
    }
}
