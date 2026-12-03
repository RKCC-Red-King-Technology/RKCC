package rkcc.studio.language;

/**
 * Semantic token categories mapped to Midnight Violet CSS style classes.
 */
public enum SyntaxStyleToken {
    PLAIN("syn-plain"),
    KEYWORD("syn-keyword"),
    TYPE("syn-type"),
    STRING("syn-string"),
    CHAR("syn-char"),
    ESCAPE("syn-escape"),
    NUMBER("syn-number"),
    BOOLEAN("syn-boolean"),
    COMMENT("syn-comment"),
    OPERATOR("syn-operator"),
    ANNOTATION("syn-annotation"),
    FUNCTION("syn-function"),
    CLASS_NAME("syn-class"),
    TAG("syn-tag"),
    ATTRIBUTE("syn-attribute"),
    HEADING("syn-heading"),
    JSON_KEY("syn-json-key"),
    ERROR("syn-error");

    private final String styleClass;

    SyntaxStyleToken(String styleClass) {
        this.styleClass = styleClass;
    }

    public String styleClass() {
        return styleClass;
    }
}
