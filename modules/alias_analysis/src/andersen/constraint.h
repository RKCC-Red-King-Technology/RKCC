#pragma once

#include "ir/ir_types.h"
#include "memory/memory_location.h"
#include "points_to/points_to_state.h"
#include "source/source_location.h"

#include <string>

namespace rkcc::alias {

enum class ConstraintKind {
    AddressOf, // {targetLocation} <= PointsTo(destination)
    Copy,      // PointsTo(sourcePointer) <= PointsTo(destination)
};

inline const char* toString(ConstraintKind kind) noexcept {
    switch (kind) {
        case ConstraintKind::AddressOf:
            return "AddressOf";
        case ConstraintKind::Copy:
            return "Copy";
    }
    return "AddressOf";
}

// Inclusion constraint extracted from a reachable IR pointer operation.
struct InclusionConstraint {
    ConstraintKind kind = ConstraintKind::AddressOf;
    PointerId destination;
    PointerId sourcePointer;
    MemoryLocationId targetLocation = kInvalidMemoryLocationId;
    std::string functionName;
    InstructionId instructionId = kInvalidInstructionId;
    ProgramPoint programPoint = 0;
    SourceRange range;

    static InclusionConstraint makeAddressOf(PointerId destination,
                                             MemoryLocationId targetLocation,
                                             std::string functionName,
                                             InstructionId instructionId,
                                             ProgramPoint programPoint,
                                             SourceRange range = SourceRange{}) {
        InclusionConstraint c;
        c.kind = ConstraintKind::AddressOf;
        c.destination = destination;
        c.targetLocation = targetLocation;
        c.functionName = std::move(functionName);
        c.instructionId = instructionId;
        c.programPoint = programPoint;
        c.range = std::move(range);
        return c;
    }

    static InclusionConstraint makeCopy(PointerId destination,
                                        PointerId sourcePointer,
                                        std::string functionName,
                                        InstructionId instructionId,
                                        ProgramPoint programPoint,
                                        SourceRange range = SourceRange{}) {
        InclusionConstraint c;
        c.kind = ConstraintKind::Copy;
        c.destination = destination;
        c.sourcePointer = sourcePointer;
        c.functionName = std::move(functionName);
        c.instructionId = instructionId;
        c.programPoint = programPoint;
        c.range = std::move(range);
        return c;
    }

    bool operator==(const InclusionConstraint& other) const noexcept {
        return kind == other.kind &&
               destination == other.destination &&
               sourcePointer == other.sourcePointer &&
               targetLocation == other.targetLocation &&
               functionName == other.functionName &&
               instructionId == other.instructionId &&
               programPoint == other.programPoint;
    }

    bool operator!=(const InclusionConstraint& other) const noexcept {
        return !(*this == other);
    }
};

} // namespace rkcc::alias
