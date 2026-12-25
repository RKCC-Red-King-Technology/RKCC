package rkcc.compiler.ir;

import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import rkcc.compiler.diagnostics.SourceLocation;

/**
 * Traceability and side-effect metadata attached to a {@link TacInstruction}.
 */
public record TacMetadata(
        Optional<SourceLocation> sourceLocation,
        String basicBlockId,
        boolean mayTrap,
        boolean synthetic,
        Map<String, String> attributes) {

    public TacMetadata {
        sourceLocation = Objects.requireNonNull(sourceLocation, "sourceLocation must not be null");
        if (basicBlockId == null || basicBlockId.isBlank()) {
            basicBlockId = "B0";
        }
        attributes = attributes == null ? Map.of() : Map.copyOf(attributes);
    }

    public static TacMetadata of(SourceLocation location, String blockId, boolean mayTrap) {
        return new TacMetadata(Optional.ofNullable(location), blockId, mayTrap, false, Map.of());
    }

    public static TacMetadata synthetic(SourceLocation location, String blockId, boolean mayTrap) {
        return new TacMetadata(Optional.ofNullable(location), blockId, mayTrap, true, Map.of());
    }

    public TacMetadata withBlockId(String newBlockId) {
        return new TacMetadata(sourceLocation, newBlockId, mayTrap, synthetic, attributes);
    }
}
