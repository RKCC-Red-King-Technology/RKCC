package rkcc.studio.compiler.artifacts;

import java.nio.file.Path;
import java.time.Instant;
import java.util.Objects;

/**
 * Metadata for an actual build artifact verified on disk and bound to the compilation ID that
 * produced it so stale artifacts are never mistaken for fresh build outputs.
 */
public record CompilerArtifact(
    Path path,
    ArtifactType type,
    long sizeBytes,
    Instant lastModified,
    String buildId,
    boolean runnable,
    boolean stale,
    String notes
) {

    public CompilerArtifact {
        path = Objects.requireNonNull(path, "path must not be null").toAbsolutePath().normalize();
        type = type == null ? ArtifactType.OTHER : type;
        buildId = buildId == null ? "" : buildId;
        notes = notes == null ? "" : notes;
    }

    public String fileName() {
        return path.getFileName() != null ? path.getFileName().toString() : path.toString();
    }

    public CompilerArtifact markStale() {
        return new CompilerArtifact(path, type, sizeBytes, lastModified, buildId, false, true, notes);
    }
}
