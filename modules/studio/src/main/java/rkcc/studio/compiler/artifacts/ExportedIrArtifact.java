package rkcc.studio.compiler.artifacts;

import java.nio.file.Path;

/**
 * Extensible descriptor for future IR, CFG, Alias Analysis, Points-to Analysis, or LLVM IR outputs
 * without tying Compiler Explorer to a fixed IR schema yet.
 */
public record ExportedIrArtifact(
    String formatId,
    String title,
    String content,
    Path sourceArtifactPath
) {

    public ExportedIrArtifact {
        formatId = (formatId == null || formatId.isBlank()) ? "ir" : formatId;
        title = (title == null || title.isBlank()) ? "Intermediate Representation" : title;
        content = content == null ? "" : content;
    }
}
