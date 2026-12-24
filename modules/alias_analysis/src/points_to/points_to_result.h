#pragma once

#include "cfg/basic_block.h"
#include "memory/abstract_memory_model.h"
#include "points_to/points_to_state.h"

#include <string>
#include <vector>

namespace rkcc::alias {

// Before/after abstract points-to snapshots for one IR instruction boundary.
// Reachable == false marks unreachable CFG instructions that were never executed.
struct ProgramPointState {
    InstructionId instructionId = kInvalidInstructionId;
    ProgramPoint programPoint = 0;
    BasicBlockId blockId = kInvalidBasicBlockId;
    bool reachable = false;
    PointsToState before;
    PointsToState after;
};

struct FunctionPointsToResult {
    std::string functionName;
    AbstractMemoryModel memoryModel;
    std::vector<ProgramPointState> snapshots;
    // State immediately after the last reachable instruction (before function exit cleanup).
    PointsToState lastReachableState;
    // State at synthetic CFG Exit after remaining lexical scopes exit.
    PointsToState exitState;

    const ProgramPointState* findSnapshot(InstructionId instId) const noexcept {
        for (const ProgramPointState& snap : snapshots) {
            if (snap.instructionId == instId) {
                return &snap;
            }
        }
        return nullptr;
    }

    const ProgramPointState* findSnapshotByPoint(ProgramPoint pt) const noexcept {
        if (pt >= snapshots.size()) {
            return nullptr;
        }
        return &snapshots[pt];
    }

    const PointerState* findPointerStateBefore(InstructionId instId, PointerId ptr) const noexcept {
        const ProgramPointState* snap = findSnapshot(instId);
        if (snap == nullptr || !snap->reachable) {
            return nullptr;
        }
        return snap->before.findPointerState(ptr);
    }

    const PointerState* findPointerStateAfter(InstructionId instId, PointerId ptr) const noexcept {
        const ProgramPointState* snap = findSnapshot(instId);
        if (snap == nullptr || !snap->reachable) {
            return nullptr;
        }
        return snap->after.findPointerState(ptr);
    }

    const PointerState* findPointerStateBefore(InstructionId instId, SymbolId symId) const noexcept {
        return findPointerStateBefore(instId, PointerId::fromSymbol(symId));
    }

    const PointerState* findPointerStateAfter(InstructionId instId, SymbolId symId) const noexcept {
        return findPointerStateAfter(instId, PointerId::fromSymbol(symId));
    }
};

struct PointsToAnalysisResult {
    bool ok = false;
    std::vector<FunctionPointsToResult> functions;

    bool success() const noexcept { return ok; }

    const FunctionPointsToResult* findFunction(const std::string& name) const noexcept {
        for (const FunctionPointsToResult& fn : functions) {
            if (fn.functionName == name) {
                return &fn;
            }
        }
        return nullptr;
    }

    const FunctionPointsToResult* mainFunction() const noexcept {
        return findFunction("main");
    }

    MemoryLocationId findMemoryLocation(SymbolId symId) const noexcept {
        if (const FunctionPointsToResult* mainFn = mainFunction()) {
            const MemoryLocationId loc = mainFn->memoryModel.findLocationBySymbol(symId);
            if (loc != kInvalidMemoryLocationId) {
                return loc;
            }
        }
        for (const FunctionPointsToResult& fn : functions) {
            const MemoryLocationId loc = fn.memoryModel.findLocationBySymbol(symId);
            if (loc != kInvalidMemoryLocationId) {
                return loc;
            }
        }
        return kInvalidMemoryLocationId;
    }

    const PointerState* findPointerStateBefore(InstructionId instId, SymbolId symId) const noexcept {
        const FunctionPointsToResult* mainFn = mainFunction();
        return mainFn != nullptr ? mainFn->findPointerStateBefore(instId, symId) : nullptr;
    }

    const PointerState* findPointerStateAfter(InstructionId instId, SymbolId symId) const noexcept {
        const FunctionPointsToResult* mainFn = mainFunction();
        return mainFn != nullptr ? mainFn->findPointerStateAfter(instId, symId) : nullptr;
    }
};

} // namespace rkcc::alias
