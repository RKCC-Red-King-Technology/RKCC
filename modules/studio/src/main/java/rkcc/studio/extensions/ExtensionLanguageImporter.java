package rkcc.studio.extensions;

import com.fasterxml.jackson.databind.JsonNode;
import rkcc.studio.language.BracketConfiguration;
import rkcc.studio.language.CommentConfiguration;
import rkcc.studio.language.LanguageConfiguration;
import rkcc.studio.language.LanguageDefinition;
import rkcc.studio.language.LanguageRegistry;
import rkcc.studio.language.LexicalHighlighters;
import rkcc.studio.language.SyntaxTokenizer;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * Integrates declarative VS Code `contributes.languages` definitions and safe bounded
 * `language-configuration.json` rules into {@link LanguageRegistry}.
 */
public final class ExtensionLanguageImporter {

    public record LanguageImportResult(
        List<LanguageDefinition> registeredLanguages,
        List<String> warnings
    ) {
    }

    private static final int MAX_REGEX_LENGTH = 256;

    public LanguageImportResult parseAndRegisterLanguages(
        InstalledExtension extension,
        LanguageRegistry languageRegistry
    ) throws ExtensionOperationException {
        Objects.requireNonNull(extension, "extension must not be null");
        Objects.requireNonNull(languageRegistry, "languageRegistry must not be null");

        Object rawLanguages = extension.manifest().contributes().get("languages");
        if (!(rawLanguages instanceof List<?> entries) || entries.isEmpty()) {
            return new LanguageImportResult(List.of(), List.of());
        }

        List<LanguageDefinition> defs = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        Path packageRoot = extension.packageDirectory();

        for (Object item : entries) {
            if (!(item instanceof Map<?, ?> map)) {
                continue;
            }
            String id = stringVal(map.get("id"), "").toLowerCase(Locale.ROOT);
            if (id.isEmpty()) {
                warnings.add("Skipped language entry without required 'id' field.");
                continue;
            }

            List<String> aliases = stringList(map.get("aliases"));
            String displayName = !aliases.isEmpty() ? aliases.get(0) : capitalize(id);

            Set<String> extensions = new LinkedHashSet<>();
            for (String rawExt : stringList(map.get("extensions"))) {
                String clean = rawExt.startsWith(".") ? rawExt.substring(1) : rawExt;
                if (!clean.isBlank()) {
                    extensions.add(clean.toLowerCase(Locale.ROOT));
                }
            }
            Set<String> filenames = new LinkedHashSet<>();
            for (String fn : stringList(map.get("filenames"))) {
                if (!fn.isBlank()) {
                    filenames.add(fn.toLowerCase(Locale.ROOT));
                }
            }

            var existingBuiltIn = languageRegistry.findById(id);
            CommentConfiguration comments = existingBuiltIn
                .map(LanguageDefinition::commentConfiguration)
                .orElse(CommentConfiguration.NONE);
            BracketConfiguration brackets = existingBuiltIn
                .map(LanguageDefinition::bracketConfiguration)
                .orElse(BracketConfiguration.STANDARD_CODE);
            LanguageConfiguration langCfg = existingBuiltIn
                .map(LanguageDefinition::languageConfiguration)
                .orElse(LanguageConfiguration.BRACE_CODE);
            SyntaxTokenizer tokenizer = existingBuiltIn
                .map(LanguageDefinition::tokenizer)
                .orElseGet(LexicalHighlighters::plainText);

            String cfgRelPath = stringVal(map.get("configuration"), "");
            if (!cfgRelPath.isEmpty()) {
                Path cfgFile = ExtensionSecurityPolicy.resolveContainedChild(packageRoot, cfgRelPath);
                JsonNode cfgRoot = ExtensionJsoncSupport.parseBoundedJsonc(
                    cfgFile, ExtensionSecurityPolicy.MAX_RESOURCE_FILE_BYTES);
                if (!cfgRoot.isObject()) {
                    warnings.add("Ignored non-object language-configuration JSON for '" + id + "'.");
                } else {
                    comments = parseComments(cfgRoot.get("comments"), comments);
                    brackets = parseBrackets(cfgRoot, brackets);
                    langCfg = parseLanguageConfig(cfgRoot, langCfg, warnings, id);
                }
            }

            // Preserve existing built-in associations alongside contributed extensions/filenames
            if (existingBuiltIn.isPresent()) {
                extensions.addAll(existingBuiltIn.get().extensions());
                filenames.addAll(existingBuiltIn.get().filenames());
            }

            defs.add(new LanguageDefinition(
                id,
                displayName,
                extensions,
                filenames,
                existingBuiltIn.map(LanguageDefinition::shebangTokens).orElse(Set.of()),
                existingBuiltIn.map(LanguageDefinition::keywords).orElse(Set.of()),
                existingBuiltIn.map(LanguageDefinition::typeKeywords).orElse(Set.of()),
                existingBuiltIn.map(LanguageDefinition::booleanLiterals).orElse(Set.of()),
                comments,
                brackets,
                langCfg,
                tokenizer
            ));
        }

        languageRegistry.registerExtensionLanguages(extension.extensionId(), defs);
        return new LanguageImportResult(defs, warnings);
    }

    private static CommentConfiguration parseComments(JsonNode commentsNode, CommentConfiguration fallback) {
        if (commentsNode == null || !commentsNode.isObject()) {
            return fallback;
        }
        String lineComment = commentsNode.has("lineComment") && commentsNode.get("lineComment").isTextual()
            ? commentsNode.get("lineComment").asText()
            : fallback.lineCommentPrefix();
        String blockStart = fallback.blockCommentStart();
        String blockEnd = fallback.blockCommentEnd();
        JsonNode blockNode = commentsNode.get("blockComment");
        if (blockNode != null && blockNode.isArray() && blockNode.size() >= 2
            && blockNode.get(0).isTextual() && blockNode.get(1).isTextual()) {
            blockStart = blockNode.get(0).asText();
            blockEnd = blockNode.get(1).asText();
        }
        return new CommentConfiguration(lineComment, blockStart, blockEnd);
    }

    private static BracketConfiguration parseBrackets(JsonNode cfgRoot, BracketConfiguration fallback) {
        List<BracketConfiguration.BracketPair> pairs = new ArrayList<>();
        JsonNode bracketsNode = cfgRoot.get("brackets");
        if (bracketsNode != null && bracketsNode.isArray()) {
            for (JsonNode pair : bracketsNode) {
                if (pair.isArray() && pair.size() >= 2
                    && pair.get(0).isTextual() && pair.get(1).isTextual()) {
                    String open = pair.get(0).asText();
                    String close = pair.get(1).asText();
                    if (open.length() == 1 && close.length() == 1) {
                        pairs.add(new BracketConfiguration.BracketPair(
                            open.charAt(0), close.charAt(0), true, true));
                    }
                }
            }
        }

        List<BracketConfiguration.QuotePair> quotes = new ArrayList<>();
        JsonNode autoCloseNode = cfgRoot.get("autoClosingPairs");
        if (autoCloseNode != null && autoCloseNode.isArray()) {
            for (JsonNode item : autoCloseNode) {
                String open = null;
                String close = null;
                if (item.isArray() && item.size() >= 2
                    && item.get(0).isTextual() && item.get(1).isTextual()) {
                    open = item.get(0).asText();
                    close = item.get(1).asText();
                } else if (item.isObject()
                    && item.has("open") && item.get("open").isTextual()
                    && item.has("close") && item.get("close").isTextual()) {
                    open = item.get("open").asText();
                    close = item.get("close").asText();
                }
                if (open != null && close != null && open.length() == 1 && close.length() == 1) {
                    char o = open.charAt(0);
                    char c = close.charAt(0);
                    if (o == c) {
                        boolean hasQuote = quotes.stream().anyMatch(q -> q.quote() == o);
                        if (!hasQuote) {
                            quotes.add(new BracketConfiguration.QuotePair(o, true, true));
                        }
                    } else if (pairs.stream().noneMatch(p -> p.open() == o && p.close() == c)) {
                        pairs.add(new BracketConfiguration.BracketPair(o, c, true, true));
                    }
                }
            }
        }

        List<BracketConfiguration.BracketPair> finalPairs = pairs.isEmpty() ? fallback.brackets() : pairs;
        List<BracketConfiguration.QuotePair> finalQuotes = quotes.isEmpty() ? fallback.quotes() : quotes;
        return new BracketConfiguration(finalPairs, finalQuotes, true);
    }

    private static LanguageConfiguration parseLanguageConfig(
        JsonNode cfgRoot,
        LanguageConfiguration fallback,
        List<String> warnings,
        String langId
    ) {
        JsonNode indentNode = cfgRoot.get("indentationRules");
        if (indentNode != null && indentNode.isObject()) {
            validateSafeRegexField(indentNode.get("increaseIndentPattern"), warnings, langId, "increaseIndentPattern");
            validateSafeRegexField(indentNode.get("decreaseIndentPattern"), warnings, langId, "decreaseIndentPattern");
        }
        JsonNode foldingNode = cfgRoot.get("folding");
        if (foldingNode != null && foldingNode.isObject()) {
            JsonNode markers = foldingNode.get("markers");
            if (markers != null && markers.isObject()) {
                validateSafeRegexField(markers.get("start"), warnings, langId, "folding.markers.start");
                validateSafeRegexField(markers.get("end"), warnings, langId, "folding.markers.end");
            }
        }
        return fallback;
    }

    private static void validateSafeRegexField(
        JsonNode node,
        List<String> warnings,
        String langId,
        String fieldName
    ) {
        if (node == null || !node.isTextual()) {
            return;
        }
        String patternText = node.asText();
        if (patternText.length() > MAX_REGEX_LENGTH || containsNestedQuantifierRisk(patternText)) {
            warnings.add(
                "Ignored potentially unsafe or overly complex regex in language '" + langId
                    + "' (" + fieldName + ")."
            );
            return;
        }
        try {
            Pattern.compile(patternText);
        } catch (PatternSyntaxException ex) {
            warnings.add("Ignored invalid regex in language '" + langId + "' (" + fieldName + ").");
        }
    }

    private static boolean containsNestedQuantifierRisk(String regex) {
        return regex.contains(")+") || regex.contains(")*") || regex.contains("+)+") || regex.contains("*)*");
    }

    private static List<String> stringList(Object obj) {
        if (!(obj instanceof List<?> list)) {
            return List.of();
        }
        List<String> out = new ArrayList<>();
        for (Object item : list) {
            if (item instanceof String s && !s.isBlank()) {
                out.add(s.trim());
            }
        }
        return out;
    }

    private static String stringVal(Object obj, String fallback) {
        return (obj instanceof String s && !s.isBlank()) ? s.trim() : fallback;
    }

    private static String capitalize(String s) {
        if (s.isEmpty()) {
            return s;
        }
        return Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }
}
