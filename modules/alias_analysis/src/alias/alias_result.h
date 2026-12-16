#pragma once

#include "alias/alias_kind.h"
#include "alias/alias_query.h"
#include "diagnostics/diagnostic.h"

#include <optional>
#include <string>
#include <vector>

namespace rkcc::alias {

struct InternalAliasQueryResult {
    AliasQueryStatus status = AliasQueryStatus::AnalysisUnavailable;
    std::optional<AliasKind> kind;
    AliasDecisionReason reason = AliasDecisionReason::UnavailableAnalysis;
    std::string explanation;
    std::string functionName;
    PointerId lhs;
    PointerId rhs;
    std::string lhsLabel;
    std::string rhsLabel;
    ProgramPointSelection selection = ProgramPointSelection::LastReachableState;
    InstructionId instructionId = kInvalidInstructionId;
    std::optional<ProgramPoint> programPoint;
    std::vector<Diagnostic> diagnostics;

    bool succeeded() const noexcept {
        return status == AliasQueryStatus::Success && kind.has_value();
    }
};

struct AliasPairEntry {
    PointerId lhs;
    PointerId rhs;
    std::string lhsName;
    std::string rhsName;
    InternalAliasQueryResult result;
};

struct AliasReport {
    std::string functionName;
    ProgramPointSelection selection = ProgramPointSelection::LastReachableState;
    InstructionId instructionId = kInvalidInstructionId;
    bool available = false;
    std::vector<AliasPairEntry> pairs;
};

} // namespace rkcc::alias
