#include "alias/alias_validator.h"

#include "alias/alias_engine.h"

#include <unordered_set>

namespace rkcc::alias {

AliasValidator::AliasValidator(DiagnosticEngine& diagnostics) noexcept
    : diagnostics_(diagnostics) {}

bool AliasValidator::validateQueryResult(const InternalAliasQueryResult& result,
                                         const PointsToAnalysisResult* ptaResult) {
    bool valid = true;

    if (result.status == AliasQueryStatus::Success && !result.kind.has_value()) {
        reportError("AA-012", "Successful AliasQueryResult has empty AliasKind");
        valid = false;
    }
    if (result.status != AliasQueryStatus::Success && result.kind.has_value()) {
        reportError("AA-012",
                    "Failed or unavailable AliasQueryResult must not expose AliasKind");
        valid = false;
    }

    if (ptaResult == nullptr || !result.succeeded()) {
        return valid;
    }

    const FunctionPointsToResult* fnRes = ptaResult->findFunction(result.functionName);
    if (fnRes == nullptr) {
        reportError("AA-012",
                    "AliasQueryResult references missing function '" +
                        result.functionName + "'");
        return false;
    }

    const PointsToState* state = nullptr;
    if (result.selection == ProgramPointSelection::LastReachableState) {
        state = &fnRes->lastReachableState;
    } else {
        const ProgramPointState* snap = fnRes->findSnapshot(result.instructionId);
        if (snap == nullptr || !snap->reachable) {
            reportError("AA-012",
                        "Successful AliasQueryResult references invalid or unreachable instruction");
            return false;
        }
        state = (result.selection == ProgramPointSelection::BeforeInstruction)
                    ? &snap->before
                    : &snap->after;
    }

    if (!result.lhs.isValid() || !result.rhs.isValid()) {
        reportError("AA-012", "Successful AliasQueryResult has invalid PointerId");
        return false;
    }

    const PointerState lhsState = state->pointerStateOrUndeclared(result.lhs);
    const PointerState rhsState = state->pointerStateOrUndeclared(result.rhs);
    if (!lhsState.declared || !rhsState.declared) {
        reportError("AA-012",
                    "Successful AliasQueryResult references undeclared or inactive pointer");
        return false;
    }

    auto hasNonConcreteTarget = [&](const PointerState& s) -> bool {
        if (s.hasUncertainty()) {
            return true;
        }
        for (MemoryLocationId loc : s.locations.elements()) {
            const AbstractObject* obj = fnRes->memoryModel.findObject(loc);
            if (obj == nullptr || obj->isSummary || obj->isSentinel() ||
                state->hasExpiredLocation(loc)) {
                return true;
            }
        }
        return false;
    };

    if (*result.kind == AliasKind::MustAlias) {
        if (hasNonConcreteTarget(lhsState) || hasNonConcreteTarget(rhsState) ||
            !lhsState.locations.isSingleton() || !rhsState.locations.isSingleton() ||
            lhsState.locations.singletonLocation() != rhsState.locations.singletonLocation()) {
            reportError("AA-013", "MustAlias violated precise live singleton proof invariant");
            valid = false;
        }
    } else if (*result.kind == AliasKind::NoAlias) {
        if (hasNonConcreteTarget(lhsState) || hasNonConcreteTarget(rhsState) ||
            lhsState.locations.empty() || rhsState.locations.empty() ||
            lhsState.locations.intersects(rhsState.locations)) {
            reportError("AA-013", "NoAlias violated complete disjoint proof invariant");
            valid = false;
        }
    }

    AliasAnalysis checker;
    const InternalAliasQueryResult reversed = checker.query(
        *ptaResult,
        AliasQuery{result.functionName, result.rhs, result.lhs, result.selection, result.instructionId});
    if (!reversed.succeeded() || reversed.kind != result.kind) {
        reportError("AA-014", "Alias classification symmetry invariant violated");
        valid = false;
    }

    return valid;
}

bool AliasValidator::validatePairwiseReport(const AliasReport& report,
                                            const PointsToAnalysisResult& ptaResult) {
    if (!report.available) {
        return report.pairs.empty();
    }

    bool valid = true;
    for (std::size_t i = 0; i < report.pairs.size(); ++i) {
        const AliasPairEntry& entry = report.pairs[i];
        if (entry.lhs == entry.rhs) {
            reportError("AA-014", "Pairwise alias report contains self-pair");
            valid = false;
        }
        if (!validateQueryResult(entry.result, &ptaResult)) {
            valid = false;
        }
        for (std::size_t j = i + 1; j < report.pairs.size(); ++j) {
            const AliasPairEntry& other = report.pairs[j];
            const bool sameOrder = (entry.lhs == other.lhs && entry.rhs == other.rhs);
            const bool reversed = (entry.lhs == other.rhs && entry.rhs == other.lhs);
            if (sameOrder || reversed) {
                reportError("AA-014", "Pairwise alias report contains duplicate pointer pair");
                valid = false;
            }
        }
    }
    return valid;
}

void AliasValidator::reportError(const std::string& code, const std::string& message) {
    diagnostics_.reportError(code, CompilerPhase::Alias, message, SourceRange{});
}

} // namespace rkcc::alias
