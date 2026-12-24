#pragma once

#include "ir/ir_types.h"
#include "source/source_location.h"

#include <cstddef>
#include <cstdint>
#include <vector>

namespace rkcc::alias {

using BasicBlockId = std::uint32_t;
inline constexpr BasicBlockId kInvalidBasicBlockId = 0;

enum class BasicBlockKind {
    Entry,
    Normal,
    Exit,
};

inline const char* toString(BasicBlockKind kind) noexcept {
    switch (kind) {
        case BasicBlockKind::Entry:
            return "Entry";
        case BasicBlockKind::Normal:
            return "Normal";
        case BasicBlockKind::Exit:
            return "Exit";
    }
    return "Unknown";
}

enum class CFGEdgeKind {
    EntryTransfer,
    Fallthrough,
    ReturnToExit,
};

inline const char* toString(CFGEdgeKind kind) noexcept {
    switch (kind) {
        case CFGEdgeKind::EntryTransfer:
            return "EntryTransfer";
        case CFGEdgeKind::Fallthrough:
            return "Fallthrough";
        case CFGEdgeKind::ReturnToExit:
            return "ReturnToExit";
    }
    return "Unknown";
}

struct CFGEdge {
    BasicBlockId from = kInvalidBasicBlockId;
    BasicBlockId to = kInvalidBasicBlockId;
    CFGEdgeKind kind = CFGEdgeKind::Fallthrough;

    bool operator==(const CFGEdge& other) const noexcept {
        return from == other.from && to == other.to && kind == other.kind;
    }

    bool operator!=(const CFGEdge& other) const noexcept {
        return !(*this == other);
    }
};

struct BasicBlock {
    BasicBlockId id = kInvalidBasicBlockId;
    BasicBlockKind kind = BasicBlockKind::Normal;
    std::vector<InstructionId> instructionIds;
    std::vector<ProgramPoint> programPoints;
    std::vector<BasicBlockId> predecessors;
    std::vector<BasicBlockId> successors;
    bool reachable = false;
    SourceRange range;

    bool isSynthetic() const noexcept {
        return kind == BasicBlockKind::Entry || kind == BasicBlockKind::Exit;
    }

    bool empty() const noexcept {
        return instructionIds.empty();
    }

    std::size_t instructionCount() const noexcept {
        return instructionIds.size();
    }
};

} // namespace rkcc::alias
