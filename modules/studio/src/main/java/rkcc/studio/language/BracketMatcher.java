package rkcc.studio.language;

import java.util.ArrayList;
import java.util.List;
import java.util.OptionalInt;

/**
 * Lexical-aware bracket matching and bounded depth calculation for (), [], and {}.
 */
public final class BracketMatcher {

    public record MatchResult(int primaryOffset, int partnerOffset, boolean matched, int unmatchedOffset) {
        public static final MatchResult NONE = new MatchResult(-1, -1, false, -1);
    }

    public record ColoredBracket(int offset, int depth) {
    }

    private static final int MAX_SCAN_RADIUS = 500_000;

    private BracketMatcher() {
    }

    public static MatchResult findMatchAtCaret(
        String text,
        int caretOffset,
        LanguageDefinition language,
        List<SyntaxTokenSpan> spans
    ) {
        if (text == null || text.isEmpty() || language == null) {
            return MatchResult.NONE;
        }
        BracketConfiguration brackets = language.bracketConfiguration();
        int candidate = -1;
        if (caretOffset > 0 && caretOffset <= text.length()) {
            char before = text.charAt(caretOffset - 1);
            if ((brackets.isOpeningBracket(before) || brackets.isClosingBracket(before))
                && !isIgnoredOffset(caretOffset - 1, brackets, spans)) {
                candidate = caretOffset - 1;
            }
        }
        if (candidate < 0 && caretOffset >= 0 && caretOffset < text.length()) {
            char at = text.charAt(caretOffset);
            if ((brackets.isOpeningBracket(at) || brackets.isClosingBracket(at))
                && !isIgnoredOffset(caretOffset, brackets, spans)) {
                candidate = caretOffset;
            }
        }
        if (candidate < 0) {
            return MatchResult.NONE;
        }

        char ch = text.charAt(candidate);
        var openPair = brackets.pairForOpen(ch);
        if (openPair.isPresent() && openPair.get().matchHighlight()) {
            int partner = scanForward(text, candidate, openPair.get().open(), openPair.get().close(), brackets, spans);
            return partner >= 0
                ? new MatchResult(candidate, partner, true, -1)
                : new MatchResult(candidate, -1, false, candidate);
        }
        var closePair = brackets.pairForClose(ch);
        if (closePair.isPresent() && closePair.get().matchHighlight()) {
            int partner = scanBackward(text, candidate, closePair.get().open(), closePair.get().close(), brackets, spans);
            return partner >= 0
                ? new MatchResult(candidate, partner, true, -1)
                : new MatchResult(candidate, -1, false, candidate);
        }
        return MatchResult.NONE;
    }

    public static OptionalInt jumpTargetForCaret(
        String text,
        int caretOffset,
        LanguageDefinition language,
        List<SyntaxTokenSpan> spans
    ) {
        MatchResult direct = findMatchAtCaret(text, caretOffset, language, spans);
        if (direct.matched()) {
            return OptionalInt.of(direct.partnerOffset());
        }
        if (text == null || text.isEmpty() || language == null) {
            return OptionalInt.empty();
        }
        // Fallback: find nearest enclosing opening bracket backwards and jump to its closing partner
        BracketConfiguration brackets = language.bracketConfiguration();
        int limit = Math.max(0, caretOffset - MAX_SCAN_RADIUS);
        int[] balance = new int[brackets.brackets().size()];
        for (int i = Math.min(text.length() - 1, caretOffset - 1); i >= limit; i--) {
            if (isIgnoredOffset(i, brackets, spans)) {
                continue;
            }
            char c = text.charAt(i);
            for (int b = 0; b < brackets.brackets().size(); b++) {
                var pair = brackets.brackets().get(b);
                if (c == pair.close()) {
                    balance[b]++;
                } else if (c == pair.open()) {
                    if (balance[b] == 0) {
                        int closeOffset = scanForward(text, i, pair.open(), pair.close(), brackets, spans);
                        return closeOffset >= 0 ? OptionalInt.of(closeOffset) : OptionalInt.of(i);
                    }
                    balance[b]--;
                }
            }
        }
        return OptionalInt.empty();
    }

    public static List<ColoredBracket> colorizeRange(
        String text,
        int rangeStart,
        int rangeEnd,
        LanguageDefinition language,
        List<SyntaxTokenSpan> spans
    ) {
        if (text == null || text.isEmpty() || language == null) {
            return List.of();
        }
        BracketConfiguration brackets = language.bracketConfiguration();
        int safeStart = Math.max(0, rangeStart);
        int safeEnd = Math.min(text.length(), rangeEnd);
        int scanFrom = Math.max(0, safeStart - 4096);
        List<ColoredBracket> colored = new ArrayList<>();
        int depth = 0;

        for (int i = scanFrom; i < safeEnd; i++) {
            if (isIgnoredOffset(i, brackets, spans)) {
                continue;
            }
            char c = text.charAt(i);
            if (brackets.isOpeningBracket(c)) {
                if (i >= safeStart) {
                    colored.add(new ColoredBracket(i, depth % 4));
                }
                depth++;
            } else if (brackets.isClosingBracket(c)) {
                depth = Math.max(0, depth - 1);
                if (i >= safeStart) {
                    colored.add(new ColoredBracket(i, depth % 4));
                }
            }
        }
        return colored;
    }

    private static int scanForward(
        String text,
        int openOffset,
        char openChar,
        char closeChar,
        BracketConfiguration brackets,
        List<SyntaxTokenSpan> spans
    ) {
        int limit = Math.min(text.length(), openOffset + MAX_SCAN_RADIUS);
        int depth = 0;
        for (int i = openOffset; i < limit; i++) {
            if (isIgnoredOffset(i, brackets, spans)) {
                continue;
            }
            char c = text.charAt(i);
            if (c == openChar) {
                depth++;
            } else if (c == closeChar) {
                depth--;
                if (depth == 0) {
                    return i;
                }
            }
        }
        return -1;
    }

    private static int scanBackward(
        String text,
        int closeOffset,
        char openChar,
        char closeChar,
        BracketConfiguration brackets,
        List<SyntaxTokenSpan> spans
    ) {
        int limit = Math.max(0, closeOffset - MAX_SCAN_RADIUS);
        int depth = 0;
        for (int i = closeOffset; i >= limit; i--) {
            if (isIgnoredOffset(i, brackets, spans)) {
                continue;
            }
            char c = text.charAt(i);
            if (c == closeChar) {
                depth++;
            } else if (c == openChar) {
                depth--;
                if (depth == 0) {
                    return i;
                }
            }
        }
        return -1;
    }

    public static boolean isIgnoredOffset(int offset, BracketConfiguration brackets, List<SyntaxTokenSpan> spans) {
        if (!brackets.ignoreInCommentsAndStrings() || spans == null || spans.isEmpty()) {
            return false;
        }
        int lo = 0;
        int hi = spans.size() - 1;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            SyntaxTokenSpan span = spans.get(mid);
            if (offset < span.start()) {
                hi = mid - 1;
            } else if (offset >= span.end()) {
                lo = mid + 1;
            } else {
                return switch (span.token()) {
                    case COMMENT, STRING, CHAR, ESCAPE -> true;
                    default -> false;
                };
            }
        }
        return false;
    }
}
