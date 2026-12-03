package rkcc.studio.language;

import java.util.Set;

/**
 * Editing, folding, and lexical grammar flags for a language definition.
 */
public record LanguageConfiguration(
    FoldingStrategy foldingStrategy,
    Set<String> indentIncreaseSuffixes,
    boolean supportsPreprocessor,
    boolean supportsTripleQuotes,
    boolean supportsAnnotations,
    boolean singleQuoteIsCharLiteral
) {

    public enum FoldingStrategy {
        NONE,
        BRACE,
        INDENTATION,
        MARKDOWN_HEADING
    }

    public static final LanguageConfiguration BRACE_CODE = new LanguageConfiguration(
        FoldingStrategy.BRACE,
        Set.of("{", "("),
        false,
        false,
        true,
        true
    );

    public static final LanguageConfiguration C_FAMILY = new LanguageConfiguration(
        FoldingStrategy.BRACE,
        Set.of("{", "("),
        true,
        false,
        false,
        true
    );

    public static final LanguageConfiguration PYTHON_CONFIG = new LanguageConfiguration(
        FoldingStrategy.INDENTATION,
        Set.of(":"),
        false,
        true,
        true,
        false
    );

    public static final LanguageConfiguration MARKDOWN_CONFIG = new LanguageConfiguration(
        FoldingStrategy.MARKDOWN_HEADING,
        Set.of(),
        false,
        false,
        false,
        false
    );

    public static final LanguageConfiguration PLAIN_CONFIG = new LanguageConfiguration(
        FoldingStrategy.NONE,
        Set.of(),
        false,
        false,
        false,
        false
    );
}
