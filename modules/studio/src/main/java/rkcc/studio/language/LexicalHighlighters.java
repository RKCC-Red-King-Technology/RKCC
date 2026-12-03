package rkcc.studio.language;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Reusable single-pass O(N) lexical tokenizers avoiding monolithic regular expressions.
 * All scanners safely tolerate incomplete or malformed code while typing.
 */
public final class LexicalHighlighters {

    private static final Set<String> CLASS_INTRODUCERS = Set.of(
        "class", "interface", "enum", "record", "struct", "extends", "implements", "new"
    );

    private LexicalHighlighters() {
    }

    public static SyntaxTokenizer plainText() {
        return text -> List.of();
    }

    public static SyntaxTokenizer codeScanner(
        Set<String> keywords,
        Set<String> typeKeywords,
        Set<String> booleanLiterals,
        CommentConfiguration comments,
        LanguageConfiguration config,
        boolean caseInsensitiveKeywords,
        boolean supportsBacktickString
    ) {
        return text -> scanCode(
            text != null ? text : "",
            keywords,
            typeKeywords,
            booleanLiterals,
            comments,
            config,
            caseInsensitiveKeywords,
            supportsBacktickString
        );
    }

    public static SyntaxTokenizer markupScanner(boolean htmlMode) {
        return text -> scanMarkup(text != null ? text : "", htmlMode);
    }

    public static SyntaxTokenizer jsonScanner() {
        return text -> scanJson(text != null ? text : "");
    }

    public static SyntaxTokenizer markdownScanner() {
        return text -> scanMarkdown(text != null ? text : "");
    }

    public static SyntaxTokenizer yamlOrPropertiesScanner(boolean yamlMode) {
        return text -> scanYamlOrProperties(text != null ? text : "", yamlMode);
    }

    private static List<SyntaxTokenSpan> scanCode(
        String text,
        Set<String> keywords,
        Set<String> typeKeywords,
        Set<String> booleanLiterals,
        CommentConfiguration comments,
        LanguageConfiguration config,
        boolean caseInsensitive,
        boolean supportsBacktick
    ) {
        int len = text.length();
        List<SyntaxTokenSpan> spans = new ArrayList<>();
        String prevWord = "";
        int i = 0;

        String linePrefix = comments.lineCommentPrefix();
        String blockStart = comments.blockCommentStart();
        String blockEnd = comments.blockCommentEnd();

        while (i < len) {
            char c = text.charAt(i);

            if (Character.isWhitespace(c)) {
                i++;
                continue;
            }

            // Block comment
            if (blockStart != null && text.startsWith(blockStart, i)) {
                int end = text.indexOf(blockEnd, i + blockStart.length());
                int spanEnd = end < 0 ? len : end + blockEnd.length();
                spans.add(new SyntaxTokenSpan(i, spanEnd, SyntaxStyleToken.COMMENT));
                i = spanEnd;
                continue;
            }

            // Line comment
            if (linePrefix != null && text.startsWith(linePrefix, i)) {
                int lineEnd = text.indexOf('\n', i + linePrefix.length());
                int spanEnd = lineEnd < 0 ? len : lineEnd;
                spans.add(new SyntaxTokenSpan(i, spanEnd, SyntaxStyleToken.COMMENT));
                i = spanEnd;
                continue;
            }

            // Preprocessor directive (#include, #define, etc. at start of line)
            if (config.supportsPreprocessor() && c == '#' && isAtLineLeading(text, i)) {
                int lineEnd = text.indexOf('\n', i);
                int spanEnd = lineEnd < 0 ? len : lineEnd;
                spans.add(new SyntaxTokenSpan(i, spanEnd, SyntaxStyleToken.ANNOTATION));
                i = spanEnd;
                continue;
            }

            // Annotations / decorators (@Override, @dataclass)
            if (config.supportsAnnotations() && c == '@' && i + 1 < len && isIdentStart(text.charAt(i + 1))) {
                int end = i + 1;
                while (end < len && (isIdentPart(text.charAt(end)) || text.charAt(end) == '.')) {
                    end++;
                }
                spans.add(new SyntaxTokenSpan(i, end, SyntaxStyleToken.ANNOTATION));
                i = end;
                prevWord = "";
                continue;
            }

            // Python triple-quoted multiline strings
            if (config.supportsTripleQuotes() && (c == '"' || c == '\'')
                && i + 2 < len && text.charAt(i + 1) == c && text.charAt(i + 2) == c) {
                String delim = c == '"' ? "\"\"\"" : "'''";
                int close = scanQuotedWithEscapes(text, i + 3, delim, spans, SyntaxStyleToken.STRING, true);
                i = close;
                prevWord = "";
                continue;
            }

            // Strings and char literals
            if (c == '"' || c == '\'' || (supportsBacktick && c == '`')) {
                SyntaxStyleToken tok = (c == '\'' && config.singleQuoteIsCharLiteral())
                    ? SyntaxStyleToken.CHAR
                    : SyntaxStyleToken.STRING;
                boolean multiline = supportsBacktick && c == '`';
                i = scanSingleCharDelimiter(text, i, c, spans, tok, multiline);
                prevWord = "";
                continue;
            }

            // Numeric literals
            if (Character.isDigit(c) || (c == '.' && i + 1 < len && Character.isDigit(text.charAt(i + 1)))) {
                int end = scanNumber(text, i);
                spans.add(new SyntaxTokenSpan(i, end, SyntaxStyleToken.NUMBER));
                i = end;
                prevWord = "";
                continue;
            }

            // Identifiers, keywords, types, booleans, class names, functions
            if (isIdentStart(c) || (c == '$' && i + 1 < len && isIdentPart(text.charAt(i + 1)))) {
                int end = i + 1;
                while (end < len && isIdentPart(text.charAt(end))) {
                    end++;
                }
                String raw = text.substring(i, end);
                String lookup = caseInsensitive ? raw.toLowerCase(Locale.ROOT) : raw;

                SyntaxStyleToken token = null;
                if (keywords.contains(lookup)) {
                    token = SyntaxStyleToken.KEYWORD;
                } else if (booleanLiterals.contains(lookup)) {
                    token = SyntaxStyleToken.BOOLEAN;
                } else if (typeKeywords.contains(lookup)) {
                    token = SyntaxStyleToken.TYPE;
                } else if (CLASS_INTRODUCERS.contains(prevWord)) {
                    token = SyntaxStyleToken.CLASS_NAME;
                } else {
                    int lookahead = skipHorizontalSpaces(text, end);
                    if (lookahead < len && text.charAt(lookahead) == '(') {
                        token = SyntaxStyleToken.FUNCTION;
                    } else if ("def".equals(prevWord) || "function".equals(prevWord) || "func".equals(prevWord)) {
                        token = SyntaxStyleToken.FUNCTION;
                    }
                }
                if (token != null) {
                    spans.add(new SyntaxTokenSpan(i, end, token));
                }
                prevWord = lookup;
                i = end;
                continue;
            }

            // Operators
            if (isOperatorChar(c)) {
                int end = i + 1;
                while (end < len && isOperatorChar(text.charAt(end))) {
                    if (blockStart != null && text.startsWith(blockStart, end)) {
                        break;
                    }
                    if (linePrefix != null && text.startsWith(linePrefix, end)) {
                        break;
                    }
                    end++;
                }
                spans.add(new SyntaxTokenSpan(i, end, SyntaxStyleToken.OPERATOR));
                i = end;
                prevWord = "";
                continue;
            }

            i++;
            prevWord = "";
        }
        return spans;
    }

    private static int scanSingleCharDelimiter(
        String text,
        int start,
        char quote,
        List<SyntaxTokenSpan> spans,
        SyntaxStyleToken baseToken,
        boolean allowMultiline
    ) {
        int len = text.length();
        int segStart = start;
        int i = start + 1;
        while (i < len) {
            char ch = text.charAt(i);
            if (!allowMultiline && ch == '\n') {
                spans.add(new SyntaxTokenSpan(segStart, i, baseToken));
                return i;
            }
            if (ch == '\\' && i + 1 < len && text.charAt(i + 1) != '\n') {
                if (i > segStart) {
                    spans.add(new SyntaxTokenSpan(segStart, i, baseToken));
                }
                int escEnd = computeEscapeLength(text, i);
                spans.add(new SyntaxTokenSpan(i, escEnd, SyntaxStyleToken.ESCAPE));
                i = escEnd;
                segStart = i;
                continue;
            }
            if (ch == quote) {
                i++;
                spans.add(new SyntaxTokenSpan(segStart, i, baseToken));
                return i;
            }
            i++;
        }
        spans.add(new SyntaxTokenSpan(segStart, len, baseToken));
        return len;
    }

    private static int scanQuotedWithEscapes(
        String text,
        int bodyStart,
        String closingDelim,
        List<SyntaxTokenSpan> spans,
        SyntaxStyleToken baseToken,
        boolean includeOpening
    ) {
        int len = text.length();
        int segStart = includeOpening ? bodyStart - closingDelim.length() : bodyStart;
        int i = bodyStart;
        while (i < len) {
            if (text.startsWith(closingDelim, i)) {
                int end = i + closingDelim.length();
                spans.add(new SyntaxTokenSpan(segStart, end, baseToken));
                return end;
            }
            if (text.charAt(i) == '\\' && i + 1 < len) {
                if (i > segStart) {
                    spans.add(new SyntaxTokenSpan(segStart, i, baseToken));
                }
                int escEnd = computeEscapeLength(text, i);
                spans.add(new SyntaxTokenSpan(i, escEnd, SyntaxStyleToken.ESCAPE));
                i = escEnd;
                segStart = i;
                continue;
            }
            i++;
        }
        spans.add(new SyntaxTokenSpan(segStart, len, baseToken));
        return len;
    }

    private static int computeEscapeLength(String text, int slashIndex) {
        int len = text.length();
        if (slashIndex + 1 >= len) {
            return len;
        }
        char next = text.charAt(slashIndex + 1);
        if (next == 'u' && slashIndex + 6 <= len) {
            boolean hex = true;
            for (int k = slashIndex + 2; k < slashIndex + 6; k++) {
                if (!isHexDigit(text.charAt(k))) {
                    hex = false;
                    break;
                }
            }
            if (hex) {
                return slashIndex + 6;
            }
        }
        if (next == 'x' && slashIndex + 4 <= len
            && isHexDigit(text.charAt(slashIndex + 2))
            && isHexDigit(text.charAt(slashIndex + 3))) {
            return slashIndex + 4;
        }
        return slashIndex + 2;
    }

    private static int scanNumber(String text, int start) {
        int len = text.length();
        int i = start;
        if (text.charAt(i) == '0' && i + 1 < len) {
            char next = text.charAt(i + 1);
            if (next == 'x' || next == 'X' || next == 'b' || next == 'B') {
                i += 2;
                while (i < len && (isHexDigit(text.charAt(i)) || text.charAt(i) == '_')) {
                    i++;
                }
                while (i < len && "lLuUfF".indexOf(text.charAt(i)) >= 0) {
                    i++;
                }
                return i;
            }
        }
        while (i < len && (Character.isDigit(text.charAt(i)) || text.charAt(i) == '_')) {
            i++;
        }
        if (i < len && text.charAt(i) == '.' && i + 1 < len && Character.isDigit(text.charAt(i + 1))) {
            i++;
            while (i < len && (Character.isDigit(text.charAt(i)) || text.charAt(i) == '_')) {
                i++;
            }
        }
        if (i < len && (text.charAt(i) == 'e' || text.charAt(i) == 'E')) {
            int exp = i + 1;
            if (exp < len && (text.charAt(exp) == '+' || text.charAt(exp) == '-')) {
                exp++;
            }
            if (exp < len && Character.isDigit(text.charAt(exp))) {
                i = exp;
                while (i < len && Character.isDigit(text.charAt(i))) {
                    i++;
                }
            }
        }
        while (i < len && "lLfFdDuU".indexOf(text.charAt(i)) >= 0) {
            i++;
        }
        return i;
    }

    private static List<SyntaxTokenSpan> scanMarkup(String text, boolean htmlMode) {
        List<SyntaxTokenSpan> spans = new ArrayList<>();
        int len = text.length();
        int i = 0;
        while (i < len) {
            if (text.startsWith("<!--", i)) {
                int close = text.indexOf("-->", i + 4);
                int end = close < 0 ? len : close + 3;
                spans.add(new SyntaxTokenSpan(i, end, SyntaxStyleToken.COMMENT));
                i = end;
                continue;
            }
            if (text.charAt(i) == '<') {
                int tagEnd = i + 1;
                if (tagEnd < len && (text.charAt(tagEnd) == '/' || text.charAt(tagEnd) == '!' || text.charAt(tagEnd) == '?')) {
                    tagEnd++;
                }
                int nameStart = tagEnd;
                while (tagEnd < len && (isIdentPart(text.charAt(tagEnd)) || text.charAt(tagEnd) == '-' || text.charAt(tagEnd) == ':')) {
                    tagEnd++;
                }
                if (tagEnd > nameStart) {
                    spans.add(new SyntaxTokenSpan(i, tagEnd, SyntaxStyleToken.TAG));
                }
                i = tagEnd;
                while (i < len && text.charAt(i) != '>') {
                    char ch = text.charAt(i);
                    if (ch == '"' || ch == '\'') {
                        i = scanSingleCharDelimiter(text, i, ch, spans, SyntaxStyleToken.STRING, true);
                        continue;
                    }
                    if (isIdentStart(ch)) {
                        int attrEnd = i + 1;
                        while (attrEnd < len && (isIdentPart(text.charAt(attrEnd)) || text.charAt(attrEnd) == '-' || text.charAt(attrEnd) == ':')) {
                            attrEnd++;
                        }
                        spans.add(new SyntaxTokenSpan(i, attrEnd, SyntaxStyleToken.ATTRIBUTE));
                        i = attrEnd;
                        continue;
                    }
                    if (ch == '/' && i + 1 < len && text.charAt(i + 1) == '>') {
                        spans.add(new SyntaxTokenSpan(i, i + 2, SyntaxStyleToken.TAG));
                        i += 2;
                        break;
                    }
                    i++;
                }
                if (i < len && text.charAt(i) == '>') {
                    spans.add(new SyntaxTokenSpan(i, i + 1, SyntaxStyleToken.TAG));
                    i++;
                }
                continue;
            }
            if (htmlMode && text.charAt(i) == '&') {
                int semi = i + 1;
                while (semi < len && semi - i < 12 && (Character.isLetterOrDigit(text.charAt(semi)) || text.charAt(semi) == '#')) {
                    semi++;
                }
                if (semi < len && semi > i + 1 && text.charAt(semi) == ';') {
                    spans.add(new SyntaxTokenSpan(i, semi + 1, SyntaxStyleToken.ESCAPE));
                    i = semi + 1;
                    continue;
                }
            }
            i++;
        }
        return spans;
    }

    private static List<SyntaxTokenSpan> scanJson(String text) {
        List<SyntaxTokenSpan> spans = new ArrayList<>();
        int len = text.length();
        int i = 0;
        while (i < len) {
            char c = text.charAt(i);
            if (Character.isWhitespace(c)) {
                i++;
                continue;
            }
            if (text.startsWith("//", i)) {
                int lineEnd = text.indexOf('\n', i);
                int end = lineEnd < 0 ? len : lineEnd;
                spans.add(new SyntaxTokenSpan(i, end, SyntaxStyleToken.COMMENT));
                i = end;
                continue;
            }
            if (c == '"') {
                int j = i + 1;
                boolean closed = false;
                while (j < len) {
                    char ch = text.charAt(j);
                    if (ch == '\n') {
                        break;
                    }
                    if (ch == '\\' && j + 1 < len) {
                        j = computeEscapeLength(text, j);
                        continue;
                    }
                    if (ch == '"') {
                        j++;
                        closed = true;
                        break;
                    }
                    j++;
                }
                int after = skipWhitespace(text, j);
                boolean isKey = closed && after < len && text.charAt(after) == ':';
                SyntaxStyleToken tok = isKey ? SyntaxStyleToken.JSON_KEY : SyntaxStyleToken.STRING;
                i = scanSingleCharDelimiter(text, i, '"', spans, tok, false);
                continue;
            }
            if (c == '-' && i + 1 < len && Character.isDigit(text.charAt(i + 1)) || Character.isDigit(c)) {
                int start = i;
                if (c == '-') {
                    i++;
                }
                int end = scanNumber(text, i);
                spans.add(new SyntaxTokenSpan(start, end, SyntaxStyleToken.NUMBER));
                i = end;
                continue;
            }
            if (Character.isLetter(c)) {
                int end = i + 1;
                while (end < len && Character.isLetter(text.charAt(end))) {
                    end++;
                }
                String word = text.substring(i, end);
                if ("true".equals(word) || "false".equals(word) || "null".equals(word)) {
                    spans.add(new SyntaxTokenSpan(i, end, SyntaxStyleToken.BOOLEAN));
                } else {
                    spans.add(new SyntaxTokenSpan(i, end, SyntaxStyleToken.ERROR));
                }
                i = end;
                continue;
            }
            i++;
        }
        return spans;
    }

    private static List<SyntaxTokenSpan> scanMarkdown(String text) {
        List<SyntaxTokenSpan> spans = new ArrayList<>();
        int len = text.length();
        int i = 0;
        boolean inCodeFence = false;
        while (i < len) {
            int lineEnd = text.indexOf('\n', i);
            int end = lineEnd < 0 ? len : lineEnd;
            String line = text.substring(i, end);
            String trimmed = line.stripLeading();

            if (trimmed.startsWith("```")) {
                spans.add(new SyntaxTokenSpan(i, end, SyntaxStyleToken.KEYWORD));
                inCodeFence = !inCodeFence;
                i = Math.min(len, end + 1);
                continue;
            }
            if (inCodeFence) {
                if (end > i) {
                    spans.add(new SyntaxTokenSpan(i, end, SyntaxStyleToken.STRING));
                }
                i = Math.min(len, end + 1);
                continue;
            }
            if (trimmed.startsWith("#")) {
                spans.add(new SyntaxTokenSpan(i, end, SyntaxStyleToken.HEADING));
            } else if (trimmed.startsWith(">")) {
                spans.add(new SyntaxTokenSpan(i, end, SyntaxStyleToken.COMMENT));
            } else {
                // Inline code `...` and links [label](url)
                int k = i;
                while (k < end) {
                    if (text.charAt(k) == '`') {
                        int close = text.indexOf('`', k + 1);
                        if (close > k && close < end) {
                            spans.add(new SyntaxTokenSpan(k, close + 1, SyntaxStyleToken.STRING));
                            k = close + 1;
                            continue;
                        }
                    } else if (text.charAt(k) == '[') {
                        int closeBracket = text.indexOf(']', k + 1);
                        if (closeBracket > k && closeBracket + 1 < end && text.charAt(closeBracket + 1) == '(') {
                            int closeParen = text.indexOf(')', closeBracket + 2);
                            if (closeParen > closeBracket && closeParen < end) {
                                spans.add(new SyntaxTokenSpan(k, closeBracket + 1, SyntaxStyleToken.FUNCTION));
                                spans.add(new SyntaxTokenSpan(closeBracket + 1, closeParen + 1, SyntaxStyleToken.ATTRIBUTE));
                                k = closeParen + 1;
                                continue;
                            }
                        }
                    }
                    k++;
                }
            }
            i = Math.min(len, end + 1);
        }
        return spans;
    }

    private static List<SyntaxTokenSpan> scanYamlOrProperties(String text, boolean yamlMode) {
        List<SyntaxTokenSpan> spans = new ArrayList<>();
        int len = text.length();
        int i = 0;
        while (i < len) {
            int lineEnd = text.indexOf('\n', i);
            int end = lineEnd < 0 ? len : lineEnd;
            int cursor = skipHorizontalSpaces(text, i);
            if (cursor < end) {
                char first = text.charAt(cursor);
                if (first == '#' || (!yamlMode && first == '!')) {
                    spans.add(new SyntaxTokenSpan(cursor, end, SyntaxStyleToken.COMMENT));
                    i = Math.min(len, end + 1);
                    continue;
                }
                if (yamlMode && text.startsWith("- ", cursor)) {
                    spans.add(new SyntaxTokenSpan(cursor, cursor + 1, SyntaxStyleToken.OPERATOR));
                    cursor = skipHorizontalSpaces(text, cursor + 2);
                }
                int sep = yamlMode ? text.indexOf(':', cursor) : findPropertiesSeparator(text, cursor, end);
                if (sep >= cursor && sep < end) {
                    spans.add(new SyntaxTokenSpan(cursor, sep, SyntaxStyleToken.JSON_KEY));
                    spans.add(new SyntaxTokenSpan(sep, sep + 1, SyntaxStyleToken.OPERATOR));
                    int valStart = skipHorizontalSpaces(text, sep + 1);
                    if (valStart < end) {
                        scanScalarValue(text, valStart, end, spans);
                    }
                }
            }
            i = Math.min(len, end + 1);
        }
        return spans;
    }

    private static int findPropertiesSeparator(String text, int start, int end) {
        for (int i = start; i < end; i++) {
            char ch = text.charAt(i);
            if (ch == '=' || ch == ':') {
                return i;
            }
        }
        return -1;
    }

    private static void scanScalarValue(String text, int start, int end, List<SyntaxTokenSpan> spans) {
        char c = text.charAt(start);
        if (c == '"' || c == '\'') {
            scanSingleCharDelimiter(text, start, c, spans, SyntaxStyleToken.STRING, false);
            return;
        }
        String raw = text.substring(start, end).trim();
        if ("true".equalsIgnoreCase(raw) || "false".equalsIgnoreCase(raw) || "null".equalsIgnoreCase(raw)) {
            spans.add(new SyntaxTokenSpan(start, start + raw.length(), SyntaxStyleToken.BOOLEAN));
        } else if (!raw.isEmpty() && Character.isDigit(raw.charAt(0))) {
            spans.add(new SyntaxTokenSpan(start, start + raw.length(), SyntaxStyleToken.NUMBER));
        } else {
            spans.add(new SyntaxTokenSpan(start, end, SyntaxStyleToken.STRING));
        }
    }

    private static boolean isAtLineLeading(String text, int offset) {
        int lineStart = text.lastIndexOf('\n', Math.max(0, offset - 1)) + 1;
        for (int k = lineStart; k < offset; k++) {
            if (!Character.isWhitespace(text.charAt(k))) {
                return false;
            }
        }
        return true;
    }

    private static int skipHorizontalSpaces(String text, int offset) {
        int i = offset;
        while (i < text.length() && (text.charAt(i) == ' ' || text.charAt(i) == '\t')) {
            i++;
        }
        return i;
    }

    private static int skipWhitespace(String text, int offset) {
        int i = offset;
        while (i < text.length() && Character.isWhitespace(text.charAt(i))) {
            i++;
        }
        return i;
    }

    private static boolean isIdentStart(char c) {
        return Character.isLetter(c) || c == '_';
    }

    private static boolean isIdentPart(char c) {
        return Character.isLetterOrDigit(c) || c == '_';
    }

    private static boolean isHexDigit(char c) {
        return (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F');
    }

    private static boolean isOperatorChar(char c) {
        return "+-*/%=!<>&|^~?:".indexOf(c) >= 0;
    }
}
