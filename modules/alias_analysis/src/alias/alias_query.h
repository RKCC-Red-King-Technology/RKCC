#pragma once

#include "alias_analysis.h"
#include "ir/ir_types.h"
#include "points_to/points_to_state.h"

#include <string>

namespace rkcc::alias {

struct AliasQuery {
    std::string functionName = "main";
    PointerId lhs;
    PointerId rhs;
    ProgramPointSelection selection = ProgramPointSelection::LastReachableState;
    InstructionId instructionId = kInvalidInstructionId;
};

} // namespace rkcc::alias
