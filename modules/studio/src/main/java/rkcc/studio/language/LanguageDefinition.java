package rkcc.studio.language;

import java.util.Collections;
import java.util.Objects;
import java.util.Set;

/**
 * Extensible language descriptor uniting identity, file detection, syntax grammar,
 * comments, brackets, and indentation/folding configuration.
 */
public record LanguageDefinition(
    String id,
    String displayName,
    Set<String> extensions,
    Set<String> filenames,
    Set<String> shebangTokens,
    Set<String> keywords,
    Set<String> typeKeywords,
    Set<String> booleanLiterals,
    CommentConfiguration commentConfiguration,
    BracketConfiguration bracketConfiguration,
    LanguageConfiguration languageConfiguration,
    SyntaxTokenizer tokenizer
) {

    public LanguageDefinition {
        Objects.requireNonNull(id, "id must not be null");
        Objects.requireNonNull(displayName, "displayName must not be null");
        extensions = extensions != null ? Collections.unmodifiableSet(extensions) : Set.of();
        filenames = filenames != null ? Collections.unmodifiableSet(filenames) : Set.of();
        shebangTokens = shebangTokens != null ? Collections.unmodifiableSet(shebangTokens) : Set.of();
        keywords = keywords != null ? Collections.unmodifiableSet(keywords) : Set.of();
        typeKeywords = typeKeywords != null ? Collections.unmodifiableSet(typeKeywords) : Set.of();
        booleanLiterals = booleanLiterals != null ? Collections.unmodifiableSet(booleanLiterals) : Set.of();
        commentConfiguration = Objects.requireNonNull(commentConfiguration, "commentConfiguration must not be null");
        bracketConfiguration = Objects.requireNonNull(bracketConfiguration, "bracketConfiguration must not be null");
        languageConfiguration = Objects.requireNonNull(languageConfiguration, "languageConfiguration must not be null");
        tokenizer = Objects.requireNonNull(tokenizer, "tokenizer must not be null");
    }
}
