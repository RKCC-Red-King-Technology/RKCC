package rkcc.studio.extensions;

import com.fasterxml.jackson.databind.JsonNode;
import rkcc.studio.language.CodeSnippet;
import rkcc.studio.language.LanguageRegistry;
import rkcc.studio.language.SnippetRegistry;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Parses and registers declarative VS Code snippet contributions into {@link SnippetRegistry},
 * supporting single/array prefixes, string/array bodies, deterministic conflict warnings, and clean
 * unregister removal when disabled or uninstalled.
 */
public final class ExtensionSnippetImporter {

    public record SnippetImportResult(
        List<CodeSnippet> registeredSnippets,
        List<String> warnings
    ) {
    }

    public SnippetImportResult parseAndRegisterSnippets(
        InstalledExtension extension,
        SnippetRegistry snippetRegistry
    ) throws ExtensionOperationException {
        Objects.requireNonNull(extension, "extension must not be null");
        Objects.requireNonNull(snippetRegistry, "snippetRegistry must not be null");

        Object rawSnippets = extension.manifest().contributes().get("snippets");
        if (!(rawSnippets instanceof List<?> entries) || entries.isEmpty()) {
            return new SnippetImportResult(List.of(), List.of());
        }

        List<CodeSnippet> parsedAll = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        Path packageRoot = extension.packageDirectory();
        int counter = 0;

        for (Object item : entries) {
            if (!(item instanceof Map<?, ?> map)) {
                continue;
            }
            String languageId = stringVal(map.get("language"), LanguageRegistry.PLAIN_TEXT_ID)
                .toLowerCase(Locale.ROOT);
            String relPath = stringVal(map.get("path"), "");
            if (relPath.isEmpty()) {
                warnings.add("Skipped snippet contribution for language '" + languageId + "' without path.");
                continue;
            }

            Path snippetFile = ExtensionSecurityPolicy.resolveContainedChild(packageRoot, relPath);
            JsonNode root = ExtensionJsoncSupport.parseBoundedJsonc(
                snippetFile, ExtensionSecurityPolicy.MAX_RESOURCE_FILE_BYTES);
            if (!root.isObject()) {
                warnings.add("Skipped malformed non-object snippet file: " + relPath);
                continue;
            }

            var fields = root.fields();
            while (fields.hasNext()) {
                var entry = fields.next();
                String title = entry.getKey();
                JsonNode def = entry.getValue();
                if (def == null || !def.isObject()) {
                    continue;
                }

                List<String> prefixes = extractPrefixes(def.get("prefix"));
                String body = extractBody(def.get("body"));
                if (prefixes.isEmpty() || body == null) {
                    warnings.add("Skipped snippet '" + title + "' lacking valid prefix or body.");
                    continue;
                }
                String description = def.has("description") && def.get("description").isTextual()
                    ? def.get("description").asText().trim()
                    : ("Contributed by " + extension.displayName());

                for (String prefix : prefixes) {
                    counter++;
                    String uniqueId = "ext:" + extension.extensionId().toLowerCase(Locale.ROOT)
                        + ":" + languageId + ":" + counter;
                    parsedAll.add(new CodeSnippet(
                        uniqueId,
                        languageId,
                        prefix,
                        title,
                        description,
                        body
                    ));
                }
            }
        }

        List<String> conflictWarnings = snippetRegistry.registerExtensionSnippets(
            extension.extensionId(), parsedAll);
        warnings.addAll(conflictWarnings);
        return new SnippetImportResult(parsedAll, warnings);
    }

    private static List<String> extractPrefixes(JsonNode node) {
        if (node == null || node.isNull()) {
            return List.of();
        }
        List<String> prefixes = new ArrayList<>();
        if (node.isTextual()) {
            String p = node.asText().trim();
            if (!p.isEmpty()) {
                prefixes.add(p);
            }
        } else if (node.isArray()) {
            for (JsonNode item : node) {
                if (item.isTextual() && !item.asText().isBlank()) {
                    prefixes.add(item.asText().trim());
                }
            }
        }
        return prefixes;
    }

    private static String extractBody(JsonNode node) {
        if (node == null || node.isNull()) {
            return null;
        }
        if (node.isTextual()) {
            return node.asText();
        }
        if (node.isArray()) {
            List<String> lines = new ArrayList<>();
            for (JsonNode line : node) {
                if (line.isTextual()) {
                    lines.add(line.asText());
                }
            }
            return lines.isEmpty() ? null : String.join("\n", lines);
        }
        return null;
    }

    private static String stringVal(Object obj, String fallback) {
        return (obj instanceof String s && !s.isBlank()) ? s.trim() : fallback;
    }
}
