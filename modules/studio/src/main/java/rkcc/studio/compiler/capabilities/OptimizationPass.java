package rkcc.studio.compiler.capabilities;

import java.util.Objects;

/**
 * Descriptor for an individual compiler optimization pass exposed by a backend.
 */
public record OptimizationPass(
    String id,
    String displayName,
    String description,
    String cliFlag,
    boolean enabledByDefault
) {

    public OptimizationPass {
        id = Objects.requireNonNull(id, "id must not be null").trim();
        displayName = (displayName == null || displayName.isBlank()) ? id : displayName.trim();
        description = description == null ? "" : description.trim();
        cliFlag = cliFlag == null ? "" : cliFlag.trim();
    }
}
