package rkcc.studio.workspace;

import rkcc.studio.editor.LineEnding;
import rkcc.studio.settings.RecentProjectsStore;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * Handles file I/O, workspace directory inspection, and recent project tracking.
 */
public final class WorkspaceService {

    private final RecentProjectsStore recentProjectsStore;
    private final Clock clock;
    private WorkspaceSummary activeWorkspace;

    public WorkspaceService(RecentProjectsStore recentProjectsStore) {
        this(recentProjectsStore, Clock.systemUTC());
    }

    public WorkspaceService(RecentProjectsStore recentProjectsStore, Clock clock) {
        this.recentProjectsStore = Objects.requireNonNull(
            recentProjectsStore, "recentProjectsStore must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    public Optional<WorkspaceSummary> activeWorkspace() {
        return Optional.ofNullable(activeWorkspace);
    }

    public void closeWorkspace() {
        this.activeWorkspace = null;
    }

    public WorkspaceSummary openFolder(Path folder) throws IOException {
        Objects.requireNonNull(folder, "folder must not be null");
        Path normalized = folder.toAbsolutePath().normalize();
        if (!Files.isDirectory(normalized)) {
            throw new IOException("Selected path is not an accessible directory: " + normalized);
        }

        int fileCount = 0;
        int dirCount = 0;
        try (Stream<Path> children = Files.list(normalized)) {
            for (Path child : children.toList()) {
                if (Files.isDirectory(child)) {
                    dirCount++;
                } else {
                    fileCount++;
                }
            }
        }

        String name = normalized.getFileName() != null
            ? normalized.getFileName().toString()
            : normalized.toString();

        WorkspaceSummary summary = new WorkspaceSummary(normalized, name, fileCount, dirCount);
        this.activeWorkspace = summary;
        recordFolderRecent(normalized);
        return summary;
    }

    public void recordFolderRecent(Path folder) throws IOException {
        recentProjectsStore.record(
            new RecentEntry(folder.toAbsolutePath().normalize(), RecentEntry.EntryKind.FOLDER, clock.instant()));
    }

    public String readFile(Path file) throws IOException {
        Objects.requireNonNull(file, "file must not be null");
        Path normalized = file.toAbsolutePath().normalize();
        if (!Files.isRegularFile(normalized)) {
            throw new IOException("Selected path is not an accessible file: " + normalized);
        }
        byte[] rawBytes = Files.readAllBytes(normalized);
        String content = decodeUtf8(rawBytes, normalized);
        recentProjectsStore.record(
            new RecentEntry(normalized, RecentEntry.EntryKind.FILE, clock.instant()));
        return content;
    }

    public FileDocumentData readFileDocument(Path file) throws IOException {
        String rawContent = readFile(file);
        LineEnding lineEnding = LineEnding.detect(rawContent);
        String normalizedText = LineEnding.normalizeToLf(rawContent);
        return new FileDocumentData(
            file.toAbsolutePath().normalize(),
            normalizedText,
            lineEnding,
            StandardCharsets.UTF_8
        );
    }

    public List<Path> listImmediateEntries(Path directory) throws IOException {
        Objects.requireNonNull(directory, "directory must not be null");
        Path normalized = directory.toAbsolutePath().normalize();
        if (!Files.isDirectory(normalized)) {
            return List.of();
        }
        try (Stream<Path> children = Files.list(normalized)) {
            return children
                .sorted(Comparator
                    .comparing((Path p) -> !Files.isDirectory(p))
                    .thenComparing(p -> p.getFileName().toString(), String.CASE_INSENSITIVE_ORDER))
                .toList();
        }
    }

    private static String decodeUtf8(byte[] bytes, Path file) throws IOException {
        var decoder = StandardCharsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT);
        try {
            String decoded = decoder.decode(ByteBuffer.wrap(bytes)).toString();
            return decoded.startsWith("\uFEFF") ? decoded.substring(1) : decoded;
        } catch (CharacterCodingException ex) {
            throw new IOException(
                "Unsupported file encoding or binary content (UTF-8 expected): " + file,
                ex
            );
        }
    }

    public void writeFile(Path file, String content) throws IOException {
        Objects.requireNonNull(file, "file must not be null");
        Objects.requireNonNull(content, "content must not be null");
        Path normalized = file.toAbsolutePath().normalize();
        Path parent = normalized.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        Files.writeString(normalized, content, StandardCharsets.UTF_8);
        recentProjectsStore.record(
            new RecentEntry(normalized, RecentEntry.EntryKind.FILE, clock.instant()));
    }

    public List<RecentEntry> recentEntries() {
        return recentProjectsStore.load();
    }

    public void clearRecentEntries() throws IOException {
        recentProjectsStore.clear();
    }
}
