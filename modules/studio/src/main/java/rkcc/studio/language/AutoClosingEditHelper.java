package rkcc.studio.language;

import java.util.List;
import java.util.Optional;

/**
 * Pure domain decision engine for automatic bracket/quote completion, selection wrapping,
 * overtyping closing delimiters, and safe Backspace pair deletion.
 */
public final class AutoClosingEditHelper {

    public record EditAction(
        boolean handled,
        int replaceStart,
        int replaceEnd,
        String replacement,
        int newSelectionStart,
        int newSelectionEnd
    ) {
        public static EditAction unhandled() {
            return new EditAction(false, 0, 0, "", 0, 0);
        }
    }

    private AutoClosingEditHelper() {
    }

    public static EditAction handleTypedCharacter(
        String text,
        int selStart,
        int selEnd,
        String typedChar,
        LanguageDefinition language,
        List<SyntaxTokenSpan> spans,
        boolean enabled
    ) {
        if (!enabled || typedChar == null || typedChar.length() != 1 || language == null) {
            return EditAction.unhandled();
        }
        char ch = typedChar.charAt(0);
        BracketConfiguration brackets = language.bracketConfiguration();

        // Selection wrapping: wrap selected text cleanly inside matching pair
        if (selEnd > selStart) {
            Optional<BracketConfiguration.BracketPair> openPair = brackets.pairForOpen(ch);
            if (openPair.isPresent() && openPair.get().autoClose()) {
                String selected = text.substring(selStart, selEnd);
                String wrapped = ch + selected + openPair.get().close();
                return new EditAction(true, selStart, selEnd, wrapped, selStart + 1, selStart + 1 + selected.length());
            }
            Optional<BracketConfiguration.QuotePair> quotePair = brackets.quoteFor(ch);
            if (quotePair.isPresent() && quotePair.get().autoClose()) {
                String selected = text.substring(selStart, selEnd);
                String wrapped = ch + selected + ch;
                return new EditAction(true, selStart, selEnd, wrapped, selStart + 1, selStart + 1 + selected.length());
            }
            return EditAction.unhandled();
        }

        int caret = selStart;

        // Quote handling (must precede generic auto-close check so overtype works properly)
        Optional<BracketConfiguration.QuotePair> quotePair = brackets.quoteFor(ch);
        if (quotePair.isPresent()) {
            if (caret < text.length() && text.charAt(caret) == ch && !isEscaped(text, caret)) {
                return new EditAction(true, caret, caret, "", caret + 1, caret + 1);
            }
            if (!quotePair.get().autoClose()) {
                return EditAction.unhandled();
            }
            if (isEscaped(text, caret) || BracketMatcher.isIgnoredOffset(caret, brackets, spans)) {
                return EditAction.unhandled();
            }
            if (caret > 0 && Character.isLetterOrDigit(text.charAt(caret - 1)) && ch == '\'') {
                // Avoid auto-closing apostrophe inside contractions or numeric separators
                return EditAction.unhandled();
            }
            if (caret < text.length() && Character.isLetterOrDigit(text.charAt(caret))) {
                return EditAction.unhandled();
            }
            String pair = "" + ch + ch;
            return new EditAction(true, caret, caret, pair, caret + 1, caret + 1);
        }

        // Skip over existing closing bracket if next char matches
        Optional<BracketConfiguration.BracketPair> closePair = brackets.pairForClose(ch);
        if (closePair.isPresent() && caret < text.length() && text.charAt(caret) == ch) {
            return new EditAction(true, caret, caret, "", caret + 1, caret + 1);
        }

        // Auto-close opening bracket when safe
        Optional<BracketConfiguration.BracketPair> openPair = brackets.pairForOpen(ch);
        if (openPair.isPresent() && openPair.get().autoClose()) {
            if (BracketMatcher.isIgnoredOffset(caret, brackets, spans)) {
                return EditAction.unhandled();
            }
            if (caret < text.length()) {
                char next = text.charAt(caret);
                if (Character.isLetterOrDigit(next) || next == '_') {
                    return EditAction.unhandled();
                }
            }
            String pair = "" + openPair.get().open() + openPair.get().close();
            return new EditAction(true, caret, caret, pair, caret + 1, caret + 1);
        }

        return EditAction.unhandled();
    }

    public static EditAction handleBackspacePairDelete(
        String text,
        int selStart,
        int selEnd,
        LanguageDefinition language,
        boolean enabled
    ) {
        if (!enabled || selStart != selEnd || selStart <= 0 || selStart >= text.length() || language == null) {
            return EditAction.unhandled();
        }
        char before = text.charAt(selStart - 1);
        char after = text.charAt(selStart);
        BracketConfiguration brackets = language.bracketConfiguration();

        var bracketPair = brackets.pairForOpen(before);
        if (bracketPair.isPresent() && bracketPair.get().autoClose() && bracketPair.get().close() == after) {
            return new EditAction(true, selStart - 1, selStart + 1, "", selStart - 1, selStart - 1);
        }
        var quotePair = brackets.quoteFor(before);
        if (quotePair.isPresent() && quotePair.get().autoClose() && after == before && !isEscaped(text, selStart - 1)) {
            return new EditAction(true, selStart - 1, selStart + 1, "", selStart - 1, selStart - 1);
        }
        return EditAction.unhandled();
    }

    public static boolean isBetweenOpeningAndClosingBrace(String text, int caret, LanguageDefinition language) {
        if (caret <= 0 || caret >= text.length() || language == null) {
            return false;
        }
        char before = text.charAt(caret - 1);
        char after = text.charAt(caret);
        return language.bracketConfiguration().pairForOpen(before)
            .map(p -> p.close() == after)
            .orElse(false);
    }

    private static boolean isEscaped(String text, int offset) {
        int backslashes = 0;
        for (int i = offset - 1; i >= 0 && text.charAt(i) == '\\'; i--) {
            backslashes++;
        }
        return (backslashes % 2) == 1;
    }
}
