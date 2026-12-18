#pragma once

#include "andersen/constraint.h"
#include "diagnostics/diagnostic_engine.h"
#include "steensgaard/steensgaard_result.h"

#include <vector>

namespace rkcc::alias {

// Unification solver using DisjointSet over typed pointer target nodes and
// concrete non-pointer AbstractObject target nodes for Tier-1 int/int*.
class SteensgaardSolver {
public:
    SteensgaardSolver() noexcept = default;
    explicit SteensgaardSolver(DiagnosticEngine& diagnostics) noexcept;

    bool solve(const std::vector<PointerId>& seedPointers,
               const std::vector<MemoryLocationId>& seedObjects,
               const std::vector<InclusionConstraint>& constraints,
               const AbstractMemoryModel* memoryModel,
               SteensgaardSolvedState& outState) const;

private:
    DiagnosticEngine* diagnostics_ = nullptr;

    void reportError(const std::string& code,
                     const std::string& message,
                     SourceRange range = SourceRange{}) const;
};

} // namespace rkcc::alias
