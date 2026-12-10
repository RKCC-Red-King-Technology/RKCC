package rkcc.studio.compiler.benchmark;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import rkcc.studio.compiler.capabilities.OptimizationLevel;
import rkcc.studio.compiler.capabilities.TargetPlatform;
import rkcc.studio.compiler.execution.CompilationResult;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Stores recent compilation timing records and persisted benchmark results locally with CSV and
 * JSON export support.
 */
public final class PerformanceHistoryService {

    public record PerformanceRecord(
        Instant timestamp,
        String buildId,
        String providerId,
        String providerDisplayName,
        String sourceName,
        TargetPlatform targetPlatform,
        boolean success,
        double editorDurationMs,
        Double compilerReportedMs,
        long totalArtifactBytes,
        boolean accelerationEnabled,
        Boolean cacheHit,
        boolean optimizationEnabled,
        OptimizationLevel optimizationLevel
    ) {
    }

    private static final ObjectMapper MAPPER = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);
    private static final int MAX_PERF_RECORDS = 100;
    private static final int MAX_BENCHMARK_RECORDS = 100;

    private final Path historyFile;
    private final List<PerformanceRecord> compilationHistory = new ArrayList<>();
    private final List<BenchmarkResult> benchmarkHistory = new ArrayList<>();

    public PerformanceHistoryService() {
        this(defaultHistoryFile());
    }

    public PerformanceHistoryService(Path historyFile) {
        this.historyFile = Objects.requireNonNull(historyFile, "historyFile must not be null")
            .toAbsolutePath().normalize();
        loadFromDisk();
    }

    public static Path defaultHistoryFile() {
        String localAppData = System.getenv("LOCALAPPDATA");
        Path base = (localAppData != null && !localAppData.isBlank())
            ? Path.of(localAppData, "RKCCStudio", "compiler")
            : Path.of(System.getProperty("user.home"), ".rkcc-studio", "compiler");
        return base.resolve("benchmark-history.json").toAbsolutePath().normalize();
    }

    public synchronized void recordCompilation(CompilationResult res) {
        if (res == null || res.cancelled()) {
            return;
        }
        String sourceName = res.sourceFile() != null && res.sourceFile().getFileName() != null
            ? res.sourceFile().getFileName().toString() : "unknown";
        boolean accelEnabled = res.accelerationReport() != null && res.accelerationReport().enabled();
        Boolean cacheHit = res.accelerationReport() != null && res.accelerationReport().cacheStatistics() != null
            ? res.accelerationReport().cacheStatistics().cacheHit() : null;
        boolean optEnabled = res.optimizationReport() != null && res.optimizationReport().enabled();
        OptimizationLevel optLvl = res.optimizationReport() != null
            ? res.optimizationReport().level() : OptimizationLevel.NONE;

        compilationHistory.add(new PerformanceRecord(
            res.completedAt() != null ? res.completedAt() : Instant.now(),
            res.buildId(),
            res.providerId(),
            res.providerDisplayName(),
            sourceName,
            res.targetPlatform(),
            res.success(),
            res.metrics() != null ? res.metrics().editorMeasuredTotalMs() : 0.0,
            res.metrics() != null ? res.metrics().compilerReportedTotalMs() : null,
            res.metrics() != null ? res.metrics().totalArtifactBytes() : 0L,
            accelEnabled,
            cacheHit,
            optEnabled,
            optLvl
        ));
        if (compilationHistory.size() > MAX_PERF_RECORDS) {
            compilationHistory.remove(0);
        }
    }

    public synchronized void recordBenchmark(BenchmarkResult result) {
        if (result == null) {
            return;
        }
        benchmarkHistory.add(0, result);
        if (benchmarkHistory.size() > MAX_BENCHMARK_RECORDS) {
            benchmarkHistory.remove(benchmarkHistory.size() - 1);
        }
        saveToDisk();
    }

    public synchronized List<PerformanceRecord> compilationHistory() {
        return Collections.unmodifiableList(new ArrayList<>(compilationHistory));
    }

    public synchronized List<BenchmarkResult> benchmarkHistory() {
        return Collections.unmodifiableList(new ArrayList<>(benchmarkHistory));
    }

    public synchronized void clearBenchmarkHistory() {
        benchmarkHistory.clear();
        saveToDisk();
    }

    public String formatCsv(List<BenchmarkResult> results) {
        StringBuilder sb = new StringBuilder();
        sb.append("id,timestamp,compilerId,compilerVersion,os,arch,target,source,mode,methodology,"
            + "warmUp,iterations,success,cancelled,minMs,maxMs,meanMs,medianMs,stdDevMs,"
            + "comparisonMeanMs,speedupRatio,percentageImprovement,equivalentOutput\n");
        if (results == null) {
            return sb.toString();
        }
        for (BenchmarkResult r : results) {
            BenchmarkStatistics ps = r.primaryStats();
            BenchmarkStatistics cs = r.comparisonStats();
            sb.append(csvCell(r.id())).append(',')
                .append(csvCell(r.timestamp() != null ? r.timestamp().toString() : "")).append(',')
                .append(csvCell(r.compilerId())).append(',')
                .append(csvCell(r.compilerVersion())).append(',')
                .append(csvCell(r.operatingSystem())).append(',')
                .append(csvCell(r.architecture())).append(',')
                .append(csvCell(r.targetPlatform() != null ? r.targetPlatform().id() : "")).append(',')
                .append(csvCell(r.sourceFileName())).append(',')
                .append(csvCell(r.mode().name())).append(',')
                .append(csvCell(r.methodologyLabel())).append(',')
                .append(r.warmUpIterations()).append(',')
                .append(r.requestedIterations()).append(',')
                .append(r.success()).append(',')
                .append(r.cancelled()).append(',')
                .append(fmtNum(ps != null ? ps.minMs() : Double.NaN)).append(',')
                .append(fmtNum(ps != null ? ps.maxMs() : Double.NaN)).append(',')
                .append(fmtNum(ps != null ? ps.meanMs() : Double.NaN)).append(',')
                .append(fmtNum(ps != null ? ps.medianMs() : Double.NaN)).append(',')
                .append(fmtNum(ps != null ? ps.standardDeviationMs() : Double.NaN)).append(',')
                .append(fmtNum(cs != null ? cs.meanMs() : Double.NaN)).append(',')
                .append(fmtNum(r.speedupRatio())).append(',')
                .append(fmtNum(r.percentageImprovement())).append(',')
                .append(r.equivalentProgramOutput() != null ? r.equivalentProgramOutput().toString() : "")
                .append('\n');
        }
        return sb.toString();
    }

    public String formatJson(List<BenchmarkResult> results) throws IOException {
        ObjectNode root = MAPPER.createObjectNode();
        root.put("schemaVersion", 1);
        root.put("exportedAt", Instant.now().toString());
        ArrayNode arr = root.putArray("benchmarks");
        if (results != null) {
            for (BenchmarkResult r : results) {
                arr.add(toJsonNode(r));
            }
        }
        return MAPPER.writeValueAsString(root);
    }

    public void exportCsv(Path destination, List<BenchmarkResult> results) throws IOException {
        Objects.requireNonNull(destination, "destination must not be null");
        if (destination.getParent() != null) {
            Files.createDirectories(destination.getParent());
        }
        Files.writeString(destination, formatCsv(results), StandardCharsets.UTF_8);
    }

    public void exportJson(Path destination, List<BenchmarkResult> results) throws IOException {
        Objects.requireNonNull(destination, "destination must not be null");
        if (destination.getParent() != null) {
            Files.createDirectories(destination.getParent());
        }
        Files.writeString(destination, formatJson(results), StandardCharsets.UTF_8);
    }

    private void saveToDisk() {
        try {
            if (historyFile.getParent() != null) {
                Files.createDirectories(historyFile.getParent());
            }
            Files.writeString(historyFile, formatJson(benchmarkHistory), StandardCharsets.UTF_8);
        } catch (IOException ignored) {
        }
    }

    private void loadFromDisk() {
        if (!Files.isRegularFile(historyFile)) {
            return;
        }
        try {
            JsonNode root = MAPPER.readTree(historyFile.toFile());
            JsonNode arr = root != null ? root.path("benchmarks") : null;
            if (arr == null || !arr.isArray()) {
                return;
            }
            for (JsonNode n : arr) {
                if (n.isObject()) {
                    benchmarkHistory.add(fromJsonNode(n));
                }
            }
        } catch (IOException | RuntimeException ignored) {
        }
    }

    private static ObjectNode toJsonNode(BenchmarkResult r) {
        ObjectNode o = MAPPER.createObjectNode();
        o.put("id", r.id());
        o.put("timestamp", r.timestamp() != null ? r.timestamp().toString() : "");
        o.put("compilerId", r.compilerId());
        o.put("compilerName", r.compilerName());
        o.put("compilerVersion", r.compilerVersion());
        o.put("operatingSystem", r.operatingSystem());
        o.put("architecture", r.architecture());
        o.put("targetPlatform", r.targetPlatform() != null ? r.targetPlatform().id() : "");
        o.put("sourceFileName", r.sourceFileName());
        o.put("mode", r.mode().name());
        o.put("methodologyLabel", r.methodologyLabel());
        o.put("warmUpIterations", r.warmUpIterations());
        o.put("requestedIterations", r.requestedIterations());
        o.put("accelerationEnabled", r.accelerationEnabled());
        o.put("optimizationEnabled", r.optimizationEnabled());
        o.put("optimizationLevel", r.optimizationLevel().name());
        o.put("success", r.success());
        o.put("cancelled", r.cancelled());
        o.put("statusMessage", r.statusMessage());
        ArrayNode pSamples = o.putArray("primarySamplesMs");
        for (Double d : r.primarySamplesMs()) {
            pSamples.add(d);
        }
        putStats(o.putObject("primaryStats"), r.primaryStats());
        if (r.comparisonStats() != null) {
            ArrayNode cSamples = o.putArray("comparisonSamplesMs");
            for (Double d : r.comparisonSamplesMs()) {
                cSamples.add(d);
            }
            putStats(o.putObject("comparisonStats"), r.comparisonStats());
        }
        if (Double.isFinite(r.speedupRatio())) {
            o.put("speedupRatio", r.speedupRatio());
        } else {
            o.putNull("speedupRatio");
        }
        if (Double.isFinite(r.percentageImprovement())) {
            o.put("percentageImprovement", r.percentageImprovement());
        } else {
            o.putNull("percentageImprovement");
        }
        if (r.equivalentProgramOutput() != null) {
            o.put("equivalentProgramOutput", r.equivalentProgramOutput());
        } else {
            o.putNull("equivalentProgramOutput");
        }
        return o;
    }

    private static void putStats(ObjectNode target, BenchmarkStatistics s) {
        if (s == null) {
            return;
        }
        target.put("validSampleCount", s.validSampleCount());
        target.put("minMs", Double.isFinite(s.minMs()) ? s.minMs() : 0.0);
        target.put("maxMs", Double.isFinite(s.maxMs()) ? s.maxMs() : 0.0);
        target.put("meanMs", Double.isFinite(s.meanMs()) ? s.meanMs() : 0.0);
        target.put("medianMs", Double.isFinite(s.medianMs()) ? s.medianMs() : 0.0);
        target.put("standardDeviationMs", Double.isFinite(s.standardDeviationMs()) ? s.standardDeviationMs() : 0.0);
    }

    private static BenchmarkResult fromJsonNode(JsonNode n) {
        List<Double> pSamples = new ArrayList<>();
        n.path("primarySamplesMs").forEach(v -> pSamples.add(v.asDouble()));
        List<Double> cSamples = new ArrayList<>();
        n.path("comparisonSamplesMs").forEach(v -> cSamples.add(v.asDouble()));
        BenchmarkStatistics ps = BenchmarkStatistics.compute(pSamples);
        BenchmarkStatistics cs = cSamples.isEmpty() ? null : BenchmarkStatistics.compute(cSamples);
        double speedup = n.has("speedupRatio") && n.get("speedupRatio").isNumber()
            ? n.get("speedupRatio").asDouble() : Double.NaN;
        double imp = n.has("percentageImprovement") && n.get("percentageImprovement").isNumber()
            ? n.get("percentageImprovement").asDouble() : Double.NaN;
        Boolean eqOut = n.has("equivalentProgramOutput") && n.get("equivalentProgramOutput").isBoolean()
            ? n.get("equivalentProgramOutput").asBoolean() : null;
        return new BenchmarkResult(
            n.path("id").asText(""),
            parseInstantOrNow(n.path("timestamp").asText("")),
            n.path("compilerId").asText(""),
            n.path("compilerName").asText(""),
            n.path("compilerVersion").asText(""),
            n.path("operatingSystem").asText(""),
            n.path("architecture").asText(""),
            TargetPlatform.parseOrDefault(n.path("targetPlatform").asText(""), TargetPlatform.JVM_BYTECODE),
            n.path("sourceFileName").asText(""),
            parseMode(n.path("mode").asText("")),
            n.path("methodologyLabel").asText(""),
            n.path("warmUpIterations").asInt(0),
            n.path("requestedIterations").asInt(1),
            n.path("accelerationEnabled").asBoolean(false),
            n.path("optimizationEnabled").asBoolean(false),
            OptimizationLevel.parseOrDefault(n.path("optimizationLevel").asText(""), OptimizationLevel.NONE),
            n.path("success").asBoolean(false),
            n.path("cancelled").asBoolean(false),
            n.path("statusMessage").asText(""),
            pSamples,
            ps,
            cSamples,
            cs,
            speedup,
            imp,
            eqOut
        );
    }

    private static Instant parseInstantOrNow(String raw) {
        try {
            return raw == null || raw.isBlank() ? Instant.now() : Instant.parse(raw);
        } catch (RuntimeException ex) {
            return Instant.now();
        }
    }

    private static BenchmarkRequest.BenchmarkMode parseMode(String raw) {
        try {
            return BenchmarkRequest.BenchmarkMode.valueOf(raw);
        } catch (RuntimeException ex) {
            return BenchmarkRequest.BenchmarkMode.COMPILE_BENCHMARK;
        }
    }

    private static String fmtNum(double val) {
        return Double.isFinite(val) ? String.format(Locale.US, "%.4f", val) : "";
    }

    private static String csvCell(String val) {
        if (val == null) {
            return "\"\"";
        }
        String escaped = val.replace("\"", "\"\"");
        return "\"" + escaped + "\"";
    }
}
