package rkcc.studio.editor;

import java.nio.file.Path;
import java.util.Locale;

/**
 * Legacy-compatible language mode enumeration aligned with extensible {@link rkcc.studio.language.LanguageRegistry} IDs.
 */
public enum LanguageMode {

    PLAIN_TEXT("plaintext", "Plain Text", null),
    JAVA("java", "Java", "//"),
    PYTHON("python", "Python", "#"),
    C("c", "C", "//"),
    CPP("cpp", "C++", "//"),
    JAVASCRIPT("javascript", "JavaScript", "//"),
    TYPESCRIPT("typescript", "TypeScript", "//"),
    HTML("html", "HTML", null),
    CSS("css", "CSS", null),
    JSON("json", "JSON", null),
    XML("xml", "XML", null),
    MARKDOWN("markdown", "Markdown", null),
    SQL("sql", "SQL", "--"),
    SHELL("bash", "Bash", "#"),
    POWERSHELL("powershell", "PowerShell", "#"),
    YAML("yaml", "YAML", "#"),
    PROPERTIES("properties", "Properties", "#");

    private final String id;
    private final String displayName;
    private final String lineCommentPrefix;

    LanguageMode(String id, String displayName, String lineCommentPrefix) {
        this.id = id;
        this.displayName = displayName;
        this.lineCommentPrefix = lineCommentPrefix;
    }

    public String id() {
        return id;
    }

    public String displayName() {
        return displayName;
    }

    public String lineCommentPrefix() {
        return lineCommentPrefix;
    }

    public static LanguageMode fromLanguageId(String id) {
        if (id == null || id.isBlank()) {
            return PLAIN_TEXT;
        }
        String norm = id.trim().toLowerCase(Locale.ROOT);
        for (LanguageMode mode : values()) {
            if (mode.id.equals(norm)) {
                return mode;
            }
        }
        return PLAIN_TEXT;
    }

    public static LanguageMode fromPath(Path path) {
        if (path == null || path.getFileName() == null) {
            return PLAIN_TEXT;
        }
        String fileName = path.getFileName().toString().toLowerCase(Locale.ROOT);
        if (fileName.equals(".bashrc") || fileName.equals(".zshrc") || fileName.equals(".bash_profile")) {
            return SHELL;
        }
        if (fileName.equals(".env") || fileName.equals(".gitignore") || fileName.equals(".editorconfig")) {
            return PROPERTIES;
        }
        if (fileName.equals("pom.xml")) {
            return XML;
        }
        if (fileName.equals("package.json") || fileName.equals("tsconfig.json")) {
            return JSON;
        }
        int dot = fileName.lastIndexOf('.');
        if (dot < 0 || dot == fileName.length() - 1) {
            return PLAIN_TEXT;
        }
        String ext = fileName.substring(dot + 1);
        return switch (ext) {
            case "java" -> JAVA;
            case "py", "pyw", "pyi" -> PYTHON;
            case "c", "h" -> C;
            case "cpp", "cc", "cxx", "hpp", "hh", "hxx" -> CPP;
            case "js", "mjs", "cjs", "jsx" -> JAVASCRIPT;
            case "ts", "tsx", "mts", "cts" -> TYPESCRIPT;
            case "html", "htm", "xhtml" -> HTML;
            case "css", "scss" -> CSS;
            case "json", "jsonc" -> JSON;
            case "xml", "pom", "fxml", "xsd", "xsl", "svg" -> XML;
            case "md", "markdown" -> MARKDOWN;
            case "sql", "ddl", "dml" -> SQL;
            case "sh", "bash", "zsh" -> SHELL;
            case "ps1", "psm1", "psd1" -> POWERSHELL;
            case "yml", "yaml" -> YAML;
            case "properties", "conf", "ini", "env" -> PROPERTIES;
            default -> PLAIN_TEXT;
        };
    }
}
