#pragma once

#include "cfg/cfg_result.h"
#include "diagnostics/diagnostic_engine.h"
#include "ir/ir_program.h"
#include "points_to/points_to_result.h"

namespace rkcc::alias {

// Validates memory models, pointer identities, points-to sets, uncertainty
// invariants, program-point snapshots, and IR/CFG alignment.
class PointsToValidator {
public:
    explicit PointsToValidator(DiagnosticEngine& diagnostics) noexcept;

    bool validate(const PointsToAnalysisResult& result,
                  const IRProgram& program,
                  const CFGBuildResult& cfgResult);

    bool validateFunction(const FunctionPointsToResult& fnResult,
                          const IRFunction& function,
                          const ControlFlowGraph& cfg);

private:
    DiagnosticEngine& diagnostics_;

    bool validateMemoryModel(const AbstractMemoryModel& model,
                             const IRFunction& function);
    bool validateState(const PointsToState& state,
                       const AbstractMemoryModel& model,
                       const IRFunction& function);
    void reportError(const std::string& code,
                     const std::string& message,
                     SourceRange range = SourceRange{});
};

} // namespace rkcc::alias
