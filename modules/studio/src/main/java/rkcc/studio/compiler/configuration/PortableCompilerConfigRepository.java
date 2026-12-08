package rkcc.studio.compiler.configuration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import rkcc.studio.compiler.acceleration.AccelerationConfiguration;
import rkcc.studio.compiler.capabilities.OptimizationLevel;
import rkcc.studio.compiler.capabilities.TargetPlatform;
import rkcc.studio.compiler.optimization.OptimizationConfiguration;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Persists portable project compiler settings (`.rkcc-compiler.json`, stripped of machine-specific
 * executable paths) separately from local developer compiler overrides under user app data.
 */
public final class PortableCompilerConfigRepository {

    public static final String PORTABLE_FILENAME = ".rkcc-compiler.json";

    private static final ObjectMapper MAPPER = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);

    public static Path defaultLocalConfigPath() {
        String localAppData = System.getenv("LOCALAPPDATA");
        Path base = (localAppData != null && !localAppData.isBlank())
            ? Path.of(localAppData, "RKCCStudio", "compiler")
            : Path.of(System.getProperty("user.home"), ".rkcc-studio", "compiler");
        return base.resolve("local-developer-config.json").toAbsolutePath().normalize();
    }

    public CompilerConfiguration loadMerged(Path workspaceRoot, Path localOverrideFile) {
        CompilerConfiguration config = CompilerConfiguration.defaults();
        if (workspaceRoot != null) {
            Path portable = workspaceRoot.resolve(PORTABLE_FILENAME);
            if (Files.isRegularFile(portable)) {
                config = applyPortableJson(config, portable);
            }
        }
        Path localFile = localOverrideFile != null ? localOverrideFile : defaultLocalConfigPath();
        if (Files.isRegularFile(localFile)) {
            config = applyLocalOverrideJson(config, localFile);
        }
        return config;
    }

    public void savePortableProjectConfig(Path workspaceRoot, CompilerConfiguration config) throws IOException {
        Objects.requireNonNull(workspaceRoot, "workspaceRoot must not be null");
        Objects.requireNonNull(config, "config must not be null");
        Files.createDirectories(workspaceRoot);
        ObjectNode root = MAPPER.createObjectNode();
        root.put("schemaVersion", 1);
        root.put("activeProviderId", config.activeProviderId());
        root.put("targetPlatform", config.targetPlatform().id());
        root.put("relativeBuildDir", config.relativeBuildDir());
        root.set("extraCompilerArgs", toArray(config.extraCompilerArgs()));
        root.set("programArgs", toArray(config.programArgs()));

        ObjectNode accel = root.putObject("acceleration");
        accel.put("enabled", config.acceleration().enabled());
        accel.put("cachingEnabled", config.acceleration().cachingEnabled());
        accel.put("incrementalEnabled", config.acceleration().incrementalEnabled());
        accel.put("parallelEnabled", config.acceleration().parallelEnabled());
        accel.put("workerCount", config.acceleration().workerCount());
        accel.put("stageProfilingEnabled", config.acceleration().stageProfilingEnabled());

        ObjectNode opt = root.putObject("optimization");
        opt.put("enabled", config.optimization().enabled());
        opt.put("level", config.optimization().level().name());
        opt.set("selectedPassIds", toArray(config.optimization().selectedPassIds()));
        opt.put("requestReport", config.optimization().requestReport());

        MAPPER.writeValue(workspaceRoot.resolve(PORTABLE_FILENAME).toFile(), root);
    }

    public void saveLocalDeveloperOverride(Path localOverrideFile, CompilerConfiguration config) throws IOException {
        Objects.requireNonNull(config, "config must not be null");
        Path target = localOverrideFile != null ? localOverrideFile : defaultLocalConfigPath();
        if (target.getParent() != null) {
            Files.createDirectories(target.getParent());
        }
        ObjectNode root = MAPPER.createObjectNode();
        root.put("schemaVersion", 1);
        root.put("activeProviderId", config.activeProviderId());
        root.put("targetPlatform", config.targetPlatform().id());
        root.put("relativeBuildDir", config.relativeBuildDir());
        root.set("extraCompilerArgs", toArray(config.extraCompilerArgs()));
        root.set("programArgs", toArray(config.programArgs()));
        root.put("rkccCompilerLocation", config.rkccCompilerLocation());
        root.put("rkccMainClass", config.rkccMainClass());
        root.put("rkccExecutablePath", config.rkccExecutablePath());
        root.put("rkccCapabilitiesFlag", config.rkccCapabilitiesFlag());
        root.put("javaExecutablePath", config.javaExecutablePath());
        root.put("javacExecutablePath", config.javacExecutablePath());
        root.put("nasmExecutablePath", config.nasmExecutablePath());
        root.put("gccExecutablePath", config.gccExecutablePath());
        root.put("linkerExecutablePath", config.linkerExecutablePath());

        ObjectNode accel = root.putObject("acceleration");
        accel.put("enabled", config.acceleration().enabled());
        accel.put("cachingEnabled", config.acceleration().cachingEnabled());
        accel.put("incrementalEnabled", config.acceleration().incrementalEnabled());
        accel.put("parallelEnabled", config.acceleration().parallelEnabled());
        accel.put("workerCount", config.acceleration().workerCount());
        accel.put("cacheDirectory", config.acceleration().cacheDirectory() != null
            ? config.acceleration().cacheDirectory().toString() : "");
        accel.put("stageProfilingEnabled", config.acceleration().stageProfilingEnabled());

        ObjectNode opt = root.putObject("optimization");
        opt.put("enabled", config.optimization().enabled());
        opt.put("level", config.optimization().level().name());
        opt.set("selectedPassIds", toArray(config.optimization().selectedPassIds()));
        opt.put("requestReport", config.optimization().requestReport());

        MAPPER.writeValue(target.toFile(), root);
    }

    private CompilerConfiguration applyPortableJson(CompilerConfiguration base, Path file) {
        try {
            JsonNode root = MAPPER.readTree(file.toFile());
            if (root == null || !root.isObject()) {
                return base;
            }
            return mergeCommonFields(base, root, false);
        } catch (IOException ignored) {
            return base;
        }
    }

    private CompilerConfiguration applyLocalOverrideJson(CompilerConfiguration base, Path file) {
        try {
            JsonNode root = MAPPER.readTree(file.toFile());
            if (root == null || !root.isObject()) {
                return base;
            }
            return mergeCommonFields(base, root, true);
        } catch (IOException ignored) {
            return base;
        }
    }

    private CompilerConfiguration mergeCommonFields(CompilerConfiguration base, JsonNode root, boolean allowLocalPaths) {
        String provider = text(root, "activeProviderId", base.activeProviderId());
        TargetPlatform target = TargetPlatform.parseOrDefault(
            text(root, "targetPlatform", base.targetPlatform().id()), base.targetPlatform());
        String buildDir = text(root, "relativeBuildDir", base.relativeBuildDir());
        List<String> compilerArgs = root.has("extraCompilerArgs")
            ? stringList(root.get("extraCompilerArgs")) : base.extraCompilerArgs();
        List<String> progArgs = root.has("programArgs")
            ? stringList(root.get("programArgs")) : base.programArgs();

        JsonNode accelNode = root.path("acceleration");
        Path cacheDir = base.acceleration().cacheDirectory();
        if (allowLocalPaths && accelNode.has("cacheDirectory") && !accelNode.get("cacheDirectory").asText("").isBlank()) {
            cacheDir = Path.of(accelNode.get("cacheDirectory").asText(""));
        }
        AccelerationConfiguration accel = accelNode.isObject()
            ? new AccelerationConfiguration(
                accelNode.path("enabled").asBoolean(base.acceleration().enabled()),
                accelNode.path("cachingEnabled").asBoolean(base.acceleration().cachingEnabled()),
                accelNode.path("incrementalEnabled").asBoolean(base.acceleration().incrementalEnabled()),
                accelNode.path("parallelEnabled").asBoolean(base.acceleration().parallelEnabled()),
                accelNode.path("workerCount").asInt(base.acceleration().workerCount()),
                cacheDir,
                accelNode.path("stageProfilingEnabled").asBoolean(base.acceleration().stageProfilingEnabled())
            )
            : base.acceleration();

        JsonNode optNode = root.path("optimization");
        OptimizationConfiguration opt = optNode.isObject()
            ? new OptimizationConfiguration(
                optNode.path("enabled").asBoolean(base.optimization().enabled()),
                OptimizationLevel.parseOrDefault(optNode.path("level").asText(""), base.optimization().level()),
                optNode.has("selectedPassIds") ? stringList(optNode.get("selectedPassIds")) : base.optimization().selectedPassIds(),
                optNode.path("requestReport").asBoolean(base.optimization().requestReport())
            )
            : base.optimization();

        return new CompilerConfiguration(
            provider,
            target,
            buildDir,
            compilerArgs,
            progArgs,
            allowLocalPaths ? text(root, "rkccCompilerLocation", base.rkccCompilerLocation()) : base.rkccCompilerLocation(),
            allowLocalPaths ? text(root, "rkccMainClass", base.rkccMainClass()) : base.rkccMainClass(),
            allowLocalPaths ? text(root, "rkccExecutablePath", base.rkccExecutablePath()) : base.rkccExecutablePath(),
            allowLocalPaths ? text(root, "rkccCapabilitiesFlag", base.rkccCapabilitiesFlag()) : base.rkccCapabilitiesFlag(),
            allowLocalPaths ? text(root, "javaExecutablePath", base.javaExecutablePath()) : base.javaExecutablePath(),
            allowLocalPaths ? text(root, "javacExecutablePath", base.javacExecutablePath()) : base.javacExecutablePath(),
            allowLocalPaths ? text(root, "nasmExecutablePath", base.nasmExecutablePath()) : base.nasmExecutablePath(),
            allowLocalPaths ? text(root, "gccExecutablePath", base.gccExecutablePath()) : base.gccExecutablePath(),
            allowLocalPaths ? text(root, "linkerExecutablePath", base.linkerExecutablePath()) : base.linkerExecutablePath(),
            accel,
            opt
        );
    }

    private static ArrayNode toArray(List<String> values) {
        ArrayNode arr = MAPPER.createArrayNode();
        for (String v : values) {
            arr.add(v);
        }
        return arr;
    }

    private static List<String> stringList(JsonNode node) {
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

    private static String text(JsonNode obj, String key, String fallback) {
        if (obj == null || !obj.has(key) || !obj.get(key).isTextual()) {
            return fallback;
        }
        String val = obj.get(key).asText("");
        return val.isBlank() ? fallback : val.trim();
    }
}
