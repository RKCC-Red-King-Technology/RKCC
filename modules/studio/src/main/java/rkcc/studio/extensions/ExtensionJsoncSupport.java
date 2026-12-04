package rkcc.studio.extensions;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.nio.file.Path;

/**
 * Shared safe parser for bounded UTF-8 JSON and VS Code JSONC (line/block comments and trailing
 * commas) theme, snippet, language configuration, and grammar resource files.
 */
public final class ExtensionJsoncSupport {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private ExtensionJsoncSupport() {
    }

    public static JsonNode parseBoundedJsonc(Path file, long maxBytes)
        throws ExtensionOperationException {
        String raw = ExtensionPackageValidator.readBoundedUtf8(file, maxBytes);
        return parseJsoncString(raw, file.getFileName().toString());
    }

    public static JsonNode parseJsoncString(String raw, String label)
        throws ExtensionOperationException {
        if (raw == null || raw.isBlank()) {
            throw new ExtensionOperationException(
                ExtensionOperationException.Reason.INVALID_PACKAGE,
                "JSON/JSONC resource is empty: " + label
            );
        }
        String sanitized = stripTrailingCommas(stripJsonComments(raw));
        try {
            JsonNode tree = MAPPER.readTree(sanitized);
            if (tree == null) {
                throw new ExtensionOperationException(
                    ExtensionOperationException.Reason.INVALID_PACKAGE,
                    "Empty JSON tree in resource: " + label
                );
            }
            ExtensionSecurityPolicy.validateJsonNestingDepth(
                tree, ExtensionSecurityPolicy.MAX_JSON_NESTING_DEPTH);
            return tree;
        } catch (JsonProcessingException ex) {
            throw new ExtensionOperationException(
                ExtensionOperationException.Reason.INVALID_PACKAGE,
                "Malformed JSON/JSONC resource (" + label + "): " + ex.getOriginalMessage(),
                ex
            );
        }
    }

    static String stripJsonComments(String input) {
        StringBuilder out = new StringBuilder(input.length());
        boolean inString = false;
        boolean escaped = false;
        boolean inLineComment = false;
        boolean inBlockComment = false;
        int len = input.length();

        for (int i = 0; i < len; i++) {
            char c = input.charAt(i);
            char next = (i + 1 < len) ? input.charAt(i + 1) : '\0';

            if (inLineComment) {
                if (c == '\n' || c == '\r') {
                    inLineComment = false;
                    out.append(c);
                }
                continue;
            }
            if (inBlockComment) {
                if (c == '*' && next == '/') {
                    inBlockComment = false;
                    i++;
                } else if (c == '\n' || c == '\r') {
                    out.append(c);
                }
                continue;
            }
            if (inString) {
                out.append(c);
                if (escaped) {
                    escaped = false;
                } else if (c == '\\') {
                    escaped = true;
                } else if (c == '"') {
                    inString = false;
                }
                continue;
            }

            if (c == '"') {
                inString = true;
                out.append(c);
            } else if (c == '/' && next == '/') {
                inLineComment = true;
                i++;
            } else if (c == '/' && next == '*') {
                inBlockComment = true;
                i++;
            } else {
                out.append(c);
            }
        }
        return out.toString();
    }

    static String stripTrailingCommas(String input) {
        StringBuilder out = new StringBuilder(input.length());
        boolean inString = false;
        boolean escaped = false;
        int len = input.length();

        for (int i = 0; i < len; i++) {
            char c = input.charAt(i);
            if (inString) {
                out.append(c);
                if (escaped) {
                    escaped = false;
                } else if (c == '\\') {
                    escaped = true;
                } else if (c == '"') {
                    inString = false;
                }
                continue;
            }
            if (c == '"') {
                inString = true;
                out.append(c);
                continue;
            }
            if (c == ',') {
                int j = i + 1;
                while (j < len && Character.isWhitespace(input.charAt(j))) {
                    j++;
                }
                if (j < len && (input.charAt(j) == '}' || input.charAt(j) == ']')) {
                    continue;
                }
            }
            out.append(c);
        }
        return out.toString();
    }
}
