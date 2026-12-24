#pragma once

#include "cfg/cfg_result.h"
#include "diagnostics/diagnostic_engine.h"
#include "ir/ir_program.h"
#include "points_to/points_to_result.h"

namespace rkcc::alias {

// Performs sequential, reachability-aware straight-line Points-to Analysis over
// validated IRProgram and CFGBuildResult inputs without mutating them.
//
// Snapshot storage complexity for N reachable instructions, P tracked pointers,
// and maximum points-to set size K is O(N * P * K).
class PointsToAnalysis {
public:
    explicit PointsToAnalysis(DiagnosticEngine& diagnostics) noexcept;

    PointsToAnalysisResult analyze(const IRProgram& program,
                                   const CFGBuildResult& cfgResult);

private:
    DiagnosticEngine& diagnostics_;

    bool verifyStraightLineCfg(const ControlFlowGraph& cfg);
    bool analyzeFunction(const IRFunction& function,
                         const ControlFlowGraph& cfg,
                         FunctionPointsToResult& outFunction);
};

} // namespace rkcc::alias
