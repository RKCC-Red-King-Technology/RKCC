#pragma once

#include "andersen/constraint.h"
#include "andersen/constraint_graph.h"
#include "memory/abstract_memory_model.h"
#include "points_to/points_to_state.h"

#include <cstddef>
#include <map>
#include <string>
#include <vector>

namespace rkcc::alias {

struct AndersenSolverStats {
    std::size_t pointerNodes = 0;
    std::size_t memoryObjects = 0;
    std::size_t addressOfConstraints = 0;
    std::size_t copyConstraints = 0;
    std::size_t uniqueEdges = 0;
    std::size_t discoveredFacts = 0;
    std::size_t worklistPops = 0;
    std::size_t successfulPropagations = 0;
    std::size_t duplicatePropagations = 0;
};

struct AndersenSolvedState {
    std::map<PointerId, PointsToSet> pointsToSets;
    AndersenSolverStats stats;
};

struct FunctionAndersenResult {
    std::string functionName;
    AbstractMemoryModel memoryModel;
    std::vector<InclusionConstraint> constraints;
    ConstraintGraph constraintGraph;
    // Flow-insensitive function-wide solved points-to state combining Andersen
    // target sets with conservative lifetime/initialization uncertainty flags.
    PointsToState functionWideState;
    // Records whether each pointer had full definite initialization/lifetime
    // evidence on reachable paths (required to distinguish definite singletons
    // from uncertain flow-insensitive matches).
    std::map<PointerId, bool> pointerHasDefiniteValidity;
    std::map<PointerId, bool> pointerActiveAtExit;
    AndersenSolverStats stats;

    const PointerState* findPointerState(PointerId ptr) const noexcept {
        return functionWideState.findPointerState(ptr);
    }

    const PointerState* findPointerState(SymbolId symId) const noexcept {
        return functionWideState.findPointerState(PointerId::fromSymbol(symId));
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

struct AndersenAnalysisResult {
    bool ok = false;
    std::vector<FunctionAndersenResult> functions;
    AndersenSolverStats totalStats;

    bool success() const noexcept { return ok; }

    const FunctionAndersenResult* findFunction(const std::string& name) const noexcept {
        for (const FunctionAndersenResult& fn : functions) {
            if (fn.functionName == name) {
                return &fn;
            }
        }
        return nullptr;
    }

    const FunctionAndersenResult* mainFunction() const noexcept {
        return findFunction("main");
    }
};

} // namespace rkcc::alias
