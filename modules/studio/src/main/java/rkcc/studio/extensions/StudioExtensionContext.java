package rkcc.studio.extensions;

import rkcc.studio.commands.CommandRegistry;
import rkcc.studio.commands.StudioCommand;
import rkcc.studio.editor.DocumentManager;
import rkcc.studio.editor.DocumentModel;
import rkcc.studio.editor.LanguageMode;
import rkcc.studio.language.CodeSnippet;
import rkcc.studio.language.LanguageDefinition;
import rkcc.studio.language.LanguageRegistry;
import rkcc.studio.language.SnippetRegistry;
import rkcc.studio.workspace.WorkspaceManager;
import rkcc.studio.workspace.WorkspaceModel;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * Permission-scoped extension API boundary exposing read-only workspace/document snapshots,
 * command registration, file-type associations, and change subscriptions without granting
 * unrestricted filesystem write/delete access to untrusted extensions.
 */
public final class StudioExtensionContext {

    public record DocumentSnapshot(
        Path filePath,
        String displayName,
        LanguageMode languageMode,
        boolean dirty,
        int lineCount,
        int caretOffset
    ) {
        public static DocumentSnapshot from(DocumentModel doc) {
            return new DocumentSnapshot(
                doc.filePath(),
                doc.displayName(),
                doc.languageMode(),
                doc.isDirty(),
                doc.lineCount(),
                doc.caretOffset()
            );
        }
    }

    private final WorkspaceManager workspaceManager;
    private final DocumentManager documentManager;
    private final CommandRegistry commandRegistry;
    private final LanguageRegistry languageRegistry;
    private final SnippetRegistry snippetRegistry;
    private final List<Consumer<DocumentSnapshot>> documentChangeListeners = new CopyOnWriteArrayList<>();
    private final Map<String, LanguageMode> fileTypeAssociations = new ConcurrentHashMap<>();

    public StudioExtensionContext(
        WorkspaceManager workspaceManager,
        DocumentManager documentManager,
        CommandRegistry commandRegistry
    ) {
        this(workspaceManager, documentManager, commandRegistry, new LanguageRegistry(), new SnippetRegistry());
    }

    public StudioExtensionContext(
        WorkspaceManager workspaceManager,
        DocumentManager documentManager,
        CommandRegistry commandRegistry,
        LanguageRegistry languageRegistry,
        SnippetRegistry snippetRegistry
    ) {
        this.workspaceManager = Objects.requireNonNull(workspaceManager, "workspaceManager must not be null");
        this.documentManager = Objects.requireNonNull(documentManager, "documentManager must not be null");
        this.commandRegistry = Objects.requireNonNull(commandRegistry, "commandRegistry must not be null");
        this.languageRegistry = Objects.requireNonNull(languageRegistry, "languageRegistry must not be null");
        this.snippetRegistry = Objects.requireNonNull(snippetRegistry, "snippetRegistry must not be null");
    }

    public WorkspaceModel currentWorkspace() {
        return workspaceManager.currentWorkspace();
    }

    public Optional<DocumentSnapshot> activeDocument() {
        return documentManager.activeDocument().map(DocumentSnapshot::from);
    }

    public void registerWorkspaceCommand(StudioCommand command) {
        Objects.requireNonNull(command, "command must not be null");
        commandRegistry.register(command);
    }

    public void onWorkspaceChanged(Consumer<WorkspaceModel> listener) {
        workspaceManager.addWorkspaceListener(listener);
    }

    public void onDocumentChanged(Consumer<DocumentSnapshot> listener) {
        if (listener != null) {
            documentChangeListeners.add(listener);
        }
    }

    public void publishDocumentChange(DocumentModel doc) {
        if (doc == null) {
            return;
        }
        DocumentSnapshot snap = DocumentSnapshot.from(doc);
        for (Consumer<DocumentSnapshot> listener : documentChangeListeners) {
            listener.accept(snap);
        }
    }

    public void registerFileTypeAssociation(String extensionWithoutDot, LanguageMode mode) {
        if (extensionWithoutDot != null && !extensionWithoutDot.isBlank() && mode != null) {
            fileTypeAssociations.put(extensionWithoutDot.trim().toLowerCase(), mode);
        }
    }

    public Optional<LanguageMode> resolveCustomFileAssociation(String extensionWithoutDot) {
        if (extensionWithoutDot == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(fileTypeAssociations.get(extensionWithoutDot.trim().toLowerCase()));
    }

    public void registerLanguage(LanguageDefinition definition) {
        languageRegistry.registerLanguage(definition);
    }

    public void registerSnippet(CodeSnippet snippet) {
        snippetRegistry.registerSnippet(snippet);
    }

    public LanguageRegistry languageRegistry() {
        return languageRegistry;
    }

    public SnippetRegistry snippetRegistry() {
        return snippetRegistry;
    }
}
