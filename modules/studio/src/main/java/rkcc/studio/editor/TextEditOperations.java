package rkcc.studio.editor;

import java.util.Objects;
import java.util.Set;

/**
 * Pure text transformation operations for indentation, line manipulation, comments, and selection.
 */
public final class TextEditOperations {

    public record TextChangeResult(String text, int selectionStart, int selectionEnd) {
    }

    private TextEditOperations() {
    }

    public static TextChangeResult indentLines(
        String text,
        int selStart,
        int selEnd,
        int tabWidth,
        boolean insertSpaces
    ) {
        Objects.requireNonNull(text, "text must not be null");
        String indent = insertSpaces ? " ".repeat(Math.max(1, tabWidth)) : "\t";
        if (selStart == selEnd && !hasLineBreakBetween(text, selStart, selEnd)) {
            String updated = text.substring(0, selStart) + indent + text.substring(selEnd);
            int caret = selStart + indent.length();
            return new TextChangeResult(updated, caret, caret);
        }

        int blockStart = lineStart(text, selStart);
        int blockEnd = selEnd > selStart && selEnd > 0 && text.charAt(selEnd - 1) == '\n'
            ? selEnd - 1
            : lineEnd(text, selEnd);

        String block = text.substring(blockStart, blockEnd);
        String[] lines = block.split("\n", -1);
        StringBuilder replaced = new StringBuilder();
        for (int i = 0; i < lines.length; i++) {
            if (i > 0) {
                replaced.append('\n');
            }
            replaced.append(indent).append(lines[i]);
        }

        String updated = text.substring(0, blockStart) + replaced + text.substring(blockEnd);
        int newStart = selStart + indent.length();
        int newEnd = selEnd + (indent.length() * lines.length);
        return new TextChangeResult(updated, newStart, newEnd);
    }

    public static TextChangeResult unindentLines(String text, int selStart, int selEnd, int tabWidth) {
        Objects.requireNonNull(text, "text must not be null");
        int blockStart = lineStart(text, selStart);
        int blockEnd = selEnd > selStart && selEnd > 0 && text.charAt(selEnd - 1) == '\n'
            ? selEnd - 1
            : lineEnd(text, selEnd);

        String block = text.substring(blockStart, blockEnd);
        String[] lines = block.split("\n", -1);
        StringBuilder replaced = new StringBuilder();
        int firstRemoved = 0;
        int totalRemoved = 0;

        for (int i = 0; i < lines.length; i++) {
            if (i > 0) {
                replaced.append('\n');
            }
            String line = lines[i];
            int removed = countLeadingIndentToRemove(line, tabWidth);
            if (i == 0) {
                firstRemoved = removed;
            }
            totalRemoved += removed;
            replaced.append(line.substring(removed));
        }

        String updated = text.substring(0, blockStart) + replaced + text.substring(blockEnd);
        int newStart = Math.max(blockStart, selStart - firstRemoved);
        int newEnd = Math.max(newStart, selEnd - totalRemoved);
        return new TextChangeResult(updated, newStart, newEnd);
    }

    public static String computeAutoIndentForNewline(String text, int caretOffset, int tabWidth, boolean insertSpaces) {
        return computeAutoIndentForNewline(text, caretOffset, tabWidth, insertSpaces, Set.of("{", ":"));
    }

    public static String computeAutoIndentForNewline(
        String text,
        int caretOffset,
        int tabWidth,
        boolean insertSpaces,
        Set<String> increaseSuffixes
    ) {
        Objects.requireNonNull(text, "text must not be null");
        int clamped = Math.max(0, Math.min(caretOffset, text.length()));
        int start = lineStart(text, clamped);
        String beforeCaretOnLine = text.substring(start, clamped);
        StringBuilder leading = new StringBuilder();
        for (int i = 0; i < beforeCaretOnLine.length(); i++) {
            char c = beforeCaretOnLine.charAt(i);
            if (c == ' ' || c == '\t') {
                leading.append(c);
            } else {
                break;
            }
        }
        String trimmed = beforeCaretOnLine.trim();
        boolean increase = false;
        if (increaseSuffixes != null) {
            for (String suffix : increaseSuffixes) {
                if (trimmed.endsWith(suffix)) {
                    increase = true;
                    break;
                }
            }
        }
        if (increase) {
            leading.append(insertSpaces ? " ".repeat(Math.max(1, tabWidth)) : "\t");
        }
        return leading.toString();
    }

    public static TextChangeResult deleteLines(String text, int selStart, int selEnd) {
        Objects.requireNonNull(text, "text must not be null");
        if (text.isEmpty()) {
            return new TextChangeResult("", 0, 0);
        }
        int blockStart = lineStart(text, selStart);
        int blockEnd = lineEnd(text, selEnd);
        int removeFrom = blockStart;
        int removeTo = blockEnd;
        if (blockEnd < text.length() && text.charAt(blockEnd) == '\n') {
            removeTo = blockEnd + 1;
        } else if (blockStart > 0 && text.charAt(blockStart - 1) == '\n') {
            removeFrom = blockStart - 1;
        }
        String updated = text.substring(0, removeFrom) + text.substring(removeTo);
        int newCaret = Math.min(blockStart, updated.length());
        return new TextChangeResult(updated, newCaret, newCaret);
    }

    public static TextChangeResult insertLineAbove(String text, int caretOffset) {
        Objects.requireNonNull(text, "text must not be null");
        int start = lineStart(text, caretOffset);
        String lineIndent = leadingWhitespace(text, start);
        String updated = text.substring(0, start) + lineIndent + "\n" + text.substring(start);
        int newCaret = start + lineIndent.length();
        return new TextChangeResult(updated, newCaret, newCaret);
    }

    public static TextChangeResult insertLineBelow(String text, int caretOffset, int tabWidth, boolean insertSpaces, Set<String> increaseSuffixes) {
        Objects.requireNonNull(text, "text must not be null");
        int end = lineEnd(text, caretOffset);
        String indent = computeAutoIndentForNewline(text, end, tabWidth, insertSpaces, increaseSuffixes);
        String updated = text.substring(0, end) + "\n" + indent + text.substring(end);
        int newCaret = end + 1 + indent.length();
        return new TextChangeResult(updated, newCaret, newCaret);
    }

    public static TextChangeResult toggleBlockComment(
        String text,
        int selStart,
        int selEnd,
        String blockStart,
        String blockEnd
    ) {
        Objects.requireNonNull(text, "text must not be null");
        if (blockStart == null || blockStart.isBlank() || blockEnd == null || blockEnd.isBlank()) {
            return new TextChangeResult(text, selStart, selEnd);
        }
        int safeStart = Math.max(0, Math.min(selStart, text.length()));
        int safeEnd = Math.max(safeStart, Math.min(selEnd, text.length()));
        if (safeStart == safeEnd) {
            safeStart = lineStart(text, safeStart);
            safeEnd = lineEnd(text, safeEnd);
        }
        String selected = text.substring(safeStart, safeEnd);
        String trimmed = selected.trim();
        if (trimmed.startsWith(blockStart) && trimmed.endsWith(blockEnd) && trimmed.length() >= blockStart.length() + blockEnd.length()) {
            int openRel = selected.indexOf(blockStart);
            int closeRel = selected.lastIndexOf(blockEnd);
            String inner = selected.substring(openRel + blockStart.length(), closeRel);
            if (inner.startsWith(" ") && inner.endsWith(" ") && inner.length() >= 2) {
                inner = inner.substring(1, inner.length() - 1);
            }
            String replacement = selected.substring(0, openRel) + inner + selected.substring(closeRel + blockEnd.length());
            String updated = text.substring(0, safeStart) + replacement + text.substring(safeEnd);
            return new TextChangeResult(updated, safeStart, safeStart + replacement.length());
        }
        String wrapped = blockStart + " " + selected + " " + blockEnd;
        String updated = text.substring(0, safeStart) + wrapped + text.substring(safeEnd);
        return new TextChangeResult(updated, safeStart, safeStart + wrapped.length());
    }

    public static TextChangeResult trimTrailingWhitespace(String text, int caretOffset) {
        Objects.requireNonNull(text, "text must not be null");
        String[] lines = text.split("\n", -1);
        StringBuilder out = new StringBuilder(text.length());
        for (int i = 0; i < lines.length; i++) {
            if (i > 0) {
                out.append('\n');
            }
            String line = lines[i];
            int end = line.length();
            while (end > 0 && (line.charAt(end - 1) == ' ' || line.charAt(end - 1) == '\t')) {
                end--;
            }
            out.append(line, 0, end);
        }
        String updated = out.toString();
        int newCaret = Math.min(caretOffset, updated.length());
        return new TextChangeResult(updated, newCaret, newCaret);
    }

    public static TextChangeResult convertIndentationToSpaces(String text, int tabWidth) {
        Objects.requireNonNull(text, "text must not be null");
        String spaces = " ".repeat(Math.max(1, tabWidth));
        String[] lines = text.split("\n", -1);
        StringBuilder out = new StringBuilder(text.length());
        for (int i = 0; i < lines.length; i++) {
            if (i > 0) {
                out.append('\n');
            }
            String line = lines[i];
            int idx = 0;
            StringBuilder prefix = new StringBuilder();
            while (idx < line.length() && (line.charAt(idx) == ' ' || line.charAt(idx) == '\t')) {
                prefix.append(line.charAt(idx) == '\t' ? spaces : " ");
                idx++;
            }
            out.append(prefix).append(line.substring(idx));
        }
        String updated = out.toString();
        return new TextChangeResult(updated, 0, 0);
    }

    public static TextChangeResult convertIndentationToTabs(String text, int tabWidth) {
        Objects.requireNonNull(text, "text must not be null");
        int width = Math.max(1, tabWidth);
        String[] lines = text.split("\n", -1);
        StringBuilder out = new StringBuilder(text.length());
        for (int i = 0; i < lines.length; i++) {
            if (i > 0) {
                out.append('\n');
            }
            String line = lines[i];
            int idx = 0;
            int spaceCount = 0;
            StringBuilder prefix = new StringBuilder();
            while (idx < line.length() && (line.charAt(idx) == ' ' || line.charAt(idx) == '\t')) {
                if (line.charAt(idx) == '\t') {
                    if (spaceCount > 0) {
                        prefix.append(" ".repeat(spaceCount));
                        spaceCount = 0;
                    }
                    prefix.append('\t');
                } else {
                    spaceCount++;
                    if (spaceCount == width) {
                        prefix.append('\t');
                        spaceCount = 0;
                    }
                }
                idx++;
            }
            if (spaceCount > 0) {
                prefix.append(" ".repeat(spaceCount));
            }
            out.append(prefix).append(line.substring(idx));
        }
        String updated = out.toString();
        return new TextChangeResult(updated, 0, 0);
    }

    private static String leadingWhitespace(String text, int lineStartOffset) {
        int i = lineStartOffset;
        while (i < text.length() && (text.charAt(i) == ' ' || text.charAt(i) == '\t')) {
            i++;
        }
        return text.substring(lineStartOffset, i);
    }

    public static TextChangeResult duplicateLine(String text, int caretOffset) {
        Objects.requireNonNull(text, "text must not be null");
        int start = lineStart(text, caretOffset);
        int end = lineEnd(text, caretOffset);
        String line = text.substring(start, end);
        String updated = text.substring(0, end) + "\n" + line + text.substring(end);
        int offsetWithinLine = Math.max(0, caretOffset - start);
        int newCaret = end + 1 + Math.min(offsetWithinLine, line.length());
        return new TextChangeResult(updated, newCaret, newCaret);
    }

    public static TextChangeResult moveLineUp(String text, int caretOffset) {
        Objects.requireNonNull(text, "text must not be null");
        int currStart = lineStart(text, caretOffset);
        if (currStart == 0) {
            return new TextChangeResult(text, caretOffset, caretOffset);
        }
        int currEnd = lineEnd(text, caretOffset);
        int prevEnd = currStart - 1;
        int prevStart = lineStart(text, prevEnd);

        String prevLine = text.substring(prevStart, prevEnd);
        String currLine = text.substring(currStart, currEnd);
        int offsetInCurr = caretOffset - currStart;

        String updated = text.substring(0, prevStart) + currLine + "\n" + prevLine + text.substring(currEnd);
        int newCaret = prevStart + Math.min(offsetInCurr, currLine.length());
        return new TextChangeResult(updated, newCaret, newCaret);
    }

    public static TextChangeResult moveLineDown(String text, int caretOffset) {
        Objects.requireNonNull(text, "text must not be null");
        int currStart = lineStart(text, caretOffset);
        int currEnd = lineEnd(text, caretOffset);
        if (currEnd >= text.length()) {
            return new TextChangeResult(text, caretOffset, caretOffset);
        }
        int nextStart = currEnd + 1;
        int nextEnd = lineEnd(text, nextStart);

        String currLine = text.substring(currStart, currEnd);
        String nextLine = text.substring(nextStart, nextEnd);
        int offsetInCurr = caretOffset - currStart;

        String updated = text.substring(0, currStart) + nextLine + "\n" + currLine + text.substring(nextEnd);
        int newCurrStart = currStart + nextLine.length() + 1;
        int newCaret = newCurrStart + Math.min(offsetInCurr, currLine.length());
        return new TextChangeResult(updated, newCaret, newCaret);
    }

    public static TextChangeResult toggleLineComment(
        String text,
        int selStart,
        int selEnd,
        String commentPrefix
    ) {
        Objects.requireNonNull(text, "text must not be null");
        if (commentPrefix == null || commentPrefix.isBlank()) {
            return new TextChangeResult(text, selStart, selEnd);
        }
        int blockStart = lineStart(text, selStart);
        int blockEnd = selEnd > selStart && selEnd > 0 && text.charAt(selEnd - 1) == '\n'
            ? selEnd - 1
            : lineEnd(text, selEnd);

        String block = text.substring(blockStart, blockEnd);
        String[] lines = block.split("\n", -1);
        boolean allCommented = true;
        for (String line : lines) {
            if (!line.isBlank() && !line.stripLeading().startsWith(commentPrefix)) {
                allCommented = false;
                break;
            }
        }

        String token = commentPrefix + " ";
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < lines.length; i++) {
            if (i > 0) {
                out.append('\n');
            }
            String line = lines[i];
            if (allCommented) {
                int idx = line.indexOf(commentPrefix);
                if (idx >= 0) {
                    int removeEnd = idx + commentPrefix.length();
                    if (removeEnd < line.length() && line.charAt(removeEnd) == ' ') {
                        removeEnd++;
                    }
                    out.append(line, 0, idx).append(line.substring(removeEnd));
                } else {
                    out.append(line);
                }
            } else {
                out.append(line.isBlank() ? line : token + line);
            }
        }

        String updated = text.substring(0, blockStart) + out + text.substring(blockEnd);
        return new TextChangeResult(updated, blockStart, blockStart + out.length());
    }

    public static int lineStart(String text, int offset) {
        int clamped = Math.max(0, Math.min(offset, text.length()));
        int idx = text.lastIndexOf('\n', Math.max(0, clamped - 1));
        return idx < 0 ? 0 : idx + 1;
    }

    public static int lineEnd(String text, int offset) {
        int clamped = Math.max(0, Math.min(offset, text.length()));
        int idx = text.indexOf('\n', clamped);
        return idx < 0 ? text.length() : idx;
    }

    public static int offsetForLineColumn(String text, int oneBasedLine, int oneBasedColumn) {
        if (text.isEmpty() || oneBasedLine <= 1) {
            int end = lineEnd(text, 0);
            return Math.min(Math.max(0, oneBasedColumn - 1), end);
        }
        int line = 1;
        int idx = 0;
        while (line < oneBasedLine && idx < text.length()) {
            if (text.charAt(idx) == '\n') {
                line++;
            }
            idx++;
        }
        int end = lineEnd(text, idx);
        return Math.min(idx + Math.max(0, oneBasedColumn - 1), end);
    }

    private static boolean hasLineBreakBetween(String text, int start, int end) {
        int safeStart = Math.max(0, start);
        int safeEnd = Math.min(text.length(), end);
        for (int i = safeStart; i < safeEnd; i++) {
            if (text.charAt(i) == '\n') {
                return true;
            }
        }
        return false;
    }

    private static int countLeadingIndentToRemove(String line, int tabWidth) {
        if (line.startsWith("\t")) {
            return 1;
        }
        int spaces = 0;
        while (spaces < line.length() && spaces < tabWidth && line.charAt(spaces) == ' ') {
            spaces++;
        }
        return spaces;
    }
}
