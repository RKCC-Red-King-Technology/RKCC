package rkcc.studio.ui.editor;

import rkcc.studio.compiler.diagnostics.CompilerDiagnostic;
import rkcc.studio.compiler.diagnostics.DiagnosticSeverity;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Computes inline editor ranges, gutter severities, and hover tooltip text
 * from structured {@link CompilerDiagnostic} entries.
 */
public final class DiagnosticMarkerHelper {

    public record DiagnosticMarker(
        int startOffset,
        int endOffset,
        int zeroBasedLine,
        DiagnosticSeverity severity,
        String tooltipText
    ) {
    }

    private DiagnosticMarkerHelper() {
    }

    public static List<DiagnosticMarker> computeMarkers(String text, List<CompilerDiagnostic> diagnostics) {
        if (text == null || text.isEmpty() || diagnostics == null || diagnostics.isEmpty()) {
            return List.of();
        }
        List<Integer> lineStarts = computeLineStarts(text);
        List<DiagnosticMarker> markers = new ArrayList<>();

        for (CompilerDiagnostic diag : diagnostics) {
            if (diag == null || diag.line() < 1) {
                continue;
            }
            int zeroBasedLine = diag.line() - 1;
            if (zeroBasedLine >= lineStarts.size()) {
                continue;
            }

            int lineStart = lineStarts.get(zeroBasedLine);
            int rawEnd = (zeroBasedLine + 1 < lineStarts.size())
                ? lineStarts.get(zeroBasedLine + 1) - 1
                : text.length();
            int lineEnd = (rawEnd > lineStart && text.charAt(rawEnd - 1) == '\r') ? rawEnd - 1 : rawEnd;

            if (lineEnd <= lineStart) {
                continue;
            }

            int startOffset;
            int endOffset;
            if (diag.column() >= 1) {
                int target = Math.min(lineStart + (diag.column() - 1), lineEnd - 1);
                startOffset = Math.max(lineStart, target);
                endOffset = expandTokenEnd(text, startOffset, lineEnd);
            } else {
                int firstNonWs = lineStart;
                while (firstNonWs < lineEnd && Character.isWhitespace(text.charAt(firstNonWs))) {
                    firstNonWs++;
                }
                int lastNonWs = lineEnd;
                while (lastNonWs > firstNonWs && Character.isWhitespace(text.charAt(lastNonWs - 1))) {
                    lastNonWs--;
                }
                if (lastNonWs > firstNonWs) {
                    startOffset = firstNonWs;
                    endOffset = lastNonWs;
                } else {
                    startOffset = lineStart;
                    endOffset = lineEnd;
                }
            }

            if (endOffset > startOffset) {
                markers.add(new DiagnosticMarker(
                    startOffset,
                    endOffset,
                    zeroBasedLine,
                    diag.severity(),
                    formatTooltip(diag)
                ));
            }
        }
        return List.copyOf(markers);
    }

    public static List<CompilerDiagnostic> filterForDocument(
        Path documentPath,
        Path compiledSourcePath,
        List<CompilerDiagnostic> diagnostics
    ) {
        if (documentPath == null || diagnostics == null || diagnostics.isEmpty()) {
            return List.of();
        }
        Path normDoc = documentPath.toAbsolutePath().normalize();
        Path normCompiled = compiledSourcePath != null ? compiledSourcePath.toAbsolutePath().normalize() : null;

        List<CompilerDiagnostic> matching = new ArrayList<>();
        for (CompilerDiagnostic diag : diagnostics) {
            if (diag == null) {
                continue;
            }
            if (diag.filePath() != null) {
                if (normDoc.equals(diag.filePath().toAbsolutePath().normalize())) {
                    matching.add(diag);
                }
            } else if (normDoc.equals(normCompiled)) {
                matching.add(diag);
            }
        }
        return List.copyOf(matching);
    }

    public static String styleClassFor(DiagnosticSeverity severity) {
        if (severity == null) {
            return "diagnostic-error";
        }
        return switch (severity) {
            case ERROR -> "diagnostic-error";
            case WARNING -> "diagnostic-warning";
            case INFO -> "diagnostic-info";
            case HINT -> "diagnostic-hint";
        };
    }

    public static Optional<DiagnosticSeverity> highestSeverityForLine(
        List<DiagnosticMarker> markers,
        int zeroBasedLine
    ) {
        if (markers == null || markers.isEmpty()) {
            return Optional.empty();
        }
        DiagnosticSeverity highest = null;
        for (DiagnosticMarker marker : markers) {
            if (marker.zeroBasedLine() != zeroBasedLine) {
                continue;
            }
            if (highest == null || rank(marker.severity()) > rank(highest)) {
                highest = marker.severity();
            }
        }
        return Optional.ofNullable(highest);
    }

    public static Optional<String> tooltipForLine(List<DiagnosticMarker> markers, int zeroBasedLine) {
        if (markers == null || markers.isEmpty()) {
            return Optional.empty();
        }
        Set<String> messages = new LinkedHashSet<>();
        for (DiagnosticMarker marker : markers) {
            if (marker.zeroBasedLine() == zeroBasedLine) {
                messages.add(marker.tooltipText());
            }
        }
        return messages.isEmpty() ? Optional.empty() : Optional.of(String.join("\n", messages));
    }

    public static Optional<String> tooltipAtOffset(List<DiagnosticMarker> markers, int offset) {
        if (markers == null || markers.isEmpty() || offset < 0) {
            return Optional.empty();
        }
        Set<String> messages = new LinkedHashSet<>();
        for (DiagnosticMarker marker : markers) {
            if (offset >= marker.startOffset() && offset < marker.endOffset()) {
                messages.add(marker.tooltipText());
            }
        }
        return messages.isEmpty() ? Optional.empty() : Optional.of(String.join("\n", messages));
    }

    public static Optional<DiagnosticSeverity> severityAtOffset(List<DiagnosticMarker> markers, int offset) {
        if (markers == null || markers.isEmpty() || offset < 0) {
            return Optional.empty();
        }
        DiagnosticSeverity highest = null;
        for (DiagnosticMarker marker : markers) {
            if (offset >= marker.startOffset() && offset < marker.endOffset()) {
                if (highest == null || rank(marker.severity()) > rank(highest)) {
                    highest = marker.severity();
                }
            }
        }
        return Optional.ofNullable(highest);
    }

    static String formatTooltip(CompilerDiagnostic diag) {
        StringBuilder sb = new StringBuilder();
        sb.append('[').append(diag.severity().name()).append(']');
        if (!diag.code().isEmpty()) {
            sb.append(" [").append(diag.code()).append(']');
        }
        sb.append(' ').append(diag.message());
        if (diag.line() > 0) {
            sb.append(" (Line ").append(diag.line());
            if (diag.column() > 0) {
                sb.append(", Col ").append(diag.column());
            }
            sb.append(')');
        }
        return sb.toString();
    }

    private static int expandTokenEnd(String text, int startOffset, int lineEnd) {
        int end = startOffset + 1;
        if (Character.isJavaIdentifierPart(text.charAt(startOffset))) {
            while (end < lineEnd && Character.isJavaIdentifierPart(text.charAt(end))) {
                end++;
            }
        }
        return Math.min(lineEnd, end);
    }

    private static List<Integer> computeLineStarts(String text) {
        List<Integer> starts = new ArrayList<>();
        starts.add(0);
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) == '\n') {
                starts.add(i + 1);
            }
        }
        return starts;
    }

    private static int rank(DiagnosticSeverity severity) {
        if (severity == null) {
            return 0;
        }
        return switch (severity) {
            case HINT -> 0;
            case INFO -> 1;
            case WARNING -> 2;
            case ERROR -> 3;
        };
    }
}
