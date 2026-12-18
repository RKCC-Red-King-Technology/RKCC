package rkcc.studio.language;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Lexical enclosing structure navigator for Sticky Scroll headers.
 * Explicitly restricted to approximate lexical declaration/heading heuristics rather than semantic ASTs.
 */
public final class StructureNavigator {

    public record StickyScope(int lineIndex, String label, int depth) {
    }

    public enum SymbolKind { CLASS, METHOD, FUNCTION, HEADING }

    public record Symbol(String name, SymbolKind kind, int lineIndex, int depth, String signature) {
        public int lineNumber() { return lineIndex + 1; }
    }

    private static final Pattern PYTHON_DEF = Pattern.compile("^(async\\s+def|def|class)\\s+([A-Za-z_][A-Za-z0-9_]*).*");
    private static final Pattern C_JAVA_TYPE_OR_METHOD = Pattern.compile(
        ".*\\b(class|interface|enum|record|struct|namespace)\\s+([A-Za-z_][A-Za-z0-9_]*).*|.*\\s+([A-Za-z_][A-Za-z0-9_]*)\\s*\\([^;]*$"
    );
    private static final Pattern JS_FUNCTION = Pattern.compile(
        ".*\\b(function|class)\\s+([A-Za-z_$][A-Za-z0-9_$]*).*|^(export\\s+)?(const|let|var)\\s+([A-Za-z_$][A-Za-z0-9_$]*)\\s*=\\s*(async\\s*)?\\([^)]*\\)\\s*=>.*"
    );

    private StructureNavigator() {
    }

    public static boolean supportsStructure(LanguageDefinition language) {
        if (language == null) {
            return false;
        }
        return switch (language.id()) {
            case "java", "c", "cpp", "python", "javascript", "typescript", "markdown" -> true;
            default -> false;
        };
    }

    public static List<StickyScope> enclosingScopesAtLine(
        String text,
        int topVisibleLine,
        LanguageDefinition language
    ) {
        if (text == null || text.isEmpty() || topVisibleLine <= 0 || !supportsStructure(language)) {
            return List.of();
        }
        return switch (language.id()) {
            case "python" -> pythonScopes(text, topVisibleLine);
            case "markdown" -> markdownScopes(text, topVisibleLine);
            default -> braceLanguageScopes(text, topVisibleLine, language);
        };
    }

    public static List<Symbol> listSymbols(String text, LanguageDefinition language) {
    if (text == null || text.isEmpty() || !supportsStructure(language)) {
        return List.of();
    }
    return switch (language.id()) {
        case "python"   -> pythonSymbols(text);
        case "markdown" -> markdownSymbols(text);
        default         -> braceLanguageSymbols(text, language);
    };
}

    private static List<StickyScope> braceLanguageScopes(
        String text,
        int topVisibleLine,
        LanguageDefinition language
    ) {
        String[] lines = text.split("\n", -1);
        int limit = Math.min(topVisibleLine, lines.length - 1);
        Deque<StickyScope> stack = new ArrayDeque<>();
        int depth = 0;

        for (int i = 0; i <= limit; i++) {
            String raw = lines[i];
            String trimmed = raw.trim();
            boolean pushedThisLine = false;

            if (!trimmed.startsWith("//") && !trimmed.startsWith("*") && !trimmed.startsWith("/*")) {
                boolean looksLikeDecl = trimmed.contains("{") && isDeclarationCandidate(trimmed, language.id());
                for (int cIdx = 0; cIdx < raw.length(); cIdx++) {
                    char ch = raw.charAt(cIdx);
                    if (ch == '{') {
                        if (!pushedThisLine && looksLikeDecl && i < topVisibleLine) {
                            stack.push(new StickyScope(i, compactSignature(trimmed), depth));
                            pushedThisLine = true;
                        }
                        depth++;
                    } else if (ch == '}') {
                        depth = Math.max(0, depth - 1);
                        while (!stack.isEmpty() && stack.peek().depth() >= depth) {
                            stack.pop();
                        }
                    }
                }
            }
        }

        List<StickyScope> ordered = new ArrayList<>(stack);
        java.util.Collections.reverse(ordered);
        return ordered.size() > 3 ? ordered.subList(ordered.size() - 3, ordered.size()) : ordered;
    }

    private static List<StickyScope> pythonScopes(String text, int topVisibleLine) {
        String[] lines = text.split("\n", -1);
        int limit = Math.min(topVisibleLine, lines.length - 1);
        Deque<StickyScope> stack = new ArrayDeque<>();

        for (int i = 0; i <= limit; i++) {
            String raw = lines[i];
            String trimmed = raw.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                continue;
            }
            int indent = leadingSpaces(raw);
            while (!stack.isEmpty() && stack.peek().depth() >= indent) {
                stack.pop();
            }
            if (i < topVisibleLine && PYTHON_DEF.matcher(trimmed).matches()) {
                stack.push(new StickyScope(i, compactSignature(trimmed), indent));
            }
        }
        List<StickyScope> ordered = new ArrayList<>(stack);
        java.util.Collections.reverse(ordered);
        return ordered.size() > 3 ? ordered.subList(ordered.size() - 3, ordered.size()) : ordered;
    }

    private static List<StickyScope> markdownScopes(String text, int topVisibleLine) {
        String[] lines = text.split("\n", -1);
        int limit = Math.min(topVisibleLine - 1, lines.length - 1);
        Deque<StickyScope> stack = new ArrayDeque<>();
        boolean inFence = false;

        for (int i = 0; i <= limit; i++) {
            String trimmed = lines[i].stripLeading();
            if (trimmed.startsWith("```")) {
                inFence = !inFence;
                continue;
            }
            if (inFence || !trimmed.startsWith("#")) {
                continue;
            }
            int level = 0;
            while (level < trimmed.length() && level < 6 && trimmed.charAt(level) == '#') {
                level++;
            }
            if (level > 0 && (level == trimmed.length() || trimmed.charAt(level) == ' ')) {
                while (!stack.isEmpty() && stack.peek().depth() >= level) {
                    stack.pop();
                }
                stack.push(new StickyScope(i, trimmed, level));
            }
        }
        List<StickyScope> ordered = new ArrayList<>(stack);
        java.util.Collections.reverse(ordered);
        return ordered.size() > 3 ? ordered.subList(ordered.size() - 3, ordered.size()) : ordered;
    }

    private static List<Symbol> markdownSymbols(String text) {
    String[] lines = text.split("\n", -1);
    List<Symbol> result = new ArrayList<>();
    boolean inFence = false;
    for (int i = 0; i < lines.length; i++) {
        String trimmed = lines[i].stripLeading();
        if (trimmed.startsWith("```")) { inFence = !inFence; continue; }
        if (inFence || !trimmed.startsWith("#")) continue;
        int level = 0;
        while (level < trimmed.length() && level < 6 && trimmed.charAt(level) == '#') level++;
        if (level > 0 && (level == trimmed.length() || trimmed.charAt(level) == ' ')) {
            String name = trimmed.substring(level).trim();
            if (!name.isEmpty()) {
                result.add(new Symbol(name, SymbolKind.HEADING, i, level, trimmed));
            }
        }
    }
    return result;
}

    private static List<Symbol> pythonSymbols(String text) {
        String[] lines = text.split("\n", -1);
        List<Symbol> result = new ArrayList<>();
        for (int i = 0; i < lines.length; i++) {
            String raw = lines[i];
            String trimmed = raw.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                continue;
            }
            var matcher = PYTHON_DEF.matcher(trimmed);
            if (!matcher.matches()) {
                continue;
            }
            String keyword = matcher.group(1);
            String name = matcher.group(2);
            int indent = leadingSpaces(raw);
            SymbolKind kind = switch (keyword) {
                case "class" -> SymbolKind.CLASS;
                case "def", "async def" -> indent > 0 ? SymbolKind.METHOD : SymbolKind.FUNCTION;
                default -> SymbolKind.FUNCTION;
            };
            result.add(new Symbol(name, kind, i, indent, compactSignature(trimmed)));
        }
        return result;
    }

    private static List<Symbol> braceLanguageSymbols(String text, LanguageDefinition language) {
        String[] lines = text.split("\n", -1);
        List<Symbol> result = new ArrayList<>();
        int depth = 0;
        String langId = language != null ? language.id() : "";

        for (int i = 0; i < lines.length; i++) {
            String raw = lines[i];
            String trimmed = raw.trim();
            boolean isComment = trimmed.startsWith("//") || trimmed.startsWith("*") || trimmed.startsWith("/*");

            if (!isComment && trimmed.contains("{") && isDeclarationCandidate(trimmed, langId)) {
                SymbolKind kind = detectBraceSymbolKind(trimmed, depth, langId);
                String name = extractBraceSymbolName(trimmed, langId);
                if (!name.isEmpty()) {
                    result.add(new Symbol(name, kind, i, depth, compactSignature(trimmed)));
                }
            }

            if (!isComment) {
                for (int cIdx = 0; cIdx < raw.length(); cIdx++) {
                    char ch = raw.charAt(cIdx);
                    if (ch == '{') {
                        depth++;
                    } else if (ch == '}') {
                        depth = Math.max(0, depth - 1);
                    }
                }
            }
        }
        return result;
    }

    private static SymbolKind detectBraceSymbolKind(String trimmed, int depth, String langId) {
        if (trimmed.matches(".*\\b(class|interface|enum|record|struct|namespace)\\b.*")) {
            return SymbolKind.CLASS;
        }
        if ("javascript".equals(langId) || "typescript".equals(langId)) {
            return depth > 0 ? SymbolKind.METHOD : SymbolKind.FUNCTION;
        }
        return depth > 0 ? SymbolKind.METHOD : SymbolKind.FUNCTION;
    }

    private static String extractBraceSymbolName(String trimmed, String langId) {
        var cMatcher = C_JAVA_TYPE_OR_METHOD.matcher(trimmed);
        if (cMatcher.matches()) {
            if (cMatcher.group(2) != null) {
                return cMatcher.group(2);
            }
            if (cMatcher.group(3) != null) {
                return cMatcher.group(3);
            }
        }
        if ("javascript".equals(langId) || "typescript".equals(langId)) {
            var jsMatcher = JS_FUNCTION.matcher(trimmed);
            if (jsMatcher.matches()) {
                if (jsMatcher.group(2) != null) {
                    return jsMatcher.group(2);
                }
                if (jsMatcher.group(5) != null) {
                    return jsMatcher.group(5);
                }
            }
        }
        return compactSignature(trimmed);
    }

    private static boolean isDeclarationCandidate(String trimmed, String langId) {
        if (trimmed.startsWith("if ") || trimmed.startsWith("if(")
            || trimmed.startsWith("for ") || trimmed.startsWith("for(")
            || trimmed.startsWith("while ") || trimmed.startsWith("while(")
            || trimmed.startsWith("switch ") || trimmed.startsWith("switch(")
            || trimmed.startsWith("catch ") || trimmed.startsWith("else")
            || trimmed.startsWith("try")) {
            return false;
        }
        if ("javascript".equals(langId) || "typescript".equals(langId)) {
            return JS_FUNCTION.matcher(trimmed).matches() || C_JAVA_TYPE_OR_METHOD.matcher(trimmed).matches();
        }
        return C_JAVA_TYPE_OR_METHOD.matcher(trimmed).matches();
    }

    private static String compactSignature(String trimmed) {
        int brace = trimmed.indexOf('{');
        String base = brace >= 0 ? trimmed.substring(0, brace).trim() : trimmed;
        return base.length() > 72 ? base.substring(0, 69) + "..." : base;
    }

    private static int leadingSpaces(String raw) {
        int count = 0;
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (c == ' ') {
                count++;
            } else if (c == '\t') {
                count += 4;
            } else {
                break;
            }
        }
        return count;
    }

    // private static List<Symbol> pythonSymbols(String text) {
    //     return List.of();
    // }

    // private static List<Symbol> braceLanguageSymbols(String text, LanguageDefinition language) {
    //     return List.of();
    // }
}
