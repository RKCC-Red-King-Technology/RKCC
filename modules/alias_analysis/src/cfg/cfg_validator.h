#pragma once

#include "cfg/control_flow_graph.h"
#include "diagnostics/diagnostic_engine.h"
#include "ir/ir_program.h"

namespace rkcc::alias {

// Verifies structural, adjacency, terminator, instruction-coverage, and
// reachability invariants of constructed ControlFlowGraphs.
class CFGValidator {
public:
    explicit CFGValidator(DiagnosticEngine& diagnostics) noexcept;

    bool validate(const ControlFlowGraph& cfg);
    bool validate(const ControlFlowGraph& cfg, const IRFunction& function);

private:
    DiagnosticEngine& diagnostics_;

    bool validateCommon(const ControlFlowGraph& cfg);
    void reportError(const std::string& code,
                     const std::string& message,
                     SourceRange range = SourceRange{});
};

} // namespace rkcc::alias
