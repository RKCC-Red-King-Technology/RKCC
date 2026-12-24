#pragma once

#include "andersen/constraint.h"
#include "cfg/control_flow_graph.h"
#include "diagnostics/diagnostic_engine.h"
#include "ir/ir_program.h"
#include "memory/abstract_memory_model.h"

#include <vector>

namespace rkcc::alias {

struct ExtractedConstraints {
    std::vector<PointerId> pointerNodes;
    std::vector<InclusionConstraint> constraints;
    std::size_t addressOfCount = 0;
    std::size_t copyCount = 0;
};

// Extracts inclusion constraints directly from reachable instructions of a
// validated IRFunction and ControlFlowGraph without reading textual TAC.
class ConstraintBuilder {
public:
    explicit ConstraintBuilder(DiagnosticEngine& diagnostics) noexcept;

    bool buildForFunction(const IRFunction& function,
                          const ControlFlowGraph& cfg,
                          const AbstractMemoryModel& memoryModel,
                          ExtractedConstraints& outConstraints);

private:
    DiagnosticEngine& diagnostics_;

    void reportError(const std::string& code,
                     const std::string& message,
                     SourceRange range = SourceRange{});
};

} // namespace rkcc::alias
