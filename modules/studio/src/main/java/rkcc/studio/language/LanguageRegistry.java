package rkcc.studio.language;

import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Thread-safe registry of built-in and extension-contributed {@link LanguageDefinition} instances.
 */
public final class LanguageRegistry {

    public static final String PLAIN_TEXT_ID = "plaintext";

    private final Map<String, LanguageDefinition> definitions = new ConcurrentHashMap<>();
    private final Map<String, LanguageDefinition> builtInSnapshot = new ConcurrentHashMap<>();
    private final Map<String, List<LanguageDefinition>> extensionLanguages = new ConcurrentHashMap<>();
    private final List<Runnable> changeListeners = new java.util.concurrent.CopyOnWriteArrayList<>();

    public LanguageRegistry() {
        registerBuiltInLanguages();
        builtInSnapshot.putAll(definitions);
    }

    public synchronized void registerLanguage(LanguageDefinition definition) {
        Objects.requireNonNull(definition, "definition must not be null");
        definitions.put(definition.id().toLowerCase(Locale.ROOT), definition);
        notifyListeners();
    }

    public synchronized void registerExtensionLanguages(String extensionId, List<LanguageDefinition> langs) {
        Objects.requireNonNull(extensionId, "extensionId must not be null");
        Objects.requireNonNull(langs, "langs must not be null");
        extensionLanguages.put(extensionId.trim().toLowerCase(Locale.ROOT), List.copyOf(langs));
        rebuildEffectiveDefinitions();
    }

    public synchronized int unregisterExtensionLanguages(String extensionId) {
        if (extensionId == null || extensionId.isBlank()) {
            return 0;
        }
        List<LanguageDefinition> removed = extensionLanguages.remove(
            extensionId.trim().toLowerCase(Locale.ROOT));
        rebuildEffectiveDefinitions();
        return removed == null ? 0 : removed.size();
    }

    public void addChangeListener(Runnable listener) {
        Objects.requireNonNull(listener, "listener must not be null");
        changeListeners.add(listener);
    }

    private void rebuildEffectiveDefinitions() {
        definitions.clear();
        definitions.putAll(builtInSnapshot);
        for (List<LanguageDefinition> extLangs : extensionLanguages.values()) {
            for (LanguageDefinition lang : extLangs) {
                definitions.put(lang.id().toLowerCase(Locale.ROOT), lang);
            }
        }
        notifyListeners();
    }

    private void notifyListeners() {
        for (Runnable r : changeListeners) {
            r.run();
        }
    }

    public Optional<LanguageDefinition> findById(String id) {
        if (id == null || id.isBlank()) {
            return Optional.empty();
        }
        return Optional.ofNullable(definitions.get(id.trim().toLowerCase(Locale.ROOT)));
    }

    public LanguageDefinition getOrPlainText(String id) {
        return findById(id).orElseGet(this::plainText);
    }

    public LanguageDefinition plainText() {
        return definitions.get(PLAIN_TEXT_ID);
    }

    public Collection<LanguageDefinition> allLanguages() {
        return definitions.values().stream()
            .sorted(Comparator.comparing(LanguageDefinition::displayName, String.CASE_INSENSITIVE_ORDER))
            .toList();
    }

    private void registerBuiltInLanguages() {
        registerLanguage(new LanguageDefinition(
            PLAIN_TEXT_ID,
            "Plain Text",
            Set.of("txt", "text", "log"),
            Set.of("readme", "license"),
            Set.of(),
            Set.of(),
            Set.of(),
            Set.of(),
            CommentConfiguration.NONE,
            BracketConfiguration.PLAIN,
            LanguageConfiguration.PLAIN_CONFIG,
            LexicalHighlighters.plainText()
        ));

        registerCodeLanguage(
            "java", "Java",
            Set.of("java"), Set.of(), Set.of(),
            Set.of(
                "abstract", "assert", "break", "case", "catch", "class", "const", "continue",
                "default", "do", "else", "enum", "exports", "extends", "final", "finally",
                "for", "goto", "if", "implements", "import", "instanceof", "interface", "module",
                "native", "new", "non-sealed", "open", "opens", "package", "permits", "private",
                "protected", "provides", "public", "record", "requires", "return", "sealed",
                "static", "strictfp", "super", "switch", "synchronized", "this", "throw", "throws",
                "to", "transient", "transitive", "try", "uses", "var", "volatile", "when", "while",
                "with", "yield"
            ),
            Set.of(
                "boolean", "byte", "char", "double", "float", "int", "long", "short", "void",
                "String", "Object", "Integer", "Long", "Double", "Boolean", "List", "Map", "Set",
                "Optional", "Path"
            ),
            Set.of("true", "false", "null"),
            CommentConfiguration.C_STYLE,
            BracketConfiguration.STANDARD_CODE,
            LanguageConfiguration.BRACE_CODE,
            false, false
        );

        registerCodeLanguage(
            "python", "Python",
            Set.of("py", "pyw", "pyi"), Set.of(), Set.of("python", "python3"),
            Set.of(
                "and", "as", "assert", "async", "await", "break", "class", "continue", "def",
                "del", "elif", "else", "except", "finally", "for", "from", "global", "if",
                "import", "in", "is", "lambda", "match", "case", "nonlocal", "not", "or",
                "pass", "raise", "return", "try", "while", "with", "yield"
            ),
            Set.of("int", "float", "str", "bool", "list", "dict", "set", "tuple", "bytes", "object", "Any", "Optional"),
            Set.of("True", "False", "None"),
            CommentConfiguration.HASH,
            BracketConfiguration.STANDARD_CODE,
            LanguageConfiguration.PYTHON_CONFIG,
            false, false
        );

        registerCodeLanguage(
            "c", "C",
            Set.of("c", "h"), Set.of(), Set.of(),
            Set.of(
                "auto", "break", "case", "const", "continue", "default", "do", "else", "enum",
                "extern", "for", "goto", "if", "inline", "register", "restrict", "return",
                "sizeof", "static", "struct", "switch", "typedef", "union", "volatile", "while"
            ),
            Set.of(
                "char", "double", "float", "int", "long", "short", "signed", "unsigned", "void",
                "size_t", "uint8_t", "uint16_t", "uint32_t", "uint64_t", "int32_t", "int64_t", "bool", "FILE"
            ),
            Set.of("true", "false", "NULL"),
            CommentConfiguration.C_STYLE,
            BracketConfiguration.STANDARD_CODE,
            LanguageConfiguration.C_FAMILY,
            false, false
        );

        registerCodeLanguage(
            "cpp", "C++",
            Set.of("cpp", "cc", "cxx", "hpp", "hh", "hxx"), Set.of(), Set.of(),
            Set.of(
                "alignas", "alignof", "and", "asm", "auto", "break", "case", "catch", "class",
                "concept", "const", "consteval", "constexpr", "constinit", "continue", "co_await",
                "co_return", "co_yield", "decltype", "default", "delete", "do", "else", "enum",
                "explicit", "export", "extern", "final", "for", "friend", "goto", "if", "inline",
                "mutable", "namespace", "new", "noexcept", "operator", "override", "private",
                "protected", "public", "register", "requires", "return", "sizeof", "static",
                "static_assert", "static_cast", "struct", "switch", "template", "this", "throw",
                "try", "typedef", "typename", "union", "using", "virtual", "volatile", "while"
            ),
            Set.of(
                "bool", "char", "char8_t", "char16_t", "char32_t", "double", "float", "int",
                "long", "short", "signed", "unsigned", "void", "wchar_t", "size_t",
                "string", "vector", "map", "unique_ptr", "shared_ptr"
            ),
            Set.of("true", "false", "nullptr", "NULL"),
            CommentConfiguration.C_STYLE,
            BracketConfiguration.STANDARD_CODE,
            LanguageConfiguration.C_FAMILY,
            false, false
        );

        registerCodeLanguage(
            "javascript", "JavaScript",
            Set.of("js", "mjs", "cjs", "jsx"), Set.of(), Set.of("node", "nodejs"),
            Set.of(
                "async", "await", "break", "case", "catch", "class", "const", "continue",
                "debugger", "default", "delete", "do", "else", "export", "extends", "finally",
                "for", "from", "function", "if", "import", "in", "instanceof", "let", "new",
                "of", "return", "static", "super", "switch", "this", "throw", "try", "typeof",
                "var", "void", "while", "with", "yield"
            ),
            Set.of("Array", "Object", "String", "Number", "Boolean", "Promise", "Map", "Set", "console", "Math"),
            Set.of("true", "false", "null", "undefined", "NaN", "Infinity"),
            CommentConfiguration.C_STYLE,
            BracketConfiguration.SCRIPT_WITH_BACKTICK,
            LanguageConfiguration.BRACE_CODE,
            false, true
        );

        registerCodeLanguage(
            "typescript", "TypeScript",
            Set.of("ts", "tsx", "mts", "cts"), Set.of(), Set.of("ts-node", "deno", "bun"),
            Set.of(
                "abstract", "as", "async", "await", "break", "case", "catch", "class", "const",
                "continue", "declare", "default", "delete", "do", "else", "enum", "export",
                "extends", "finally", "for", "from", "function", "if", "implements", "import",
                "in", "instanceof", "interface", "is", "keyof", "let", "namespace", "new", "of",
                "private", "protected", "public", "readonly", "return", "static", "super",
                "switch", "this", "throw", "try", "type", "typeof", "var", "void", "while", "yield"
            ),
            Set.of("any", "boolean", "never", "number", "object", "string", "symbol", "unknown", "void", "Promise", "Record"),
            Set.of("true", "false", "null", "undefined"),
            CommentConfiguration.C_STYLE,
            BracketConfiguration.SCRIPT_WITH_BACKTICK,
            LanguageConfiguration.BRACE_CODE,
            false, true
        );

        registerLanguage(new LanguageDefinition(
            "html", "HTML",
            Set.of("html", "htm", "xhtml"), Set.of(), Set.of(),
            Set.of(), Set.of(), Set.of(),
            CommentConfiguration.MARKUP,
            BracketConfiguration.MARKUP,
            new LanguageConfiguration(LanguageConfiguration.FoldingStrategy.BRACE, Set.of(), false, false, false, false),
            LexicalHighlighters.markupScanner(true)
        ));

        registerCodeLanguage(
            "css", "CSS",
            Set.of("css", "scss"), Set.of(), Set.of(),
            Set.of("@media", "@import", "@keyframes", "@supports", "important", "from", "to"),
            Set.of("px", "em", "rem", "vh", "vw", "rgb", "rgba", "var", "calc", "flex", "grid", "block", "none", "auto"),
            Set.of("true", "false", "transparent", "inherit"),
            CommentConfiguration.CSS,
            BracketConfiguration.STANDARD_CODE,
            new LanguageConfiguration(LanguageConfiguration.FoldingStrategy.BRACE, Set.of("{"), false, false, true, false),
            true, false
        );

        registerLanguage(new LanguageDefinition(
            "json", "JSON",
            Set.of("json", "jsonc"), Set.of("package.json", "tsconfig.json"), Set.of(),
            Set.of(), Set.of(), Set.of("true", "false", "null"),
            CommentConfiguration.NONE,
            new BracketConfiguration(
                BracketConfiguration.STANDARD_CODE.brackets(),
                List.of(new BracketConfiguration.QuotePair('"', true, true)),
                true
            ),
            new LanguageConfiguration(LanguageConfiguration.FoldingStrategy.BRACE, Set.of("{", "["), false, false, false, false),
            LexicalHighlighters.jsonScanner()
        ));

        registerLanguage(new LanguageDefinition(
            "xml", "XML",
            Set.of("xml", "fxml", "pom", "xsd", "xsl", "svg"), Set.of("pom.xml"), Set.of(),
            Set.of(), Set.of(), Set.of(),
            CommentConfiguration.MARKUP,
            BracketConfiguration.MARKUP,
            LanguageConfiguration.PLAIN_CONFIG,
            LexicalHighlighters.markupScanner(false)
        ));

        registerLanguage(new LanguageDefinition(
            "markdown", "Markdown",
            Set.of("md", "markdown"), Set.of("README.md", "CHANGELOG.md"), Set.of(),
            Set.of(), Set.of(), Set.of(),
            CommentConfiguration.MARKUP,
            BracketConfiguration.PLAIN,
            LanguageConfiguration.MARKDOWN_CONFIG,
            LexicalHighlighters.markdownScanner()
        ));

        registerCodeLanguage(
            "sql", "SQL",
            Set.of("sql", "ddl", "dml"), Set.of(), Set.of(),
            Set.of(
                "select", "from", "where", "insert", "into", "values", "update", "set", "delete",
                "create", "table", "alter", "drop", "join", "inner", "left", "right", "full",
                "on", "group", "by", "order", "having", "limit", "offset", "as", "and", "or",
                "not", "in", "is", "primary", "key", "foreign", "references", "distinct", "union",
                "case", "when", "then", "else", "end", "begin", "commit", "rollback"
            ),
            Set.of("int", "integer", "bigint", "varchar", "char", "text", "boolean", "date", "timestamp", "decimal", "numeric"),
            Set.of("true", "false", "null"),
            CommentConfiguration.SQL,
            BracketConfiguration.STANDARD_CODE,
            new LanguageConfiguration(LanguageConfiguration.FoldingStrategy.NONE, Set.of(), false, false, false, false),
            true, false
        );

        registerCodeLanguage(
            "bash", "Bash",
            Set.of("sh", "bash", "zsh"), Set.of(".bashrc", ".zshrc", ".bash_profile"), Set.of("bash", "sh", "zsh"),
            Set.of(
                "if", "then", "elif", "else", "fi", "for", "while", "until", "do", "done",
                "case", "esac", "in", "function", "select", "return", "exit", "export", "local", "source", "echo"
            ),
            Set.of("declare", "readonly", "typeset"),
            Set.of("true", "false"),
            CommentConfiguration.HASH,
            BracketConfiguration.SCRIPT_WITH_BACKTICK,
            new LanguageConfiguration(LanguageConfiguration.FoldingStrategy.BRACE, Set.of("{", "then", "do"), false, false, false, false),
            false, true
        );

        registerCodeLanguage(
            "powershell", "PowerShell",
            Set.of("ps1", "psm1", "psd1"), Set.of(), Set.of("pwsh", "powershell"),
            Set.of(
                "if", "elseif", "else", "switch", "foreach", "for", "while", "do", "until",
                "function", "filter", "param", "begin", "process", "end", "try", "catch",
                "finally", "throw", "return", "break", "continue", "class", "enum"
            ),
            Set.of("string", "int", "bool", "array", "hashtable", "void", "pscustomobject"),
            Set.of("$true", "$false", "$null", "true", "false", "null"),
            new CommentConfiguration("#", "<#", "#>"),
            BracketConfiguration.SCRIPT_WITH_BACKTICK,
            LanguageConfiguration.BRACE_CODE,
            true, true
        );

        registerLanguage(new LanguageDefinition(
            "yaml", "YAML",
            Set.of("yml", "yaml"), Set.of(".clang-format"), Set.of(),
            Set.of(), Set.of(), Set.of("true", "false", "null", "yes", "no"),
            CommentConfiguration.HASH,
            BracketConfiguration.STANDARD_CODE,
            new LanguageConfiguration(LanguageConfiguration.FoldingStrategy.INDENTATION, Set.of(":"), false, false, false, false),
            LexicalHighlighters.yamlOrPropertiesScanner(true)
        ));

        registerLanguage(new LanguageDefinition(
            "properties", "Properties",
            Set.of("properties", "conf", "ini", "env"), Set.of(".env", ".gitignore", ".editorconfig"), Set.of(),
            Set.of(), Set.of(), Set.of("true", "false"),
            CommentConfiguration.HASH,
            BracketConfiguration.PLAIN,
            LanguageConfiguration.PLAIN_CONFIG,
            LexicalHighlighters.yamlOrPropertiesScanner(false)
        ));
    }

    private void registerCodeLanguage(
        String id,
        String displayName,
        Set<String> extensions,
        Set<String> filenames,
        Set<String> shebangTokens,
        Set<String> keywords,
        Set<String> typeKeywords,
        Set<String> booleanLiterals,
        CommentConfiguration comments,
        BracketConfiguration brackets,
        LanguageConfiguration config,
        boolean caseInsensitiveKeywords,
        boolean supportsBacktick
    ) {
        registerLanguage(new LanguageDefinition(
            id,
            displayName,
            extensions,
            filenames,
            shebangTokens,
            keywords,
            typeKeywords,
            booleanLiterals,
            comments,
            brackets,
            config,
            LexicalHighlighters.codeScanner(
                keywords, typeKeywords, booleanLiterals, comments, config, caseInsensitiveKeywords, supportsBacktick)
        ));
    }
}
