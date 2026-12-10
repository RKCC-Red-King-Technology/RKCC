package rkcc.studio.compiler.diagnostics;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import rkcc.studio.compiler.acceleration.AccelerationReport;
import rkcc.studio.compiler.acceleration.CacheStatistics;
import rkcc.studio.compiler.artifacts.ExportedAstNode;
import rkcc.studio.compiler.artifacts.ExportedIrArtifact;
import rkcc.studio.compiler.artifacts.ExportedToken;
import rkcc.studio.compiler.capabilities.CompilationStage;
import rkcc.studio.compiler.capabilities.OptimizationLevel;
import rkcc.studio.compiler.optimization.OptimizationReport;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Parses structured RKCC JSON compilation snapshots (`CompilerStageJsonExporter` and Schema v1
 * extensions) plus verified textual diagnostics (`javac` and `BoolCompiler`) without fabricating
 * line numbers or stage metrics.
 */
public final class CompilerContractResultParser {

    public record ParsedBackendPayload(
        boolean parsedStructuredJson,
        boolean success,
        CompilationStage failedStage,
        List<CompilerDiagnostic> diagnostics,
        List<ExportedToken> tokens,
        ExportedAstNode astRoot,
        String assemblyText,
        Double compilerReportedTotalMs,
        Map<CompilationStage, Double> stageTimingsMs,
        AccelerationReport accelerationReport,
        OptimizationReport optimizationReport,
        List<ExportedIrArtifact> irArtifacts
    ) {
    }

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final Pattern JAVAC_DIAG_LINE =
        Pattern.compile("^(.+?):(\\d+):(?:(\\d+):)?\\s*(error|warning|note):\\s*(.+)$");
    private static final Pattern BOOL_DIAG_LINE =
        Pattern.compile("^(lexical|syntax|semantic|limit)\\s+error(?:\\s+at\\s+(\\d+):(\\d+))?:\\s*(.+)$",
            Pattern.CASE_INSENSITIVE);

    private CompilerContractResultParser() {
    }

    public static ParsedBackendPayload parseJsonSnapshot(String rawJson, Path sourceFile) throws IOException {
        if (rawJson == null || rawJson.isBlank()) {
            throw new IOException("Empty JSON compilation output.");
        }
        JsonNode root = MAPPER.readTree(rawJson);
        if (root == null || !root.isObject()) {
            throw new IOException("Compiler JSON root must be an object.");
        }

        boolean success = root.has("success")
            ? root.get("success").asBoolean(false)
            : "success".equalsIgnoreCase(root.path("status").asText(""));
        CompilationStage failedStage = CompilationStage.parseOrUnknown(root.path("failedStage").asText(""));

        List<CompilerDiagnostic> diagnostics = new ArrayList<>();
        JsonNode diagsNode = root.get("diagnostics");
        if (diagsNode != null && diagsNode.isArray()) {
            for (JsonNode d : diagsNode) {
                String code = d.path("code").asText("");
                DiagnosticSeverity sev = DiagnosticSeverity.parseOrDefault(
                    d.path("severity").asText("ERROR"), DiagnosticSeverity.ERROR);
                CompilationStage stage = CompilationStage.parseOrUnknown(d.path("phase").asText(""));
                if (stage == CompilationStage.UNKNOWN) {
                    stage = CompilationStage.parseOrUnknown(d.path("stage").asText(""));
                }
                String msg = d.path("message").asText("Compiler diagnostic");
                JsonNode loc = d.get("location");
                int line = loc != null && loc.isObject() ? loc.path("line").asInt(0) : d.path("line").asInt(0);
                int col = loc != null && loc.isObject() ? loc.path("column").asInt(0) : d.path("column").asInt(0);
                Path file = d.has("file") && !d.get("file").asText("").isBlank()
                    ? Path.of(d.get("file").asText())
                    : sourceFile;
                diagnostics.add(new CompilerDiagnostic(sev, code, file, line, col, stage, msg, msg));
            }
        }

        List<ExportedToken> tokens = new ArrayList<>();
        JsonNode tokensNode = root.get("tokens");
        if (tokensNode != null && tokensNode.isArray()) {
            for (int i = 0; i < tokensNode.size(); i++) {
                JsonNode t = tokensNode.get(i);
                JsonNode loc = t.path("location");
                tokens.add(new ExportedToken(
                    i,
                    t.path("type").asText("TOKEN"),
                    t.path("lexeme").asText(""),
                    loc.path("line").asInt(t.path("line").asInt(0)),
                    loc.path("column").asInt(t.path("column").asInt(0)),
                    loc.path("offset").asInt(t.path("offset").asInt(0))
                ));
            }
        }

        ExportedAstNode astRoot = parseAstNode(root.get("ast"));
        String assembly = root.has("assembly") && root.get("assembly").isTextual()
            ? root.get("assembly").asText()
            : null;

        // Parse Schema v1 metrics / acceleration / optimization / IR sections if emitted
        JsonNode metricsNode = root.path("metrics");
        Double compilerTotalMs = metricsNode.has("compilationTimeMs") && metricsNode.get("compilationTimeMs").isNumber()
            ? metricsNode.get("compilationTimeMs").asDouble() : null;
        Map<CompilationStage, Double> stageTimings = new LinkedHashMap<>();
        JsonNode stagesNode = metricsNode.path("stageTimings");
        if (stagesNode.isObject()) {
            stagesNode.fields().forEachRemaining(entry -> {
                if (entry.getValue().isNumber()) {
                    stageTimings.put(
                        CompilationStage.parseOrUnknown(entry.getKey()),
                        entry.getValue().asDouble()
                    );
                }
            });
        }

        AccelerationReport accelReport = parseAccelerationReport(root.get("acceleration"));
        OptimizationReport optReport = parseOptimizationReport(root.get("optimization"));
        List<ExportedIrArtifact> irList = parseIrArtifacts(root.get("ir"));

        return new ParsedBackendPayload(
            true,
            success,
            failedStage,
            diagnostics,
            tokens,
            astRoot,
            assembly,
            compilerTotalMs,
            stageTimings,
            accelReport,
            optReport,
            irList
        );
    }

    public static List<CompilerDiagnostic> parseJavacTextOutput(String output, Path fallbackSource) {
        if (output == null || output.isBlank()) {
            return List.of();
        }
        List<CompilerDiagnostic> list = new ArrayList<>();
        for (String rawLine : output.replace("\r\n", "\n").split("\n")) {
            String trimmed = rawLine.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            Matcher m = JAVAC_DIAG_LINE.matcher(trimmed);
            if (m.matches()) {
                Path path = Path.of(m.group(1).trim());
                int line = parsePositiveInt(m.group(2));
                int col = m.group(3) != null ? parsePositiveInt(m.group(3)) : 0;
                DiagnosticSeverity sev = DiagnosticSeverity.parseOrDefault(m.group(4), DiagnosticSeverity.ERROR);
                String msg = m.group(5).trim();
                list.add(new CompilerDiagnostic(sev, "", path, line, col, CompilationStage.SEMANTIC, msg, rawLine));
            }
        }
        if (list.isEmpty() && output.toLowerCase(Locale.ROOT).contains("error")) {
            list.add(new CompilerDiagnostic(
                DiagnosticSeverity.ERROR, "", fallbackSource, 0, 0, CompilationStage.SYNTAX,
                output.trim(), output.trim()
            ));
        }
        return list;
    }

    public static List<CompilerDiagnostic> parseBoolCompilerOutput(String output, Path sourceFile) {
        if (output == null || output.isBlank()) {
            return List.of();
        }
        List<CompilerDiagnostic> list = new ArrayList<>();
        for (String rawLine : output.replace("\r\n", "\n").split("\n")) {
            String trimmed = rawLine.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            Matcher m = BOOL_DIAG_LINE.matcher(trimmed);
            if (m.matches()) {
                CompilationStage stage = CompilationStage.parseOrUnknown(m.group(1));
                int line = m.group(2) != null ? parsePositiveInt(m.group(2)) : 0;
                int col = m.group(3) != null ? parsePositiveInt(m.group(3)) : 0;
                String detail = m.group(4).trim();
                list.add(new CompilerDiagnostic(
                    DiagnosticSeverity.ERROR, m.group(1).toUpperCase(Locale.ROOT),
                    sourceFile, line, col, stage, detail, rawLine
                ));
            }
        }
        if (list.isEmpty() && output.toLowerCase(Locale.ROOT).contains("error")) {
            list.add(new CompilerDiagnostic(
                DiagnosticSeverity.ERROR, "", sourceFile, 0, 0, CompilationStage.UNKNOWN,
                output.trim(), output.trim()
            ));
        }
        return list;
    }

    private static ExportedAstNode parseAstNode(JsonNode node) {
        if (node == null || !node.isObject()) {
            return null;
        }
        String kind = node.path("nodeKind").asText("AstNode");
        String value = node.path("value").asText(node.path("name").asText(node.path("operator").asText("")));
        String resolvedType = node.has("resolvedType") && node.get("resolvedType").isTextual()
            ? node.get("resolvedType").asText("") : "";
        String constVal = node.has("constantValue") && node.get("constantValue").isTextual()
            ? node.get("constantValue").asText("") : "";
        JsonNode loc = node.path("location");
        int line = loc.path("line").asInt(node.path("line").asInt(0));
        int col = loc.path("column").asInt(node.path("column").asInt(0));

        List<ExportedAstNode> children = new ArrayList<>();
        for (String arrayKey : new String[]{"statements", "children", "arguments", "operands"}) {
            JsonNode arr = node.get(arrayKey);
            if (arr != null && arr.isArray()) {
                for (JsonNode child : arr) {
                    ExportedAstNode parsed = parseAstNode(child);
                    if (parsed != null) {
                        children.add(parsed);
                    }
                }
            }
        }
        for (String singleKey : new String[]{"initializer", "expression", "target", "valueExpression", "left", "right", "operand"}) {
            JsonNode child = node.get(singleKey);
            if (child != null && child.isObject()) {
                ExportedAstNode parsed = parseAstNode(child);
                if (parsed != null) {
                    children.add(parsed);
                }
            }
        }
        return new ExportedAstNode(kind, value, resolvedType, constVal, line, col, children);
    }

    private static AccelerationReport parseAccelerationReport(JsonNode node) {
        if (node == null || !node.isObject()) {
            return null;
        }
        boolean supported = node.path("supported").asBoolean(false);
        boolean enabled = node.path("enabled").asBoolean(false);
        Boolean cacheHit = node.has("cacheHit") && node.get("cacheHit").isBoolean()
            ? node.get("cacheHit").asBoolean() : null;
        Integer hits = intOrNull(node, "hitCount");
        Integer misses = intOrNull(node, "missCount");
        Double hitRate = doubleOrNull(node, "hitRatePercent");
        Integer cachedCount = intOrNull(node, "cachedArtifactCount");
        Long cacheSize = longOrNull(node, "cacheSizeBytes");
        String invReason = node.path("invalidationReason").asText("");
        List<String> reused = textList(node.get("reusedArtifacts"));
        List<String> recompiled = textList(node.get("recompiledArtifacts"));
        Double cachedMs = doubleOrNull(node, "cachedDurationMs");
        Double uncachedMs = doubleOrNull(node, "uncachedDurationMs");

        CacheStatistics cacheStats = new CacheStatistics(
            cacheHit, hits, misses, hitRate, cachedCount, cacheSize,
            invReason, reused, recompiled, cachedMs, uncachedMs
        );
        return new AccelerationReport(
            supported,
            enabled,
            cacheStats,
            textList(node.get("changedUnits")),
            textList(node.get("unchangedUnits")),
            intOrNull(node, "completedTasks"),
            intOrNull(node, "totalTasks"),
            intOrNull(node, "activeWorkers"),
            doubleOrNull(node, "incrementalDurationMs"),
            doubleOrNull(node, "parallelDurationMs"),
            node.path("summary").asText("")
        );
    }

    private static OptimizationReport parseOptimizationReport(JsonNode node) {
        if (node == null || !node.isObject()) {
            return null;
        }
        boolean supported = node.path("supported").asBoolean(false);
        boolean enabled = node.path("enabled").asBoolean(false);
        OptimizationLevel level = OptimizationLevel.parseOrDefault(
            node.path("level").asText(""), OptimizationLevel.NONE);
        List<String> passes = textList(node.get("appliedPasses"));
        Map<String, String> summaries = new LinkedHashMap<>();
        JsonNode sumNode = node.get("passSummaries");
        if (sumNode != null && sumNode.isObject()) {
            sumNode.fields().forEachRemaining(e -> summaries.put(e.getKey(), e.getValue().asText("")));
        }
        return new OptimizationReport(
            supported,
            enabled,
            level,
            passes,
            summaries,
            longOrNull(node, "codeSizeBytesBefore"),
            longOrNull(node, "codeSizeBytesAfter"),
            node.path("rawReportText").asText("")
        );
    }

    private static List<ExportedIrArtifact> parseIrArtifacts(JsonNode node) {
        if (node == null || !node.isArray()) {
            return List.of();
        }
        List<ExportedIrArtifact> out = new ArrayList<>();
        for (JsonNode entry : node) {
            if (entry.isObject()) {
                out.add(new ExportedIrArtifact(
                    entry.path("formatId").asText("ir"),
                    entry.path("title").asText("Intermediate Representation"),
                    entry.path("content").asText(""),
                    entry.has("path") && !entry.get("path").asText("").isBlank()
                        ? Path.of(entry.get("path").asText()) : null
                ));
            }
        }
        return out;
    }

    private static List<String> textList(JsonNode node) {
        if (node == null || !node.isArray()) {
            return List.of();
        }
        List<String> out = new ArrayList<>();
        for (JsonNode n : node) {
            if (n.isTextual() && !n.asText().isBlank()) {
                out.add(n.asText().trim());
            }
        }
        return out;
    }

    private static Integer intOrNull(JsonNode n, String key) {
        return n.has(key) && n.get(key).isNumber() ? n.get(key).asInt() : null;
    }

    private static Long longOrNull(JsonNode n, String key) {
        return n.has(key) && n.get(key).isNumber() ? n.get(key).asLong() : null;
    }

    private static Double doubleOrNull(JsonNode n, String key) {
        return n.has(key) && n.get(key).isNumber() ? n.get(key).asDouble() : null;
    }

    private static int parsePositiveInt(String raw) {
        try {
            return Math.max(0, Integer.parseInt(raw));
        } catch (NumberFormatException ex) {
            return 0;
        }
    }
}
