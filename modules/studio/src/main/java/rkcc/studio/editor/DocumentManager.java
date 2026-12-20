package rkcc.studio.editor;

import rkcc.studio.workspace.FileDocumentData;
import rkcc.studio.workspace.WorkspaceService;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Manages open documents, active document switching, unique untitled naming, and persistence.
 */
public final class DocumentManager {

    private final WorkspaceService workspaceService;
    private final List<DocumentModel> openDocuments = new ArrayList<>();
    private DocumentModel activeDocument;
    private int untitledSequence = 1;

    public DocumentManager(WorkspaceService workspaceService) {
        this.workspaceService = Objects.requireNonNull(workspaceService, "workspaceService must not be null");
    }

    public DocumentModel createUntitled() {
        String name = nextUntitledName();
        DocumentModel doc = new DocumentModel(name);
        openDocuments.add(doc);
        activeDocument = doc;
        return doc;
    }

    public DocumentModel openFile(Path filePath) throws IOException {
        Objects.requireNonNull(filePath, "filePath must not be null");
        Path normalized = filePath.toAbsolutePath().normalize();
        for (DocumentModel existing : openDocuments) {
            if (normalized.equals(existing.filePath())) {
                activeDocument = existing;
                return existing;
            }
        }
        return openLoaded(workspaceService.readFileDocument(normalized));
    }

    /** Registers a file that was already read (possibly on a background thread). Call on the FX thread. */
    public DocumentModel openLoaded(FileDocumentData loaded) {
        Objects.requireNonNull(loaded, "loaded must not be null");
        Path normalized = loaded.filePath().toAbsolutePath().normalize();
        for (DocumentModel existing : openDocuments) {
            if (normalized.equals(existing.filePath())) {
                activeDocument = existing;
                return existing;
            }
        }
    DocumentModel doc = new DocumentModel(
        loaded.filePath(),
        loaded.filePath().getFileName() != null
            ? loaded.filePath().getFileName().toString()
            : loaded.filePath().toString(),
        loaded.normalizedText(),
        loaded.lineEnding()
    );
    doc.setEncoding(loaded.encoding());
    openDocuments.add(doc);
    activeDocument = doc;
    return doc;
}

    public void saveDocument(DocumentModel doc) throws IOException {
        Objects.requireNonNull(doc, "doc must not be null");
        if (doc.filePath() == null) {
            throw new IllegalStateException("Cannot save untitled document without target path");
        }
        saveDocumentAs(doc, doc.filePath());
    }

    public void saveDocumentAs(DocumentModel doc, Path targetPath) throws IOException {
        Objects.requireNonNull(doc, "doc must not be null");
        Objects.requireNonNull(targetPath, "targetPath must not be null");
        Path normalized = targetPath.toAbsolutePath().normalize();
        String outputContent = doc.lineEnding().applyToLfText(doc.currentText());
        workspaceService.writeFile(normalized, outputContent);
        doc.markSaved(normalized, doc.currentText());
    }

    public List<DocumentModel> saveAll() throws IOException {
        List<DocumentModel> saved = new ArrayList<>();
        for (DocumentModel doc : openDocuments) {
            if (doc.isDirty() && doc.filePath() != null) {
                saveDocument(doc);
                saved.add(doc);
            }
        }
        return saved;
    }

    public void setActiveDocument(DocumentModel doc) {
        if (doc != null && openDocuments.contains(doc)) {
            this.activeDocument = doc;
        }
    }

    public Optional<DocumentModel> activeDocument() {
        return Optional.ofNullable(activeDocument);
    }

    public Optional<DocumentModel> findById(UUID id) {
        return openDocuments.stream().filter(d -> d.id().equals(id)).findFirst();
    }

    public List<DocumentModel> openDocuments() {
        return Collections.unmodifiableList(openDocuments);
    }

    public Optional<DocumentModel> switchNext() {
        if (openDocuments.size() <= 1 || activeDocument == null) {
            return Optional.ofNullable(activeDocument);
        }
        int idx = openDocuments.indexOf(activeDocument);
        activeDocument = openDocuments.get((idx + 1) % openDocuments.size());
        return Optional.of(activeDocument);
    }

    public void closeDocument(DocumentModel doc) {
        int idx = openDocuments.indexOf(doc);
        if (idx < 0) {
            return;
        }
        openDocuments.remove(idx);
        if (doc.equals(activeDocument)) {
            if (openDocuments.isEmpty()) {
                activeDocument = null;
            } else {
                int nextIdx = Math.min(idx, openDocuments.size() - 1);
                activeDocument = openDocuments.get(nextIdx);
            }
        }
    }

    public List<DocumentModel> otherDocuments(DocumentModel keep) {
        return openDocuments.stream().filter(d -> !d.equals(keep)).toList();
    }

    public boolean hasDirtyDocuments() {
        return openDocuments.stream().anyMatch(DocumentModel::isDirty);
    }

    public List<DocumentModel> dirtyDocuments() {
        return openDocuments.stream().filter(DocumentModel::isDirty).toList();
    }

    public List<DocumentModel> rebaseOpenDocuments(Path oldPath, Path newPath) {
        Objects.requireNonNull(oldPath, "oldPath must not be null");
        Objects.requireNonNull(newPath, "newPath must not be null");
        Path normOld = oldPath.toAbsolutePath().normalize();
        Path normNew = newPath.toAbsolutePath().normalize();
        List<DocumentModel> updated = new ArrayList<>();
        for (DocumentModel doc : openDocuments) {
            Path docPath = doc.filePath();
            if (docPath == null) {
                continue;
            }
            if (docPath.equals(normOld)) {
                doc.rebaseFilePath(normNew);
                updated.add(doc);
            } else if (docPath.startsWith(normOld)) {
                Path rel = normOld.relativize(docPath);
                doc.rebaseFilePath(normNew.resolve(rel));
                updated.add(doc);
            }
        }
        return updated;
    }

    public Optional<DocumentModel> findByPath(Path filePath) {
        if (filePath == null) {
            return Optional.empty();
        }
        Path norm = filePath.toAbsolutePath().normalize();
        return openDocuments.stream().filter(d -> norm.equals(d.filePath())).findFirst();
    }

    private String nextUntitledName() {
        while (true) {
            String candidate = "Untitled-" + untitledSequence++;
            boolean exists = openDocuments.stream()
                .anyMatch(d -> d.filePath() == null && candidate.equals(d.displayName()));
            if (!exists) {
                return candidate;
            }
        }
    }
}
