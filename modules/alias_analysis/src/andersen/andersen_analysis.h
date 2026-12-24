#pragma once

#include "andersen/andersen_result.h"
#include "cfg/cfg_result.h"
#include "diagnostics/diagnostic_engine.h"
#include "ir/ir_program.h"
#include "points_to/points_to_result.h"

namespace rkcc::alias {

// Orchestrates reachability-aware constraint extraction, graph construction,
// monotone worklist fixed-point solving, sequential validity/lifetime evidence
// overlay, and invariant validation across an IRProgram + CFGBuildResult.
class AndersenAnalysis {
public:
    explicit AndersenAnalysis(DiagnosticEngine& diagnostics) noexcept;

    AndersenAnalysisResult analyze(const IRProgram& program,
                                   const CFGBuildResult& cfgResult);

private:
    DiagnosticEngine& diagnostics_;

    bool analyzeFunction(const IRFunction& function,
                         const ControlFlowGraph& cfg,
                         const FunctionPointsToResult& seqValidity,
                         FunctionAndersenResult& outFunction);
};

} // namespace rkcc::alias
