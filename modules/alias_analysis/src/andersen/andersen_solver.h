#pragma once

#include "andersen/andersen_result.h"
#include "diagnostics/diagnostic_engine.h"

#include <vector>

namespace rkcc::alias {

// Worklist-based monotone fixed-point solver computing the least fixed point
// of extracted AddressOf and Copy inclusion constraints over finite domains.
class AndersenSolver {
public:
    AndersenSolver() noexcept = default;
    explicit AndersenSolver(DiagnosticEngine& diagnostics) noexcept;

    bool solve(const ConstraintGraph& graph,
               const std::vector<InclusionConstraint>& constraints,
               const AbstractMemoryModel* memoryModel,
               AndersenSolvedState& outState) const;

private:
    DiagnosticEngine* diagnostics_ = nullptr;

    void reportError(const std::string& code,
                     const std::string& message,
                     SourceRange range = SourceRange{}) const;
};

} // namespace rkcc::alias
