package rkcc.studio.editor;

import rkcc.studio.language.LanguageDefinition;
import rkcc.studio.language.LanguageDetector;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * Engine-independent document state representing an open buffer or file,
 * shareable across split editor groups with synchronized edits and manual language override.
 */
public final class DocumentModel {

    public record TextSyncEvent(Object source, String text) {
    }

    private final UUID id;
    private final List<Consumer<TextSyncEvent>> textSyncListeners = new CopyOnWriteArrayList<>();
    private Path filePath;
    private String untitledName;
    private String savedText;
    private String currentText;
    private LineEnding lineEnding;
    private Charset encoding;
    private String manualLanguageId;
    private int caretOffset;
    private int anchorOffset;

    public DocumentModel(String untitledName) {
        this(null, Objects.requireNonNull(untitledName, "untitledName must not be null"), "", LineEnding.detect(""));
    }

    public DocumentModel(Path filePath, String untitledName, String lfContent, LineEnding lineEnding) {
        this.id = UUID.randomUUID();
        this.filePath = filePath != null ? filePath.toAbsolutePath().normalize() : null;
        this.untitledName = untitledName;
        String safe = LineEnding.normalizeToLf(lfContent != null ? lfContent : "");
        this.savedText = safe;
        this.currentText = safe;
        this.lineEnding = Objects.requireNonNull(lineEnding, "lineEnding must not be null");
        this.encoding = StandardCharsets.UTF_8;
        this.caretOffset = 0;
        this.anchorOffset = 0;
    }

    public UUID id() {
        return id;
    }

    public Path filePath() {
        return filePath;
    }

    public String displayName() {
        if (filePath != null && filePath.getFileName() != null) {
            return filePath.getFileName().toString();
        }
        return untitledName;
    }

    public String currentText() {
        return currentText;
    }

    public void updateText(String newLfText) {
        updateText(newLfText, null);
    }

    public void updateText(String newLfText, Object source) {
        String normalized = LineEnding.normalizeToLf(newLfText != null ? newLfText : "");
        if (Objects.equals(this.currentText, normalized)) {
            return;
        }
        this.currentText = normalized;
        TextSyncEvent event = new TextSyncEvent(source, normalized);
        for (Consumer<TextSyncEvent> listener : textSyncListeners) {
            listener.accept(event);
        }
    }

    public void addTextSyncListener(Consumer<TextSyncEvent> listener) {
        if (listener != null) {
            textSyncListeners.add(listener);
        }
    }

    public void removeTextSyncListener(Consumer<TextSyncEvent> listener) {
        textSyncListeners.remove(listener);
    }

    public boolean isDirty() {
        return !Objects.equals(savedText, currentText);
    }

    public void markSaved(Path savedPath, String savedLfContent) {
        if (savedPath != null) {
            this.filePath = savedPath.toAbsolutePath().normalize();
        }
        String normalized = LineEnding.normalizeToLf(savedLfContent != null ? savedLfContent : currentText);
        this.savedText = normalized;
        this.currentText = normalized;
    }

    public void rebaseFilePath(Path newFilePath) {
        this.filePath = Objects.requireNonNull(newFilePath, "newFilePath must not be null")
            .toAbsolutePath().normalize();
    }

    public void reloadFromDisk(String lfContent, LineEnding lineEnding) {
        String normalized = LineEnding.normalizeToLf(lfContent != null ? lfContent : "");
        this.savedText = normalized;
        this.currentText = normalized;
        if (lineEnding != null) {
            this.lineEnding = lineEnding;
        }
    }

    public LineEnding lineEnding() {
        return lineEnding;
    }

    public void setLineEnding(LineEnding lineEnding) {
        this.lineEnding = Objects.requireNonNull(lineEnding, "lineEnding must not be null");
    }

    public Charset encoding() {
        return encoding;
    }

    public void setEncoding(Charset encoding) {
        this.encoding = Objects.requireNonNull(encoding, "encoding must not be null");
    }

    public LanguageMode languageMode() {
        if (manualLanguageId != null && !manualLanguageId.isBlank()) {
            return LanguageMode.fromLanguageId(manualLanguageId);
        }
        return LanguageMode.fromPath(filePath);
    }

    public LanguageDefinition resolveLanguage(LanguageDetector detector) {
        return detector.detect(filePath, currentText, manualLanguageId);
    }

    public String manualLanguageId() {
        return manualLanguageId;
    }

    public void setManualLanguageId(String languageId) {
        this.manualLanguageId = (languageId == null || languageId.isBlank()) ? null : languageId.trim();
    }

    public void clearManualLanguageOverride() {
        this.manualLanguageId = null;
    }

    public int caretOffset() {
        return caretOffset;
    }

    public int anchorOffset() {
        return anchorOffset;
    }

    public void updateSelection(int anchorOffset, int caretOffset) {
        this.anchorOffset = Math.max(0, anchorOffset);
        this.caretOffset = Math.max(0, caretOffset);
    }

    public int lineCount() {
        if (currentText.isEmpty()) {
            return 1;
        }
        int lines = 1;
        for (int i = 0; i < currentText.length(); i++) {
            if (currentText.charAt(i) == '\n') {
                lines++;
            }
        }
        return lines;
    }

    public int characterCount() {
        return currentText.length();
    }
}
