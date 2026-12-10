package rkcc.studio.language;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Extensible language-scoped code snippet registry with clean placeholder expansion.
 */
public final class SnippetRegistry {

    public record ExpandedSnippet(String text, int selectionStartOffset, int selectionEndOffset) {
    }

    private static final Pattern PLACEHOLDER_PATTERN = Pattern.compile("\\$\\{(\\d+):([^}]*)\\}|\\$(\\d+)");
    private static final Pattern UNSUPPORTED_VAR_PATTERN =
        Pattern.compile("\\$\\{([A-Z_]+)(?::([^}]*))?\\}|\\$([A-Z_]{2,})");

    private final Map<String, List<CodeSnippet>> snippetsByLanguage = new ConcurrentHashMap<>();
    private final Map<String, List<CodeSnippet>> extensionSnippetsByExtensionId = new ConcurrentHashMap<>();

    public SnippetRegistry() {
        registerBuiltInSnippets();
    }

    public synchronized void registerSnippet(CodeSnippet snippet) {
        Objects.requireNonNull(snippet, "snippet must not be null");
        String langKey = snippet.languageId().toLowerCase(Locale.ROOT);
        snippetsByLanguage.compute(langKey, (k, existing) -> {
            List<CodeSnippet> updated = existing == null ? new ArrayList<>() : new ArrayList<>(existing);
            updated.removeIf(s -> s.id().equals(snippet.id()));
            updated.add(snippet);
            return updated;
        });
    }

    public synchronized List<String> registerExtensionSnippets(String extensionId, List<CodeSnippet> snippets) {
        Objects.requireNonNull(extensionId, "extensionId must not be null");
        Objects.requireNonNull(snippets, "snippets must not be null");
        String extKey = extensionId.trim().toLowerCase(Locale.ROOT);
        List<String> conflictNotes = new ArrayList<>();
        List<CodeSnippet> copied = List.copyOf(snippets);
        for (CodeSnippet candidate : copied) {
            for (CodeSnippet existing : snippetsForLanguage(candidate.languageId())) {
                if (existing.prefix().equalsIgnoreCase(candidate.prefix())
                    && !existing.id().startsWith("ext:" + extKey + ":")) {
                    conflictNotes.add(
                        "Prefix '" + candidate.prefix() + "' (" + candidate.languageId()
                            + ") coexists with existing snippet '" + existing.title() + "'."
                    );
                    break;
                }
            }
        }
        extensionSnippetsByExtensionId.put(extKey, copied);
        return conflictNotes;
    }

    public synchronized int unregisterExtensionSnippets(String extensionId) {
        if (extensionId == null || extensionId.isBlank()) {
            return 0;
        }
        List<CodeSnippet> removed = extensionSnippetsByExtensionId.remove(
            extensionId.trim().toLowerCase(Locale.ROOT));
        return removed == null ? 0 : removed.size();
    }

    public synchronized List<CodeSnippet> snippetsForLanguage(String languageId) {
        if (languageId == null || languageId.isBlank()) {
            return List.of();
        }
        String key = languageId.toLowerCase(Locale.ROOT);
        List<CodeSnippet> combined = new ArrayList<>();
        List<CodeSnippet> builtIn = snippetsByLanguage.get(key);
        if (builtIn != null) {
            combined.addAll(builtIn);
        }
        for (List<CodeSnippet> extList : extensionSnippetsByExtensionId.values()) {
            for (CodeSnippet s : extList) {
                if (s.languageId().equalsIgnoreCase(key) || "*".equals(s.languageId())) {
                    combined.add(s);
                }
            }
        }
        return combined.stream()
            .sorted(Comparator.comparing(CodeSnippet::prefix, String.CASE_INSENSITIVE_ORDER)
                .thenComparing(CodeSnippet::title, String.CASE_INSENSITIVE_ORDER))
            .toList();
    }

    public List<CodeSnippet> searchSnippets(String languageId, String query) {
        String needle = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        List<CodeSnippet> scoped = new ArrayList<>(snippetsForLanguage(languageId));
        if (scoped.isEmpty() && !LanguageRegistry.PLAIN_TEXT_ID.equals(languageId)) {
            return List.of();
        }
        if (needle.isEmpty()) {
            return scoped;
        }
        return scoped.stream()
            .filter(s -> s.prefix().toLowerCase(Locale.ROOT).contains(needle)
                || s.title().toLowerCase(Locale.ROOT).contains(needle)
                || s.description().toLowerCase(Locale.ROOT).contains(needle))
            .toList();
    }

    public ExpandedSnippet expand(CodeSnippet snippet, String lineIndent) {
        Objects.requireNonNull(snippet, "snippet must not be null");
        String indent = lineIndent != null ? lineIndent : "";
        String[] lines = snippet.body().split("\n", -1);
        StringBuilder indentedBody = new StringBuilder();
        for (int i = 0; i < lines.length; i++) {
            if (i > 0) {
                indentedBody.append('\n').append(indent);
            }
            indentedBody.append(lines[i]);
        }

        Matcher varSanitizer = UNSUPPORTED_VAR_PATTERN.matcher(indentedBody.toString());
        StringBuilder sanitizedBody = new StringBuilder();
        while (varSanitizer.find()) {
            String fallbackVal = varSanitizer.group(2) != null ? varSanitizer.group(2) : "";
            varSanitizer.appendReplacement(sanitizedBody, Matcher.quoteReplacement(fallbackVal));
        }
        varSanitizer.appendTail(sanitizedBody);

        String normalizedBody = sanitizedBody.toString();
        Matcher matcher = PLACEHOLDER_PATTERN.matcher(normalizedBody);
        StringBuilder expanded = new StringBuilder();
        int firstTabStart = -1;
        int firstTabEnd = -1;
        int zeroTabOffset = -1;
        int lastAppend = 0;

        while (matcher.find()) {
            expanded.append(normalizedBody, lastAppend, matcher.start());
            String numStr = matcher.group(1) != null ? matcher.group(1) : matcher.group(3);
            String defaultText = matcher.group(2) != null ? matcher.group(2) : "";
            int tabStop = Integer.parseInt(numStr);
            int startOut = expanded.length();
            expanded.append(defaultText);
            int endOut = expanded.length();

            if (tabStop == 1 && firstTabStart < 0) {
                firstTabStart = startOut;
                firstTabEnd = endOut;
            } else if (tabStop == 0 && zeroTabOffset < 0) {
                zeroTabOffset = endOut;
            }
            lastAppend = matcher.end();
        }
        expanded.append(normalizedBody, lastAppend, normalizedBody.length());

        if (firstTabStart >= 0) {
            return new ExpandedSnippet(expanded.toString(), firstTabStart, firstTabEnd);
        }
        int caret = zeroTabOffset >= 0 ? zeroTabOffset : expanded.length();
        return new ExpandedSnippet(expanded.toString(), caret, caret);
    }

    private void registerBuiltInSnippets() {
        // Java
        registerSnippet(new CodeSnippet("java.main", "java", "main", "Main Method",
            "Java application entry point",
            "public static void main(String[] args) {\n    ${1:// TODO}\n}"));
        registerSnippet(new CodeSnippet("java.class", "java", "class", "Class Declaration",
            "Public class template",
            "public class ${1:ClassName} {\n    $0\n}"));
        registerSnippet(new CodeSnippet("java.sout", "java", "sout", "System.out.println",
            "Print expression to standard output",
            "System.out.println(${1:value});"));
        registerSnippet(new CodeSnippet("java.fori", "java", "fori", "For Loop",
            "Indexed for loop",
            "for (int ${1:i} = 0; ${1:i} < ${2:length}; ${1:i}++) {\n    $0\n}"));
        registerSnippet(new CodeSnippet("java.if", "java", "if", "If Statement",
            "Conditional branch",
            "if (${1:condition}) {\n    $0\n}"));
        registerSnippet(new CodeSnippet("java.try", "java", "trycatch", "Try-Catch Block",
            "Exception handling block",
            "try {\n    ${1:// try body}\n} catch (${2:Exception} ex) {\n    $0\n}"));

        // Python
        registerSnippet(new CodeSnippet("py.print", "python", "print", "Print Statement",
            "Print message to stdout",
            "print(${1:\"value\"})"));
        registerSnippet(new CodeSnippet("py.def", "python", "def", "Function Definition",
            "Python function with docstring",
            "def ${1:function_name}(${2:args}):\n    ${3:pass}"));
        registerSnippet(new CodeSnippet("py.for", "python", "for", "For Loop",
            "Iterate over sequence",
            "for ${1:item} in ${2:items}:\n    $0"));
        registerSnippet(new CodeSnippet("py.if", "python", "if", "If Statement",
            "Conditional branch",
            "if ${1:condition}:\n    $0"));
        registerSnippet(new CodeSnippet("py.main", "python", "ifmain", "Main Entry Point",
            "Python script main guard",
            "if __name__ == \"__main__\":\n    ${1:main()}"));

        // C & C++
        for (String lang : List.of("c", "cpp")) {
            registerSnippet(new CodeSnippet(lang + ".main", lang, "main", "Main Function",
                "Standard C/C++ entry point",
                "int main(int argc, char *argv[]) {\n    ${1:return 0;}\n}"));
            registerSnippet(new CodeSnippet(lang + ".for", lang, "for", "For Loop",
                "Standard indexed loop",
                "for (int ${1:i} = 0; ${1:i} < ${2:n}; ${1:i}++) {\n    $0\n}"));
            registerSnippet(new CodeSnippet(lang + ".fn", lang, "func", "Function Declaration",
                "Typed function definition",
                "${1:void} ${2:functionName}(${3:void}) {\n    $0\n}"));
        }
        registerSnippet(new CodeSnippet("c.printf", "c", "printf", "Print Statement (printf)",
            "Formatted output via printf",
            "printf(\"${1:%s\\n}\", ${2:arg});"));
        registerSnippet(new CodeSnippet("cpp.cout", "cpp", "cout", "Print Statement (std::cout)",
            "Stream output via std::cout",
            "std::cout << ${1:value} << std::endl;"));

        // HTML
        registerSnippet(new CodeSnippet("html.doc", "html", "html5", "Basic HTML5 Document",
            "Complete HTML5 boilerplate",
            "<!DOCTYPE html>\n<html lang=\"en\">\n<head>\n    <meta charset=\"UTF-8\">\n    <title>${1:Document}</title>\n</head>\n<body>\n    $0\n</body>\n</html>"));
        registerSnippet(new CodeSnippet("html.div", "html", "div", "Div Element",
            "Container div element",
            "<div class=\"${1:container}\">\n    $0\n</div>"));
        registerSnippet(new CodeSnippet("html.a", "html", "a", "Anchor Element",
            "Hyperlink anchor element",
            "<a href=\"${1:#}\">${2:Link text}</a>"));
    }
}
