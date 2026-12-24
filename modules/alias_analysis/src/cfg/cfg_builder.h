#pragma once

#include "cfg/cfg_result.h"
#include "diagnostics/diagnostic_engine.h"
#include "ir/ir_generator.h"
#include "ir/ir_program.h"

namespace rkcc::alias {

// Builds validated, deterministic function-level Control Flow Graphs directly
// from structured IRProgram representations.
class CFGBuilder {
public:
    explicit CFGBuilder(DiagnosticEngine& diagnostics) noexcept;

    CFGBuildResult build(const IRGenerationResult& irResult);
    CFGBuildResult build(const IRProgram& program);

private:
    DiagnosticEngine& diagnostics_;

    ControlFlowGraph buildFunctionCfg(const IRFunction& function);
    static void computeReachability(ControlFlowGraph& cfg);
};

} // namespace rkcc::alias
