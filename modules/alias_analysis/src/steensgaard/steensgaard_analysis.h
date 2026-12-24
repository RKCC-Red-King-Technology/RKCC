#pragma once

#include "cfg/cfg_result.h"
#include "diagnostics/diagnostic_engine.h"
#include "ir/ir_program.h"
#include "points_to/points_to_result.h"
#include "steensgaard/steensgaard_result.h"

namespace rkcc::alias {

// Orchestrates reachability-aware constraint extraction, DisjointSet unification
// solving, sequential validity/lifetime evidence overlay, and invariant validation.
class SteensgaardAnalysis {
public:
    explicit SteensgaardAnalysis(DiagnosticEngine& diagnostics) noexcept;

    SteensgaardAnalysisResult analyze(const IRProgram& program,
                                      const CFGBuildResult& cfgResult);

private:
    DiagnosticEngine& diagnostics_;

    bool analyzeFunction(const IRFunction& function,
                         const ControlFlowGraph& cfg,
                         const FunctionPointsToResult& seqValidity,
                         FunctionSteensgaardResult& outFunction);
};

} // namespace rkcc::alias
