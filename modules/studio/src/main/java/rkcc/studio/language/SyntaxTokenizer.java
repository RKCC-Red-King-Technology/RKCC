package rkcc.studio.language;

import java.util.List;

/**
 * Pluggable lexical tokenizer contract producing sorted non-overlapping token spans.
 */
@FunctionalInterface
public interface SyntaxTokenizer {

    List<SyntaxTokenSpan> tokenize(String text);
}
