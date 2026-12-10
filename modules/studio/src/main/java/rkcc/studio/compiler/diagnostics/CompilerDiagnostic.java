package rkcc.studio.compiler.diagnostics;

import rkcc.studio.compiler.capabilities.CompilationStage;

import java.nio.file.Path;
import java.util.Objects;

/**
 * Immutable structured compiler diagnostic preserving zero/negative unknown positions honestly
 * without fabricating source coordinates.
 */
public record CompilerDiagnostic(
    DiagnosticSeverity severity,
    String code,
    Path filePath,
    int line,
    int column,
    CompilationStage stage,
    String message,
    String rawLine
) {

    public CompilerDiagnostic {
        severity = severity == null ? DiagnosticSeverity.ERROR : severity;
        code = code == null ? "" : code.trim();
        stage = stage == null ? CompilationStage.UNKNOWN : stage;
        message = Objects.requireNonNull(message, "message must not be null").trim();
        rawLine = rawLine == null ? message : rawLine;
    }

    public boolean hasSourceLocation() {
        return line > 0;
    }

    public String locationDisplay() {
        if (line <= 0) {
            return filePath != null && filePath.getFileName() != null
                ? filePath.getFileName().toString()
                : "Unknown";
        }
        String file = filePath != null && filePath.getFileName() != null
            ? filePath.getFileName().toString()
            : "";
        String prefix = file.isEmpty() ? "" : file + ":";
        return column > 0 ? prefix + line + ":" + column : prefix + line;
    }
}
