package rkcc.studio.compiler.capabilities;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Validates and parses versioned JSON capability advertisements (schemaVersion 1) emitted by
 * RKCC compiler builds without ever marking missing or unknown capabilities as supported.
 */
public final class CompilerCapabilityContractParser {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private CompilerCapabilityContractParser() {
    }

    public static CompilerCapabilities parse(String compilerId, String rawJson) throws IOException {
        Objects.requireNonNull(compilerId, "compilerId must not be null");
        if (rawJson == null || rawJson.isBlank()) {
            throw new IOException("Capability JSON payload must not be empty.");
        }
        JsonNode root = MAPPER.readTree(rawJson);
        if (root == null || !root.isObject()) {
            throw new IOException("Capability payload root must be a JSON object.");
        }

        int schemaVersion = root.has("schemaVersion") ? root.get("schemaVersion").asInt(-1) : 1;
        if (schemaVersion != CompilerCapabilities.CURRENT_SCHEMA_VERSION) {
            throw new IOException("Unsupported capability contract schemaVersion: " + schemaVersion);
        }

        List<String> warnings = new ArrayList<>();
        String name = text(root.get("compilerName"), compilerId);
        String version = text(root.get("compilerVersion"), "");
        JsonNode caps = root.path("capabilities");
        if (caps.isMissingNode() || !caps.isObject()) {
            warnings.add("Missing 'capabilities' object; defaulting all compiler capabilities to disabled.");
        }

        boolean sourceCompilation = bool(caps, "sourceCompilation", false);
        boolean tokenExport = bool(caps, "tokenExport", false);
        boolean astExport = bool(caps, "astExport", false);
        boolean semanticExport = bool(caps, "semanticExport", false);
        boolean irExport = bool(caps, "irExport", false);
        boolean assemblyGeneration = bool(caps, "assemblyGeneration", false);
        boolean objectGeneration = bool(caps, "objectGeneration", false);
        boolean nativeExecGen = bool(caps, "nativeExecutableGeneration", false)
            || bool(caps, "nativeExecution", false);
        boolean programExecution = bool(caps, "programExecution", false) || nativeExecGen;
        boolean structuredDiagnostics = bool(caps, "structuredDiagnostics", false);
        boolean stageProfiling = bool(caps, "stageProfiling", false);

        Set<TargetPlatform> targets = new LinkedHashSet<>();
        JsonNode targetsNode = root.has("supportedTargets") ? root.get("supportedTargets") : caps.get("targets");
        if (targetsNode != null && targetsNode.isArray()) {
            for (JsonNode t : targetsNode) {
                TargetPlatform parsed = TargetPlatform.parseOrDefault(t.asText(""), null);
                if (parsed != null) {
                    targets.add(parsed);
                } else if (!t.asText("").isBlank()) {
                    warnings.add("Ignored unrecognized target platform: " + t.asText());
                }
            }
        }
        if (targets.isEmpty() && assemblyGeneration) {
            targets.add(TargetPlatform.LINUX_X86_64);
        }

        List<String> languageFeatures = new ArrayList<>();
        JsonNode featuresNode = root.get("supportedLanguageFeatures");
        if (featuresNode != null && featuresNode.isArray()) {
            for (JsonNode f : featuresNode) {
                String txt = f.asText("").trim();
                if (!txt.isEmpty()) {
                    languageFeatures.add(txt);
                }
            }
        }

        AccelerationCapabilities accel = parseAcceleration(caps.get("acceleration"), stageProfiling);
        OptimizationCapabilities opt = parseOptimization(caps.get("optimization"));

        return new CompilerCapabilities(
            schemaVersion,
            compilerId,
            name,
            version,
            true,
            "",
            sourceCompilation,
            tokenExport,
            astExport,
            semanticExport,
            irExport,
            assemblyGeneration,
            objectGeneration,
            nativeExecGen,
            programExecution,
            structuredDiagnostics,
            stageProfiling || accel.stageProfiling(),
            targets,
            languageFeatures,
            accel,
            opt,
            warnings
        );
    }

    private static AccelerationCapabilities parseAcceleration(JsonNode node, boolean topProfiling) {
        if (node == null || !node.isObject() || !bool(node, "supported", false)) {
            String reason = node != null && node.has("unavailableReason")
                ? node.get("unavailableReason").asText("")
                : "Compiler capability contract reported acceleration as unsupported.";
            return AccelerationCapabilities.unsupported(reason);
        }
        JsonNode flagsNode = node.path("flags");
        List<String> extraFlags = new ArrayList<>();
        JsonNode extra = node.get("extraFlags");
        if (extra != null && extra.isArray()) {
            for (JsonNode n : extra) {
                String flag = n.asText("").trim();
                if (!flag.isEmpty()) {
                    extraFlags.add(flag);
                }
            }
        }
        return new AccelerationCapabilities(
            true,
            bool(node, "caching", false),
            bool(node, "incrementalCompilation", false),
            bool(node, "parallelCompilation", false),
            bool(node, "stageProfiling", topProfiling),
            text(flagsNode.get("cache"), ""),
            text(flagsNode.get("cacheDir"), ""),
            text(flagsNode.get("incremental"), ""),
            text(flagsNode.get("parallel"), ""),
            text(flagsNode.get("workers"), ""),
            text(flagsNode.get("profile"), ""),
            extraFlags,
            ""
        );
    }

    private static OptimizationCapabilities parseOptimization(JsonNode node) {
        if (node == null || !node.isObject() || !bool(node, "supported", false)) {
            String reason = node != null && node.has("unavailableReason")
                ? node.get("unavailableReason").asText("")
                : "Compiler capability contract reported optimization as unsupported.";
            return OptimizationCapabilities.unsupported(reason);
        }
        List<OptimizationLevel> levels = new ArrayList<>();
        Map<OptimizationLevel, String> levelFlags = new LinkedHashMap<>();
        JsonNode levelsNode = node.get("levels");
        if (levelsNode != null && levelsNode.isArray()) {
            for (JsonNode entry : levelsNode) {
                if (entry.isTextual()) {
                    OptimizationLevel lvl = OptimizationLevel.parseOrDefault(entry.asText(), null);
                    if (lvl != null && !levels.contains(lvl)) {
                        levels.add(lvl);
                    }
                } else if (entry.isObject()) {
                    OptimizationLevel lvl = OptimizationLevel.parseOrDefault(
                        text(entry.get("level"), ""), null);
                    if (lvl != null) {
                        if (!levels.contains(lvl)) {
                            levels.add(lvl);
                        }
                        String flag = text(entry.get("flag"), "");
                        if (!flag.isEmpty()) {
                            levelFlags.put(lvl, flag);
                        }
                    }
                }
            }
        }
        JsonNode levelFlagsNode = node.get("levelFlags");
        if (levelFlagsNode != null && levelFlagsNode.isObject()) {
            levelFlagsNode.fields().forEachRemaining(e -> {
                OptimizationLevel lvl = OptimizationLevel.parseOrDefault(e.getKey(), null);
                String flag = e.getValue().asText("").trim();
                if (lvl != null && !flag.isEmpty()) {
                    levelFlags.put(lvl, flag);
                    if (!levels.contains(lvl)) {
                        levels.add(lvl);
                    }
                }
            });
        }

        List<OptimizationPass> passes = new ArrayList<>();
        JsonNode passesNode = node.get("passes");
        if (passesNode != null && passesNode.isArray()) {
            for (JsonNode p : passesNode) {
                if (p.isTextual()) {
                    String id = p.asText().trim();
                    if (!id.isEmpty()) {
                        passes.add(new OptimizationPass(id, humanizePassId(id), "", "", false));
                    }
                } else if (p.isObject()) {
                    String id = text(p.get("id"), "");
                    if (!id.isEmpty()) {
                        passes.add(new OptimizationPass(
                            id,
                            text(p.get("displayName"), humanizePassId(id)),
                            text(p.get("description"), ""),
                            text(p.get("flag"), ""),
                            bool(p, "enabledByDefault", false)
                        ));
                    }
                }
            }
        }

        boolean passSelection = bool(node, "passSelectionSupported", !passes.isEmpty());
        boolean reportSupported = bool(node, "optimizationReportSupported", false);
        return new OptimizationCapabilities(
            true,
            levels,
            levelFlags,
            passes,
            passSelection,
            reportSupported,
            text(node.get("passFlagPrefix"), ""),
            text(node.get("reportFlag"), ""),
            ""
        );
    }

    private static String humanizePassId(String id) {
        return id.replace('-', ' ').replace('_', ' ').toLowerCase(Locale.ROOT);
    }

    private static boolean bool(JsonNode obj, String field, boolean fallback) {
        if (obj == null || !obj.isObject() || !obj.has(field) || !obj.get(field).isBoolean()) {
            return fallback;
        }
        return obj.get(field).asBoolean(fallback);
    }

    private static String text(JsonNode node, String fallback) {
        if (node == null || node.isNull() || !node.isTextual()) {
            return fallback;
        }
        String trimmed = node.asText("").trim();
        return trimmed.isEmpty() ? fallback : trimmed;
    }
}
