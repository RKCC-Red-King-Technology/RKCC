package rkcc.studio.extensions;

import com.fasterxml.jackson.databind.JsonNode;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Safely validates and stores contributed TextMate grammar metadata and resources in RKCC Studio's
 * isolated `resources/grammars/` storage while transparently reporting that runtime TextMate
 * (Oniguruma) execution is not implemented in Milestone 06.
 */
public final class ExtensionGrammarImporter {

    public record ImportedGrammarDescriptor(
        String extensionId,
        String languageId,
        String scopeName,
        String format,
        int patternCount,
        Path storedResourcePath,
        boolean executionSupported,
        String statusNote
    ) {
    }

    public record GrammarImportResult(
        List<ImportedGrammarDescriptor> grammars,
        List<String> warnings
    ) {
    }

    private final ExtensionStoragePaths storagePaths;

    public ExtensionGrammarImporter(ExtensionStoragePaths storagePaths) {
        this.storagePaths = Objects.requireNonNull(storagePaths, "storagePaths must not be null");
    }

    public GrammarImportResult inspectAndStoreGrammars(InstalledExtension extension)
        throws ExtensionOperationException {
        Objects.requireNonNull(extension, "extension must not be null");

        Object rawGrammars = extension.manifest().contributes().get("grammars");
        if (!(rawGrammars instanceof List<?> entries) || entries.isEmpty()) {
            return new GrammarImportResult(List.of(), List.of());
        }

        List<ImportedGrammarDescriptor> imported = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        Path packageRoot = extension.packageDirectory();
        int idx = 0;

        for (Object item : entries) {
            if (!(item instanceof Map<?, ?> map)) {
                continue;
            }
            idx++;
            String languageId = stringVal(map.get("language"), "plaintext").toLowerCase(Locale.ROOT);
            String scopeName = stringVal(map.get("scopeName"), "source." + languageId);
            String relPath = stringVal(map.get("path"), "");
            if (relPath.isEmpty()) {
                warnings.add("Skipped grammar entry '" + scopeName + "' lacking path.");
                continue;
            }

            Path grammarFile = ExtensionSecurityPolicy.resolveContainedChild(packageRoot, relPath);
            String rawContent = ExtensionPackageValidator.readBoundedUtf8(
                grammarFile, ExtensionSecurityPolicy.MAX_RESOURCE_FILE_BYTES);

            String lowerPath = relPath.toLowerCase(Locale.ROOT);
            String format;
            int patternCount = 0;

            if (lowerPath.endsWith(".json")) {
                format = "tmLanguage.json";
                JsonNode root = ExtensionJsoncSupport.parseJsoncString(rawContent, relPath);
                if (!root.isObject()) {
                    warnings.add("Ignored non-object JSON grammar: " + relPath);
                    continue;
                }
                if (root.has("scopeName") && root.get("scopeName").isTextual()) {
                    scopeName = root.get("scopeName").asText().trim();
                }
                if (root.has("patterns") && root.get("patterns").isArray()) {
                    patternCount += root.get("patterns").size();
                }
                if (root.has("repository") && root.get("repository").isObject()) {
                    patternCount += root.get("repository").size();
                }
            } else if (lowerPath.endsWith(".plist") || lowerPath.endsWith(".tmlanguage")) {
                format = "plist-xml";
                patternCount = countOccurrences(rawContent, "<dict>");
            } else {
                format = "unknown-grammar";
            }

            Path storedPath = copyValidatedGrammarToResources(extension.extensionId(), idx, lowerPath, rawContent);
            String note = "Stored grammar resource safely (" + scopeName
                + "). TextMate/Oniguruma runtime highlighting is unsupported in Milestone 06; "
                + "RKCC lexical highlighting continues to operate.";
            imported.add(new ImportedGrammarDescriptor(
                extension.extensionId(),
                languageId,
                scopeName,
                format,
                patternCount,
                storedPath,
                false,
                note
            ));
            warnings.add(note);
        }
        return new GrammarImportResult(imported, warnings);
    }

    private Path copyValidatedGrammarToResources(
        String extensionId,
        int idx,
        String lowerRelPath,
        String content
    ) throws ExtensionOperationException {
        try {
            storagePaths.ensureDirectoriesExist();
            String suffix = lowerRelPath.endsWith(".json") ? ".tmLanguage.json" : ".tmLanguage.plist";
            String safeName = extensionId.replaceAll("[^a-zA-Z0-9._-]", "_") + "-" + idx + suffix;
            Path target = storagePaths.grammarResourcesDirectory().resolve(safeName).normalize();
            if (!target.startsWith(storagePaths.grammarResourcesDirectory())) {
                throw new ExtensionOperationException(
                    ExtensionOperationException.Reason.SECURITY_VIOLATION,
                    "Grammar output path escaped storage directory."
                );
            }
            Files.writeString(target, content, StandardCharsets.UTF_8);
            return target;
        } catch (IOException ex) {
            throw new ExtensionOperationException(
                ExtensionOperationException.Reason.IO_FAILURE,
                "Failed storing validated grammar resource: " + ex.getMessage(),
                ex
            );
        }
    }

    private static int countOccurrences(String haystack, String needle) {
        int count = 0;
        int idx = 0;
        while ((idx = haystack.indexOf(needle, idx)) >= 0) {
            count++;
            idx += needle.length();
        }
        return count;
    }

    private static String stringVal(Object obj, String fallback) {
        return (obj instanceof String s && !s.isBlank()) ? s.trim() : fallback;
    }
}
