package rkcc.studio.language;

import java.util.List;
import java.util.Optional;

/**
 * Language-specific bracket and auto-closing quote pair definitions.
 */
public record BracketConfiguration(
    List<BracketPair> brackets,
    List<QuotePair> quotes,
    boolean ignoreInCommentsAndStrings
) {

    public record BracketPair(char open, char close, boolean autoClose, boolean matchHighlight) {
    }

    public record QuotePair(char quote, boolean autoClose, boolean supportsEscape) {
    }

    public static final BracketConfiguration STANDARD_CODE = new BracketConfiguration(
        List.of(
            new BracketPair('(', ')', true, true),
            new BracketPair('[', ']', true, true),
            new BracketPair('{', '}', true, true)
        ),
        List.of(
            new QuotePair('"', true, true),
            new QuotePair('\'', true, true)
        ),
        true
    );

    public static final BracketConfiguration SCRIPT_WITH_BACKTICK = new BracketConfiguration(
        STANDARD_CODE.brackets(),
        List.of(
            new QuotePair('"', true, true),
            new QuotePair('\'', true, true),
            new QuotePair('`', true, true)
        ),
        true
    );

    public static final BracketConfiguration MARKUP = new BracketConfiguration(
        List.of(
            new BracketPair('(', ')', true, true),
            new BracketPair('[', ']', true, true),
            new BracketPair('{', '}', true, true)
        ),
        List.of(
            new QuotePair('"', true, false),
            new QuotePair('\'', true, false)
        ),
        true
    );

    public static final BracketConfiguration PLAIN = new BracketConfiguration(
        List.of(
            new BracketPair('(', ')', false, true),
            new BracketPair('[', ']', false, true),
            new BracketPair('{', '}', false, true)
        ),
        List.of(),
        false
    );

    public boolean isOpeningBracket(char c) {
        return pairForOpen(c).isPresent();
    }

    public boolean isClosingBracket(char c) {
        return pairForClose(c).isPresent();
    }

    public Optional<BracketPair> pairForOpen(char open) {
        return brackets.stream().filter(p -> p.open() == open).findFirst();
    }

    public Optional<BracketPair> pairForClose(char close) {
        return brackets.stream().filter(p -> p.close() == close).findFirst();
    }

    public Optional<QuotePair> quoteFor(char quote) {
        return quotes.stream().filter(q -> q.quote() == quote).findFirst();
    }
}
