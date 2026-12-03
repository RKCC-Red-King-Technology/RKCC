package rkcc.studio.language;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.List;

/**
 * Pure lexical region analyzer detecting collapsible brace, indentation, and Markdown heading blocks.
 */
public final class FoldingEngine {

    public record FoldRegion(int startLine, int endLine, String label) {
        public int spanLines() {
            return endLine - startLine;
        }
    }

    private FoldingEngine() {
    }

    public static List<FoldRegion> computeFoldRegions(
        String text,
        LanguageDefinition language,
        List<SyntaxTokenSpan> spans
    ) {
        if (text == null || text.isEmpty() || language == null) {
            return List.of();
        }
        return switch (language.languageConfiguration().foldingStrategy()) {
            case BRACE -> computeBraceRegions(text, language.bracketConfiguration(), spans);
            case INDENTATION -> computeIndentationRegions(text);
            case MARKDOWN_HEADING -> computeMarkdownHeadingRegions(text);
            case NONE -> List.of();
        };
    }

    private static List<FoldRegion> computeBraceRegions(
        String text,
        BracketConfiguration brackets,
        List<SyntaxTokenSpan> spans
    ) {
        List<FoldRegion> regions = new ArrayList<>();
        Deque<Integer> openLineStack = new ArrayDeque<>();
        int line = 0;
        int len = text.length();

        for (int i = 0; i < len; i++) {
            char c = text.charAt(i);
            if (c == '\n') {
                line++;
                continue;
            }
            if ((c == '{' || c == '}') && BracketMatcher.isIgnoredOffset(i, brackets, spans)) {
                continue;
            }
            if (c == '{') {
                openLineStack.push(line);
            } else if (c == '}' && !openLineStack.isEmpty()) {
                int startLine = openLineStack.pop();
                if (line > startLine) {
                    regions.add(new FoldRegion(startLine, line, "{ ... }"));
                }
            }
        }
        regions.sort(Comparator.comparingInt(FoldRegion::startLine).thenComparingInt(FoldRegion::endLine));
        return deduplicateByStartLine(regions);
    }

    private static List<FoldRegion> computeIndentationRegions(String text) {
        String[] lines = text.split("\n", -1);
        int[] indents = new int[lines.length];
        boolean[] blank = new boolean[lines.length];
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            String stripped = line.stripLeading();
            blank[i] = stripped.isEmpty() || stripped.startsWith("#");
            indents[i] = leadingIndentWidth(line);
        }

        List<FoldRegion> regions = new ArrayList<>();
        for (int i = 0; i < lines.length - 1; i++) {
            if (blank[i]) {
                continue;
            }
            int nextNonBlank = i + 1;
            while (nextNonBlank < lines.length && blank[nextNonBlank]) {
                nextNonBlank++;
            }
            if (nextNonBlank >= lines.length || indents[nextNonBlank] <= indents[i]) {
                continue;
            }
            int endLine = nextNonBlank;
            for (int k = nextNonBlank + 1; k < lines.length; k++) {
                if (!blank[k]) {
                    if (indents[k] <= indents[i]) {
                        break;
                    }
                    endLine = k;
                }
            }
            if (endLine > i) {
                regions.add(new FoldRegion(i, endLine, lines[i].trim()));
            }
        }
        return regions;
    }

    private static List<FoldRegion> computeMarkdownHeadingRegions(String text) {
        String[] lines = text.split("\n", -1);
        record HeadingEntry(int line, int level, String title) {
        }
        List<HeadingEntry> headings = new ArrayList<>();
        boolean inFence = false;
        for (int i = 0; i < lines.length; i++) {
            String trimmed = lines[i].stripLeading();
            if (trimmed.startsWith("```")) {
                inFence = !inFence;
                continue;
            }
            if (inFence || !trimmed.startsWith("#")) {
                continue;
            }
            int level = 0;
            while (level < trimmed.length() && level < 6 && trimmed.charAt(level) == '#') {
                level++;
            }
            if (level > 0 && (level == trimmed.length() || trimmed.charAt(level) == ' ')) {
                headings.add(new HeadingEntry(i, level, trimmed.substring(level).trim()));
            }
        }

        List<FoldRegion> regions = new ArrayList<>();
        for (int idx = 0; idx < headings.size(); idx++) {
            HeadingEntry current = headings.get(idx);
            int endLine = lines.length - 1;
            for (int next = idx + 1; next < headings.size(); next++) {
                if (headings.get(next).level() <= current.level()) {
                    endLine = headings.get(next).line() - 1;
                    break;
                }
            }
            while (endLine > current.line() && lines[endLine].isBlank()) {
                endLine--;
            }
            if (endLine > current.line()) {
                regions.add(new FoldRegion(current.line(), endLine, current.title()));
            }
        }
        return regions;
    }

    private static List<FoldRegion> deduplicateByStartLine(List<FoldRegion> sorted) {
        List<FoldRegion> unique = new ArrayList<>();
        int lastStart = -1;
        for (FoldRegion r : sorted) {
            if (r.startLine() != lastStart) {
                unique.add(r);
                lastStart = r.startLine();
            }
        }
        return unique;
    }

    private static int leadingIndentWidth(String line) {
        int width = 0;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == ' ') {
                width++;
            } else if (c == '\t') {
                width += 4;
            } else {
                break;
            }
        }
        return width;
    }
}
