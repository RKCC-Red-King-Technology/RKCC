package rkcc.studio.compiler.toolchain;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Aggregated toolchain probe report created by {@link ToolchainDetector}.
 */
public record ToolchainReport(
    Instant detectedAt,
    String operatingSystem,
    String architecture,
    List<ToolStatus> tools
) {

    public ToolchainReport {
        tools = tools == null ? List.of() : List.copyOf(tools);
    }

    public Optional<ToolStatus> find(String toolId) {
        if (toolId == null || toolId.isBlank()) {
            return Optional.empty();
        }
        return tools.stream().filter(t -> t.toolId().equalsIgnoreCase(toolId.trim())).findFirst();
    }

    public boolean isAvailable(String toolId) {
        return find(toolId).map(ToolStatus::available).orElse(false);
    }
}
