package rkcc.studio.language;

import java.util.Objects;

/**
 * Extensible snippet template supporting placeholders (${1:name}) and final caret ($0).
 */
public record CodeSnippet(
    String id,
    String languageId,
    String prefix,
    String title,
    String description,
    String body
) {

    public CodeSnippet {
        Objects.requireNonNull(id, "id must not be null");
        Objects.requireNonNull(languageId, "languageId must not be null");
        Objects.requireNonNull(prefix, "prefix must not be null");
        Objects.requireNonNull(title, "title must not be null");
        Objects.requireNonNull(body, "body must not be null");
    }
}
