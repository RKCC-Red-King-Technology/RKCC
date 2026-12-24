#pragma once

#include "andersen/constraint.h"
#include "memory/abstract_memory_model.h"
#include "points_to/points_to_state.h"

#include <cstddef>
#include <cstdint>
#include <map>
#include <string>
#include <vector>

namespace rkcc::alias {

struct SteensgaardSolverStats {
    std::size_t pointerTargetNodes = 0;
    std::size_t concreteObjectNodes = 0;
    std::size_t totalDsuNodes = 0;
    std::size_t addressOfConstraints = 0;
    std::size_t copyConstraints = 0;
    std::size_t unionAttempts = 0;
    std::size_t successfulUnions = 0;
    std::size_t redundantUnions = 0;
    std::size_t findOperations = 0;
    std::size_t equivalenceClassCount = 0;
    std::size_t maxClassSize = 0;
    std::size_t discoveredFacts = 0;
};

struct EquivalenceClassInfo {
    std::uint32_t classId = 0;
    std::vector<PointerId> pointers;
    std::vector<MemoryLocationId> concreteTargets;
};

struct SteensgaardSolvedState {
    std::vector<EquivalenceClassInfo> equivalenceClasses;
    std::map<PointerId, std::uint32_t> pointerToClassId;
    std::map<PointerId, PointsToSet> expandedPointsToSets;
    SteensgaardSolverStats stats;
};

struct FunctionSteensgaardResult {
    std::string functionName;
    AbstractMemoryModel memoryModel;
    std::vector<InclusionConstraint> constraints;
    std::vector<EquivalenceClassInfo> equivalenceClasses;
    std::map<PointerId, std::uint32_t> pointerToClassId;
    PointsToState functionWideState;
    std::map<PointerId, bool> pointerHasDefiniteValidity;
    std::map<PointerId, bool> pointerActiveAtExit;
    SteensgaardSolverStats stats;

    const PointerState* findPointerState(PointerId ptr) const noexcept {
        return functionWideState.findPointerState(ptr);
    }

    const PointerState* findPointerState(SymbolId symId) const noexcept {
        return functionWideState.findPointerState(PointerId::fromSymbol(symId));
    }

    std::uint32_t findEquivalenceClassId(PointerId ptr) const noexcept {
        const auto it = pointerToClassId.find(ptr);
        return it != pointerToClassId.end() ? it->second : 0;
    }

    bool hasDefiniteValidity(PointerId ptr) const noexcept {
        const auto it = pointerHasDefiniteValidity.find(ptr);
        return it != pointerHasDefiniteValidity.end() && it->second;
    }

    bool isActiveAtExit(PointerId ptr) const noexcept {
        const auto it = pointerActiveAtExit.find(ptr);
        return it != pointerActiveAtExit.end() && it->second;
    }
};

struct SteensgaardAnalysisResult {
    bool ok = false;
    std::vector<FunctionSteensgaardResult> functions;
    SteensgaardSolverStats totalStats;

    bool success() const noexcept { return ok; }

    const FunctionSteensgaardResult* findFunction(const std::string& name) const noexcept {
        for (const FunctionSteensgaardResult& fn : functions) {
            if (fn.functionName == name) {
                return &fn;
            }
        }
        return nullptr;
    }

    const FunctionSteensgaardResult* mainFunction() const noexcept {
        return findFunction("main");
    }
};

} // namespace rkcc::alias
