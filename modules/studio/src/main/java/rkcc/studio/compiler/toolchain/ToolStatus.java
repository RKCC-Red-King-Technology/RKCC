package rkcc.studio.compiler.toolchain;

import java.nio.file.Path;
import java.util.Objects;

/**
 * Detection summary for an individual compiler, assembler, linker, runtime, or subsystem tool.
 */
public record ToolStatus(
    String toolId,
    String displayName,
    Path executableOrLocation,
    String version,
    boolean available,
    String targetSupport,
    String statusMessage,
    String setupGuidance
) {

    public ToolStatus {
        toolId = Objects.requireNonNull(toolId, "toolId must not be null");
        displayName = Objects.requireNonNull(displayName, "displayName must not be null");
        version = version == null ? "" : version.trim();
        targetSupport = targetSupport == null ? "" : targetSupport.trim();
        statusMessage = statusMessage == null ? "" : statusMessage.trim();
        setupGuidance = setupGuidance == null ? "" : setupGuidance.trim();
    }
}
