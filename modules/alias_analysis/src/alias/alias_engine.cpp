#include "alias/alias_engine.h"

#include <functional>
#include <optional>
#include <string>
#include <utility>
#include <vector>

namespace rkcc::alias {

namespace {

std::string formatPointerDisplayLabel(PointerId ptr, const AbstractMemoryModel& model) {
    if (!ptr.isValid()) {
        return "<invalid>";
    }
    if (ptr.isTemporary()) {
        return "t" + std::to_string(ptr.rawId);
    }
    const AbstractObject* obj = model.findObjectBySymbol(ptr.rawId);
    if (obj == nullptr) {
        return "sym#" + std::to_string(ptr.rawId);
    }
    std::size_t duplicateCount = 0;
    for (const AbstractObject& other : model.objects()) {
        if (other.name == obj->name) {
            ++duplicateCount;
        }
    }
    if (duplicateCount > 1) {
        return obj->name + " (SymbolId=" + std::to_string(ptr.rawId) + ")";
    }
    return obj->name;
}

bool resolveStateForQuery(const FunctionPointsToResult& fnResult,
                          ProgramPointSelection selection,
                          InstructionId instructionId,
                          const PointsToState*& outState,
                          std::optional<ProgramPoint>& outProgramPoint,
                          AliasQueryStatus& outErrorStatus,
                          AliasDecisionReason& outErrorReason,
                          std::string& outErrorMsg) {
    outState = nullptr;
    outProgramPoint = std::nullopt;

    if (selection == ProgramPointSelection::LastReachableState) {
        outState = &fnResult.lastReachableState;
        return true;
    }

    if (instructionId == kInvalidInstructionId) {
        outErrorStatus = AliasQueryStatus::InvalidProgramPoint;
        outErrorReason = AliasDecisionReason::InvalidQueryInput;
        outErrorMsg = "Program-point query requires a valid InstructionId";
        return false;
    }

    const ProgramPointState* snap = fnResult.findSnapshot(instructionId);
    if (snap == nullptr) {
        outErrorStatus = AliasQueryStatus::InvalidProgramPoint;
        outErrorReason = AliasDecisionReason::InvalidQueryInput;
        outErrorMsg = "No instruction snapshot exists for InstructionId #" +
                      std::to_string(instructionId);
        return false;
    }

    outProgramPoint = snap->programPoint;
    if (!snap->reachable) {
        outErrorStatus = AliasQueryStatus::UnreachableProgramPoint;
        outErrorReason = AliasDecisionReason::UnreachablePoint;
        outErrorMsg = "Instruction #" + std::to_string(instructionId) +
                      " lies in an unreachable CFG block";
        return false;
    }

    outState = (selection == ProgramPointSelection::BeforeInstruction)
                   ? &snap->before
                   : &snap->after;
    return true;
}

struct TargetInspection {
    bool valid = true;
    bool hasUnknown = false;
    bool hasNull = false;
    bool hasExpired = false;
    bool hasSummary = false;
    std::string errorMessage;
};

TargetInspection inspectTargets(const PointerState& state,
                                const AbstractMemoryModel& model,
                                const PointsToState& contextState) {
    TargetInspection out;
    for (MemoryLocationId loc : state.locations.elements()) {
        const AbstractObject* obj = model.findObject(loc);
        if (obj == nullptr) {
            out.valid = false;
            out.errorMessage =
                "PointsToSet references nonexistent MemoryLocationId L" + std::to_string(loc);
            return out;
        }
        if (obj->kind == ObjectKind::Unknown) {
            out.hasUnknown = true;
        } else if (obj->kind == ObjectKind::Null) {
            out.hasNull = true;
        } else if (!obj->type.isInt()) {
            out.valid = false;
            out.errorMessage =
                "Tier-1 int* points to non-int object L" + std::to_string(loc);
            return out;
        }
        if (obj->isSummary) {
            out.hasSummary = true;
        }
        if (contextState.hasExpiredLocation(loc)) {
            out.hasExpired = true;
        }
    }
    return out;
}

} // namespace

AliasAnalysis::AliasAnalysis(DiagnosticEngine& diagnostics) noexcept
    : diagnostics_(&diagnostics) {}

InternalAliasQueryResult AliasAnalysis::classifyPair(const PointerState& lhsState,
                                                     const PointerState& rhsState,
                                                     const AbstractMemoryModel& model,
                                                     const PointsToState& contextState) const {
    InternalAliasQueryResult res;

    if (!lhsState.declared || !rhsState.declared) {
        res.status = AliasQueryStatus::InactivePointer;
        res.reason = AliasDecisionReason::MissingOrInactivePointer;
        res.explanation = "Queried pointer is undeclared or out of scope at this program point.";
        emitQueryDiagnostic(res.diagnostics,
                            "AA-006",
                            DiagnosticSeverity::Error,
                            res.explanation);
        return res;
    }

    const TargetInspection lhsInspect = inspectTargets(lhsState, model, contextState);
    const TargetInspection rhsInspect = inspectTargets(rhsState, model, contextState);
    if (!lhsInspect.valid || !rhsInspect.valid) {
        res.status = AliasQueryStatus::InvalidPointer;
        res.reason = AliasDecisionReason::InvalidQueryInput;
        res.explanation = !lhsInspect.valid ? lhsInspect.errorMessage : rhsInspect.errorMessage;
        emitQueryDiagnostic(res.diagnostics,
                            "AA-004",
                            DiagnosticSeverity::Error,
                            res.explanation);
        return res;
    }

    // Uncertainty flags and sentinel targets always prevent MustAlias and NoAlias.
    if (lhsState.mayBeUnknown || rhsState.mayBeUnknown ||
        lhsInspect.hasUnknown || rhsInspect.hasUnknown) {
        res.status = AliasQueryStatus::Success;
        res.kind = AliasKind::MayAlias;
        res.reason = AliasDecisionReason::UnknownTarget;
        res.explanation = "At least one pointer may reference an unknown memory target.";
        emitQueryDiagnostic(res.diagnostics,
                            "AA-007",
                            DiagnosticSeverity::Note,
                            res.explanation);
        return res;
    }

    if (lhsState.mayBeUninitialized || rhsState.mayBeUninitialized) {
        res.status = AliasQueryStatus::Success;
        res.kind = AliasKind::MayAlias;
        res.reason = AliasDecisionReason::UninitializedPointer;
        res.explanation =
            "At least one pointer may be uninitialized; runtime target is indeterminate.";
        emitQueryDiagnostic(res.diagnostics,
                            "AA-008",
                            DiagnosticSeverity::Warning,
                            res.explanation);
        return res;
    }

    if (lhsState.mayBeNull || rhsState.mayBeNull ||
        lhsInspect.hasNull || rhsInspect.hasNull) {
        res.status = AliasQueryStatus::Success;
        res.kind = AliasKind::MayAlias;
        res.reason = AliasDecisionReason::ReservedNullTarget;
        res.explanation = "At least one pointer carries conservative null-target uncertainty.";
        return res;
    }

    if (lhsState.mayPointToExpired || rhsState.mayPointToExpired ||
        lhsInspect.hasExpired || rhsInspect.hasExpired) {
        res.status = AliasQueryStatus::Success;
        res.kind = AliasKind::MayAlias;
        res.reason = AliasDecisionReason::ExpiredTarget;
        res.explanation =
            "At least one pointer targets an expired local object after scope exit.";
        emitQueryDiagnostic(res.diagnostics,
                            "AA-009",
                            DiagnosticSeverity::Warning,
                            res.explanation);
        return res;
    }

    if (lhsState.locations.empty() || rhsState.locations.empty()) {
        res.status = AliasQueryStatus::Success;
        res.kind = AliasKind::MayAlias;
        res.reason = AliasDecisionReason::EmptyKnownSet;
        res.explanation =
            "An empty points-to set does not establish disjointness; classified conservatively as MayAlias.";
        return res;
    }

    if (lhsInspect.hasSummary || rhsInspect.hasSummary) {
        res.status = AliasQueryStatus::Success;
        res.kind = AliasKind::MayAlias;
        res.reason = AliasDecisionReason::SummaryTarget;
        res.explanation =
            "Summary abstract objects can represent multiple runtime instances; classified conservatively as MayAlias.";
        return res;
    }

    if (lhsState.locations.isSingleton() && rhsState.locations.isSingleton() &&
        lhsState.locations.singletonLocation() == rhsState.locations.singletonLocation()) {
        const MemoryLocationId locId = lhsState.locations.singletonLocation();
        const AbstractObject* obj = model.findObject(locId);
        res.status = AliasQueryStatus::Success;
        res.kind = AliasKind::MustAlias;
        res.reason = AliasDecisionReason::SameKnownSingleton;
        res.explanation = "Both pointers reference the same known live non-summary object L" +
                          std::to_string(locId) +
                          (obj != nullptr ? " (" + obj->name + ")." : ".");
        return res;
    }

    if (!lhsState.locations.intersects(rhsState.locations)) {
        res.status = AliasQueryStatus::Success;
        res.kind = AliasKind::NoAlias;
        res.reason = AliasDecisionReason::DisjointKnownSets;
        res.explanation = "Both pointers have known, live, precise, and disjoint target sets.";
        return res;
    }

    res.status = AliasQueryStatus::Success;
    res.kind = AliasKind::MayAlias;
    if (lhsState.locations == rhsState.locations) {
        res.reason = AliasDecisionReason::IdenticalMultiTargetSets;
        res.explanation =
            "Equal non-singleton points-to sets do not prove runtime pointer equality.";
    } else {
        res.reason = AliasDecisionReason::OverlappingTargetSets;
        res.explanation = "Points-to target sets have a non-empty intersection.";
    }
    return res;
}

InternalAliasQueryResult AliasAnalysis::query(const PointsToAnalysisResult& ptaResult,
                                              const AliasQuery& q) const {
    InternalAliasQueryResult res;
    res.functionName = q.functionName;
    res.lhs = q.lhs;
    res.rhs = q.rhs;
    res.selection = q.selection;
    res.instructionId = q.instructionId;

    if (!ptaResult.success()) {
        res.status = AliasQueryStatus::AnalysisUnavailable;
        res.reason = AliasDecisionReason::UnavailableAnalysis;
        res.explanation = "Points-to analysis result is unavailable or failed validation.";
        emitQueryDiagnostic(res.diagnostics,
                            "AA-001",
                            DiagnosticSeverity::Error,
                            res.explanation);
        return res;
    }

    const FunctionPointsToResult* fnRes = ptaResult.findFunction(q.functionName);
    if (fnRes == nullptr) {
        res.status = AliasQueryStatus::UnknownFunction;
        res.reason = AliasDecisionReason::InvalidQueryInput;
        res.explanation = "Function '" + q.functionName + "' was not found in points-to results.";
        emitQueryDiagnostic(res.diagnostics,
                            "AA-002",
                            DiagnosticSeverity::Error,
                            res.explanation);
        return res;
    }

    res.lhsLabel = formatPointerDisplayLabel(q.lhs, fnRes->memoryModel);
    res.rhsLabel = formatPointerDisplayLabel(q.rhs, fnRes->memoryModel);

    if (!q.lhs.isValid() || !q.rhs.isValid()) {
        res.status = AliasQueryStatus::InvalidPointer;
        res.reason = AliasDecisionReason::InvalidQueryInput;
        res.explanation = "Alias query contains an invalid PointerId (0).";
        emitQueryDiagnostic(res.diagnostics,
                            "AA-003",
                            DiagnosticSeverity::Error,
                            res.explanation);
        return res;
    }

    auto validateSymbolIsPointer = [&](PointerId ptr, const char* side) -> bool {
        if (!ptr.isSymbol()) {
            return true;
        }
        const AbstractObject* obj = fnRes->memoryModel.findObjectBySymbol(ptr.rawId);
        if (obj == nullptr) {
            res.status = AliasQueryStatus::InvalidPointer;
            res.reason = AliasDecisionReason::InvalidQueryInput;
            res.explanation = std::string(side) + " SymbolId " + std::to_string(ptr.rawId) +
                              " does not exist in function '" + q.functionName + "'.";
            emitQueryDiagnostic(res.diagnostics, "AA-003", DiagnosticSeverity::Error, res.explanation);
            return false;
        }
        if (!obj->type.isPointer()) {
            res.status = AliasQueryStatus::InvalidPointer;
            res.reason = AliasDecisionReason::InvalidQueryInput;
            res.explanation = "Scalar variable '" + obj->name + "' is not a pointer operand.";
            emitQueryDiagnostic(res.diagnostics,
                                "AA-003",
                                DiagnosticSeverity::Error,
                                res.explanation,
                                obj->declarationRange);
            return false;
        }
        return true;
    };

    if (!validateSymbolIsPointer(q.lhs, "Left") ||
        !validateSymbolIsPointer(q.rhs, "Right")) {
        return res;
    }

    const PointsToState* state = nullptr;
    std::optional<ProgramPoint> pp;
    AliasQueryStatus stateErr = AliasQueryStatus::InvalidProgramPoint;
    AliasDecisionReason stateReason = AliasDecisionReason::InvalidQueryInput;
    std::string stateMsg;
    if (!resolveStateForQuery(*fnRes, q.selection, q.instructionId, state, pp, stateErr, stateReason, stateMsg)) {
        res.status = stateErr;
        res.reason = stateReason;
        res.explanation = std::move(stateMsg);
        res.programPoint = pp;
        emitQueryDiagnostic(res.diagnostics,
                            stateErr == AliasQueryStatus::UnreachableProgramPoint ? "AA-010" : "AA-011",
                            DiagnosticSeverity::Error,
                            res.explanation);
        return res;
    }
    res.programPoint = pp;

    const PointerState lhsState = state->pointerStateOrUndeclared(q.lhs);
    const PointerState rhsState = state->pointerStateOrUndeclared(q.rhs);

    InternalAliasQueryResult classified = classifyPair(lhsState, rhsState, fnRes->memoryModel, *state);
    classified.functionName = res.functionName;
    classified.lhs = res.lhs;
    classified.rhs = res.rhs;
    classified.lhsLabel = res.lhsLabel;
    classified.rhsLabel = res.rhsLabel;
    classified.selection = res.selection;
    classified.instructionId = res.instructionId;
    classified.programPoint = res.programPoint;
    return classified;
}

InternalAliasQueryResult AliasAnalysis::queryByName(const PointsToAnalysisResult& ptaResult,
                                                    std::string_view lhsName,
                                                    std::string_view rhsName,
                                                    const std::string& functionName,
                                                    ProgramPointSelection selection,
                                                    InstructionId instructionId) const {
    InternalAliasQueryResult res;
    res.functionName = functionName;
    res.lhsLabel = std::string(lhsName);
    res.rhsLabel = std::string(rhsName);
    res.selection = selection;
    res.instructionId = instructionId;

    if (!ptaResult.success()) {
        res.status = AliasQueryStatus::AnalysisUnavailable;
        res.reason = AliasDecisionReason::UnavailableAnalysis;
        res.explanation = "Points-to analysis result is unavailable or failed validation.";
        emitQueryDiagnostic(res.diagnostics, "AA-001", DiagnosticSeverity::Error, res.explanation);
        return res;
    }

    const FunctionPointsToResult* fnRes = ptaResult.findFunction(functionName);
    if (fnRes == nullptr) {
        res.status = AliasQueryStatus::UnknownFunction;
        res.reason = AliasDecisionReason::InvalidQueryInput;
        res.explanation = "Function '" + functionName + "' was not found in points-to results.";
        emitQueryDiagnostic(res.diagnostics, "AA-002", DiagnosticSeverity::Error, res.explanation);
        return res;
    }

    const PointsToState* state = nullptr;
    std::optional<ProgramPoint> pp;
    AliasQueryStatus stateErr = AliasQueryStatus::InvalidProgramPoint;
    AliasDecisionReason stateReason = AliasDecisionReason::InvalidQueryInput;
    std::string stateMsg;
    if (!resolveStateForQuery(*fnRes, selection, instructionId, state, pp, stateErr, stateReason, stateMsg)) {
        res.status = stateErr;
        res.reason = stateReason;
        res.explanation = std::move(stateMsg);
        res.programPoint = pp;
        emitQueryDiagnostic(res.diagnostics,
                            stateErr == AliasQueryStatus::UnreachableProgramPoint ? "AA-010" : "AA-011",
                            DiagnosticSeverity::Error,
                            res.explanation);
        return res;
    }
    res.programPoint = pp;

    auto resolveName = [&](std::string_view name, PointerId& outPtr) -> bool {
        if (name.empty()) {
            res.status = AliasQueryStatus::InvalidPointer;
            res.reason = AliasDecisionReason::InvalidQueryInput;
            res.explanation = "Pointer name cannot be empty.";
            emitQueryDiagnostic(res.diagnostics, "AA-003", DiagnosticSeverity::Error, res.explanation);
            return false;
        }

        std::vector<PointerId> activeMatches;
        for (const auto& [ptrId, ptrState] : state->pointerStates()) {
            (void)ptrState;
            if (!ptrId.isSymbol()) {
                continue;
            }
            const AbstractObject* obj = fnRes->memoryModel.findObjectBySymbol(ptrId.rawId);
            if (obj != nullptr && obj->name == name) {
                activeMatches.push_back(ptrId);
            }
        }

        if (activeMatches.size() == 1) {
            outPtr = activeMatches.front();
            return true;
        }
        if (activeMatches.size() > 1) {
            res.status = AliasQueryStatus::AmbiguousSymbol;
            res.reason = AliasDecisionReason::AmbiguousPointerName;
            res.explanation = "Pointer name '" + std::string(name) +
                              "' resolves ambiguously across multiple active declarations.";
            emitQueryDiagnostic(res.diagnostics, "AA-005", DiagnosticSeverity::Error, res.explanation);
            return false;
        }

        // Not active at this program point: distinguish scalar vs shadowed vs inactive vs unknown.
        std::size_t pointerMatchesInModel = 0;
        std::size_t scalarMatchesInModel = 0;
        for (const AbstractObject& obj : fnRes->memoryModel.objects()) {
            if (obj.name == name) {
                if (obj.type.isPointer()) {
                    ++pointerMatchesInModel;
                } else {
                    ++scalarMatchesInModel;
                }
            }
        }

        if (pointerMatchesInModel > 1) {
            res.status = AliasQueryStatus::AmbiguousSymbol;
            res.reason = AliasDecisionReason::AmbiguousPointerName;
            res.explanation = "Pointer name '" + std::string(name) +
                              "' has multiple shadowed declarations and none are active here.";
            emitQueryDiagnostic(res.diagnostics, "AA-005", DiagnosticSeverity::Error, res.explanation);
            return false;
        }
        if (pointerMatchesInModel == 1) {
            res.status = AliasQueryStatus::InactivePointer;
            res.reason = AliasDecisionReason::MissingOrInactivePointer;
            res.explanation = "Pointer '" + std::string(name) +
                              "' is not active or declared at the selected program point.";
            emitQueryDiagnostic(res.diagnostics, "AA-006", DiagnosticSeverity::Error, res.explanation);
            return false;
        }
        if (scalarMatchesInModel > 0) {
            res.status = AliasQueryStatus::InvalidPointer;
            res.reason = AliasDecisionReason::InvalidQueryInput;
            res.explanation = "Variable '" + std::string(name) + "' is a scalar integer, not a pointer.";
            emitQueryDiagnostic(res.diagnostics, "AA-003", DiagnosticSeverity::Error, res.explanation);
            return false;
        }

        res.status = AliasQueryStatus::InvalidPointer;
        res.reason = AliasDecisionReason::InvalidQueryInput;
        res.explanation = "Unknown pointer name '" + std::string(name) + "'.";
        emitQueryDiagnostic(res.diagnostics, "AA-003", DiagnosticSeverity::Error, res.explanation);
        return false;
    };

    PointerId lhsPtr;
    PointerId rhsPtr;
    if (!resolveName(lhsName, lhsPtr) || !resolveName(rhsName, rhsPtr)) {
        return res;
    }

    AliasQuery idQuery;
    idQuery.functionName = functionName;
    idQuery.lhs = lhsPtr;
    idQuery.rhs = rhsPtr;
    idQuery.selection = selection;
    idQuery.instructionId = instructionId;
    return query(ptaResult, idQuery);
}

AliasReport AliasAnalysis::buildPairwiseReport(const PointsToAnalysisResult& ptaResult,
                                               const std::string& functionName,
                                               ProgramPointSelection selection,
                                               InstructionId instructionId) const {
    AliasReport report;
    report.functionName = functionName;
    report.selection = selection;
    report.instructionId = instructionId;

    if (!ptaResult.success()) {
        return report;
    }
    const FunctionPointsToResult* fnRes = ptaResult.findFunction(functionName);
    if (fnRes == nullptr) {
        return report;
    }

    const PointsToState* state = nullptr;
    std::optional<ProgramPoint> pp;
    AliasQueryStatus errStatus = AliasQueryStatus::AnalysisUnavailable;
    AliasDecisionReason errReason = AliasDecisionReason::UnavailableAnalysis;
    std::string errMsg;
    if (!resolveStateForQuery(*fnRes, selection, instructionId, state, pp, errStatus, errReason, errMsg)) {
        return report;
    }

    report.available = true;
    std::vector<PointerId> activePointers;
    for (const auto& [ptrId, ptrState] : state->pointerStates()) {
        (void)ptrState;
        if (ptrId.isSymbol()) {
            activePointers.push_back(ptrId);
        }
    }

    for (std::size_t i = 0; i < activePointers.size(); ++i) {
        for (std::size_t j = i + 1; j < activePointers.size(); ++j) {
            AliasQuery q;
            q.functionName = functionName;
            q.lhs = activePointers[i];
            q.rhs = activePointers[j];
            q.selection = selection;
            q.instructionId = instructionId;

            AliasPairEntry entry;
            entry.lhs = q.lhs;
            entry.rhs = q.rhs;
            entry.lhsName = formatPointerDisplayLabel(q.lhs, fnRes->memoryModel);
            entry.rhsName = formatPointerDisplayLabel(q.rhs, fnRes->memoryModel);
            entry.result = query(ptaResult, q);
            report.pairs.push_back(std::move(entry));
        }
    }

    return report;
}

void AliasAnalysis::emitQueryDiagnostic(std::vector<Diagnostic>& queryDiagnostics,
                                        const std::string& code,
                                        DiagnosticSeverity severity,
                                        const std::string& message,
                                        SourceRange range) const {
    queryDiagnostics.push_back(Diagnostic{code, severity, CompilerPhase::Alias, message, range});
    if (diagnostics_ != nullptr) {
        diagnostics_->report(code, severity, CompilerPhase::Alias, message, range);
    }
}

namespace {

bool resolveSymbolNameInContext(std::string_view name,
                                const AbstractMemoryModel& model,
                                const std::vector<PointerId>& activePointers,
                                PointerId& outPtr,
                                AliasQueryStatus& outErrStatus,
                                AliasDecisionReason& outErrReason,
                                std::string& outErrCode,
                                std::string& outErrMsg) {
    if (name.empty()) {
        outErrStatus = AliasQueryStatus::InvalidPointer;
        outErrReason = AliasDecisionReason::InvalidQueryInput;
        outErrCode = "AA-003";
        outErrMsg = "Pointer name cannot be empty.";
        return false;
    }

    std::vector<PointerId> activeMatches;
    for (PointerId ptrId : activePointers) {
        if (!ptrId.isSymbol()) {
            continue;
        }
        const AbstractObject* obj = model.findObjectBySymbol(ptrId.rawId);
        if (obj != nullptr && obj->name == name) {
            activeMatches.push_back(ptrId);
        }
    }

    if (activeMatches.size() == 1) {
        outPtr = activeMatches.front();
        return true;
    }
    if (activeMatches.size() > 1) {
        outErrStatus = AliasQueryStatus::AmbiguousSymbol;
        outErrReason = AliasDecisionReason::AmbiguousPointerName;
        outErrCode = "AA-005";
        outErrMsg = "Pointer name '" + std::string(name) +
                    "' resolves ambiguously across multiple active declarations.";
        return false;
    }

    std::size_t pointerMatches = 0;
    std::size_t scalarMatches = 0;
    for (const AbstractObject& obj : model.objects()) {
        if (obj.name == name) {
            if (obj.type.isPointer()) {
                ++pointerMatches;
            } else {
                ++scalarMatches;
            }
        }
    }

    if (pointerMatches > 1) {
        outErrStatus = AliasQueryStatus::AmbiguousSymbol;
        outErrReason = AliasDecisionReason::AmbiguousPointerName;
        outErrCode = "AA-005";
        outErrMsg = "Pointer name '" + std::string(name) +
                    "' has multiple shadowed declarations and none are active here.";
        return false;
    }
    if (pointerMatches == 1) {
        outErrStatus = AliasQueryStatus::InactivePointer;
        outErrReason = AliasDecisionReason::MissingOrInactivePointer;
        outErrCode = "AA-006";
        outErrMsg = "Pointer '" + std::string(name) +
                    "' is not active or declared in the queried context.";
        return false;
    }
    if (scalarMatches > 0) {
        outErrStatus = AliasQueryStatus::InvalidPointer;
        outErrReason = AliasDecisionReason::InvalidQueryInput;
        outErrCode = "AA-003";
        outErrMsg = "Variable '" + std::string(name) + "' is a scalar integer, not a pointer.";
        return false;
    }

    outErrStatus = AliasQueryStatus::InvalidPointer;
    outErrReason = AliasDecisionReason::InvalidQueryInput;
    outErrCode = "AA-003";
    outErrMsg = "Unknown pointer name '" + std::string(name) + "'.";
    return false;
}

template <typename ResultT, typename FnResultT>
InternalAliasQueryResult queryFlowInsensitiveImpl(
    const ResultT& analysisResult,
    const FnResultT* fnRes,
    const AliasQuery& q,
    const char* errCode,
    const char* algoLabel,
    const AliasAnalysis& engine,
    const std::function<void(std::vector<Diagnostic>&,
                             const std::string&,
                             DiagnosticSeverity,
                             const std::string&,
                             SourceRange)>& emitDiag,
    const std::function<InternalAliasQueryResult(
        const PointerState&, const PointerState&, const AbstractMemoryModel&, const PointsToState&)>&
        classifyFn) {
    (void)engine;
    InternalAliasQueryResult res;
    res.functionName = q.functionName;
    res.lhs = q.lhs;
    res.rhs = q.rhs;
    res.selection = q.selection;
    res.instructionId = q.instructionId;

    if (!analysisResult.success()) {
        res.status = AliasQueryStatus::AnalysisUnavailable;
        res.reason = AliasDecisionReason::UnavailableAnalysis;
        res.explanation = std::string(algoLabel) +
                          " analysis result is unavailable or failed validation.";
        emitDiag(res.diagnostics, errCode, DiagnosticSeverity::Error, res.explanation, SourceRange{});
        return res;
    }

    if (q.selection != ProgramPointSelection::LastReachableState) {
        res.status = AliasQueryStatus::UnsupportedQueryContext;
        res.reason = AliasDecisionReason::InvalidQueryInput;
        res.explanation = "Flow-insensitive " + std::string(algoLabel) +
                          " analysis computes function-wide sets and does not support BeforeInstruction/AfterInstruction snapshots.";
        emitDiag(res.diagnostics, errCode, DiagnosticSeverity::Error, res.explanation, SourceRange{});
        return res;
    }

    if (fnRes == nullptr) {
        res.status = AliasQueryStatus::UnknownFunction;
        res.reason = AliasDecisionReason::InvalidQueryInput;
        res.explanation = "Function '" + q.functionName + "' was not found in " +
                          std::string(algoLabel) + " results.";
        emitDiag(res.diagnostics, "AA-002", DiagnosticSeverity::Error, res.explanation, SourceRange{});
        return res;
    }

    res.lhsLabel = formatPointerDisplayLabel(q.lhs, fnRes->memoryModel);
    res.rhsLabel = formatPointerDisplayLabel(q.rhs, fnRes->memoryModel);

    if (!q.lhs.isValid() || !q.rhs.isValid()) {
        res.status = AliasQueryStatus::InvalidPointer;
        res.reason = AliasDecisionReason::InvalidQueryInput;
        res.explanation = "Alias query contains an invalid PointerId (0).";
        emitDiag(res.diagnostics, "AA-003", DiagnosticSeverity::Error, res.explanation, SourceRange{});
        return res;
    }

    auto checkPointer = [&](PointerId ptr, const char* side) -> bool {
        if (ptr.isSymbol()) {
            const AbstractObject* obj = fnRes->memoryModel.findObjectBySymbol(ptr.rawId);
            if (obj == nullptr) {
                res.status = AliasQueryStatus::InvalidPointer;
                res.reason = AliasDecisionReason::InvalidQueryInput;
                res.explanation = std::string(side) + " SymbolId " + std::to_string(ptr.rawId) +
                                  " does not exist in function '" + q.functionName + "'.";
                emitDiag(res.diagnostics, "AA-003", DiagnosticSeverity::Error, res.explanation, SourceRange{});
                return false;
            }
            if (!obj->type.isPointer()) {
                res.status = AliasQueryStatus::InvalidPointer;
                res.reason = AliasDecisionReason::InvalidQueryInput;
                res.explanation = "Scalar variable '" + obj->name + "' is not a pointer operand.";
                emitDiag(res.diagnostics, "AA-003", DiagnosticSeverity::Error, res.explanation, obj->declarationRange);
                return false;
            }
        }
        if (!fnRes->isActiveAtExit(ptr)) {
            res.status = AliasQueryStatus::InactivePointer;
            res.reason = AliasDecisionReason::MissingOrInactivePointer;
            res.explanation = "Pointer '" + formatPointerDisplayLabel(ptr, fnRes->memoryModel) +
                              "' is out of scope or inactive in this query context.";
            emitDiag(res.diagnostics, "AA-006", DiagnosticSeverity::Error, res.explanation, SourceRange{});
            return false;
        }
        return true;
    };

    if (!checkPointer(q.lhs, "Left") || !checkPointer(q.rhs, "Right")) {
        return res;
    }

    const PointerState lhsState = fnRes->functionWideState.pointerStateOrUndeclared(q.lhs);
    const PointerState rhsState = fnRes->functionWideState.pointerStateOrUndeclared(q.rhs);
    InternalAliasQueryResult classified =
        classifyFn(lhsState, rhsState, fnRes->memoryModel, fnRes->functionWideState);

    if (classified.succeeded() && *classified.kind == AliasKind::MustAlias &&
        (!fnRes->hasDefiniteValidity(q.lhs) || !fnRes->hasDefiniteValidity(q.rhs))) {
        classified.kind = AliasKind::MayAlias;
        classified.reason = AliasDecisionReason::FlowInsensitiveNoDefiniteProof;
        classified.explanation = "Flow-insensitive " + std::string(algoLabel) +
                                 " matching singleton lacked definite validity proof; downgraded conservatively to MayAlias.";
    }

    classified.functionName = res.functionName;
    classified.lhs = res.lhs;
    classified.rhs = res.rhs;
    classified.lhsLabel = res.lhsLabel;
    classified.rhsLabel = res.rhsLabel;
    classified.selection = res.selection;
    classified.instructionId = res.instructionId;
    return classified;
}

template <typename ResultT, typename FnResultT>
InternalAliasQueryResult queryFlowInsensitiveByNameImpl(
    const ResultT& analysisResult,
    const FnResultT* fnRes,
    std::string_view lhsName,
    std::string_view rhsName,
    const std::string& functionName,
    ProgramPointSelection selection,
    InstructionId instructionId,
    const char* errCode,
    const char* algoLabel,
    const std::function<void(std::vector<Diagnostic>&,
                             const std::string&,
                             DiagnosticSeverity,
                             const std::string&,
                             SourceRange)>& emitDiag,
    const std::function<InternalAliasQueryResult(const AliasQuery&)>& idQueryFn) {
    InternalAliasQueryResult res;
    res.functionName = functionName;
    res.lhsLabel = std::string(lhsName);
    res.rhsLabel = std::string(rhsName);
    res.selection = selection;
    res.instructionId = instructionId;

    if (!analysisResult.success()) {
        res.status = AliasQueryStatus::AnalysisUnavailable;
        res.reason = AliasDecisionReason::UnavailableAnalysis;
        res.explanation = std::string(algoLabel) +
                          " analysis result is unavailable or failed validation.";
        emitDiag(res.diagnostics, errCode, DiagnosticSeverity::Error, res.explanation, SourceRange{});
        return res;
    }

    if (selection != ProgramPointSelection::LastReachableState) {
        res.status = AliasQueryStatus::UnsupportedQueryContext;
        res.reason = AliasDecisionReason::InvalidQueryInput;
        res.explanation = "Flow-insensitive " + std::string(algoLabel) +
                          " analysis does not support instruction-level program-point snapshots.";
        emitDiag(res.diagnostics, errCode, DiagnosticSeverity::Error, res.explanation, SourceRange{});
        return res;
    }

    if (fnRes == nullptr) {
        res.status = AliasQueryStatus::UnknownFunction;
        res.reason = AliasDecisionReason::InvalidQueryInput;
        res.explanation = "Function '" + functionName + "' was not found in " +
                          std::string(algoLabel) + " results.";
        emitDiag(res.diagnostics, "AA-002", DiagnosticSeverity::Error, res.explanation, SourceRange{});
        return res;
    }

    std::vector<PointerId> activePointers;
    for (const auto& [ptrId, isActive] : fnRes->pointerActiveAtExit) {
        if (isActive && ptrId.isSymbol()) {
            activePointers.push_back(ptrId);
        }
    }

    auto resolve = [&](std::string_view name, PointerId& outPtr) -> bool {
        std::string code;
        std::string msg;
        if (!resolveSymbolNameInContext(name,
                                        fnRes->memoryModel,
                                        activePointers,
                                        outPtr,
                                        res.status,
                                        res.reason,
                                        code,
                                        msg)) {
            res.explanation = std::move(msg);
            emitDiag(res.diagnostics, code, DiagnosticSeverity::Error, res.explanation, SourceRange{});
            return false;
        }
        return true;
    };

    PointerId lhsPtr;
    PointerId rhsPtr;
    if (!resolve(lhsName, lhsPtr) || !resolve(rhsName, rhsPtr)) {
        return res;
    }

    AliasQuery q;
    q.functionName = functionName;
    q.lhs = lhsPtr;
    q.rhs = rhsPtr;
    q.selection = selection;
    q.instructionId = instructionId;
    return idQueryFn(q);
}

template <typename ResultT, typename FnResultT>
AliasReport buildFlowInsensitiveReportImpl(
    const ResultT& analysisResult,
    const FnResultT* fnRes,
    const std::string& functionName,
    const std::function<InternalAliasQueryResult(const AliasQuery&)>& idQueryFn) {
    AliasReport report;
    report.functionName = functionName;
    report.selection = ProgramPointSelection::LastReachableState;

    if (!analysisResult.success() || fnRes == nullptr) {
        return report;
    }

    report.available = true;
    std::vector<PointerId> activePointers;
    for (const auto& [ptrId, isActive] : fnRes->pointerActiveAtExit) {
        if (isActive && ptrId.isSymbol()) {
            activePointers.push_back(ptrId);
        }
    }

    for (std::size_t i = 0; i < activePointers.size(); ++i) {
        for (std::size_t j = i + 1; j < activePointers.size(); ++j) {
            AliasQuery q;
            q.functionName = functionName;
            q.lhs = activePointers[i];
            q.rhs = activePointers[j];
            q.selection = ProgramPointSelection::LastReachableState;

            AliasPairEntry entry;
            entry.lhs = q.lhs;
            entry.rhs = q.rhs;
            entry.lhsName = formatPointerDisplayLabel(q.lhs, fnRes->memoryModel);
            entry.rhsName = formatPointerDisplayLabel(q.rhs, fnRes->memoryModel);
            entry.result = idQueryFn(q);
            report.pairs.push_back(std::move(entry));
        }
    }
    return report;
}

} // namespace

InternalAliasQueryResult AliasAnalysis::queryAndersen(const AndersenAnalysisResult& andersenResult,
                                                      const AliasQuery& q) const {
    auto emit = [&](std::vector<Diagnostic>& ds,
                    const std::string& code,
                    DiagnosticSeverity sev,
                    const std::string& msg,
                    SourceRange range) {
        emitQueryDiagnostic(ds, code, sev, msg, range);
    };
    auto classify = [&](const PointerState& l,
                        const PointerState& r,
                        const AbstractMemoryModel& m,
                        const PointsToState& c) {
        return classifyPair(l, r, m, c);
    };
    return queryFlowInsensitiveImpl(
        andersenResult,
        andersenResult.findFunction(q.functionName),
        q,
        "AND-006",
        "Andersen",
        *this,
        emit,
        classify);
}

InternalAliasQueryResult AliasAnalysis::queryAndersenByName(
    const AndersenAnalysisResult& andersenResult,
    std::string_view lhsName,
    std::string_view rhsName,
    const std::string& functionName,
    ProgramPointSelection selection,
    InstructionId instructionId) const {
    auto emit = [&](std::vector<Diagnostic>& ds,
                    const std::string& code,
                    DiagnosticSeverity sev,
                    const std::string& msg,
                    SourceRange range) {
        emitQueryDiagnostic(ds, code, sev, msg, range);
    };
    return queryFlowInsensitiveByNameImpl(
        andersenResult,
        andersenResult.findFunction(functionName),
        lhsName,
        rhsName,
        functionName,
        selection,
        instructionId,
        "AND-006",
        "Andersen",
        emit,
        [&](const AliasQuery& q) { return queryAndersen(andersenResult, q); });
}

AliasReport AliasAnalysis::buildAndersenPairwiseReport(
    const AndersenAnalysisResult& andersenResult,
    const std::string& functionName) const {
    return buildFlowInsensitiveReportImpl(
        andersenResult,
        andersenResult.findFunction(functionName),
        functionName,
        [&](const AliasQuery& q) { return queryAndersen(andersenResult, q); });
}

InternalAliasQueryResult AliasAnalysis::querySteensgaard(
    const SteensgaardAnalysisResult& steensgaardResult,
    const AliasQuery& q) const {
    auto emit = [&](std::vector<Diagnostic>& ds,
                    const std::string& code,
                    DiagnosticSeverity sev,
                    const std::string& msg,
                    SourceRange range) {
        emitQueryDiagnostic(ds, code, sev, msg, range);
    };
    auto classify = [&](const PointerState& l,
                        const PointerState& r,
                        const AbstractMemoryModel& m,
                        const PointsToState& c) {
        return classifyPair(l, r, m, c);
    };
    return queryFlowInsensitiveImpl(
        steensgaardResult,
        steensgaardResult.findFunction(q.functionName),
        q,
        "STE-006",
        "Steensgaard",
        *this,
        emit,
        classify);
}

InternalAliasQueryResult AliasAnalysis::querySteensgaardByName(
    const SteensgaardAnalysisResult& steensgaardResult,
    std::string_view lhsName,
    std::string_view rhsName,
    const std::string& functionName,
    ProgramPointSelection selection,
    InstructionId instructionId) const {
    auto emit = [&](std::vector<Diagnostic>& ds,
                    const std::string& code,
                    DiagnosticSeverity sev,
                    const std::string& msg,
                    SourceRange range) {
        emitQueryDiagnostic(ds, code, sev, msg, range);
    };
    return queryFlowInsensitiveByNameImpl(
        steensgaardResult,
        steensgaardResult.findFunction(functionName),
        lhsName,
        rhsName,
        functionName,
        selection,
        instructionId,
        "STE-006",
        "Steensgaard",
        emit,
        [&](const AliasQuery& q) { return querySteensgaard(steensgaardResult, q); });
}

AliasReport AliasAnalysis::buildSteensgaardPairwiseReport(
    const SteensgaardAnalysisResult& steensgaardResult,
    const std::string& functionName) const {
    return buildFlowInsensitiveReportImpl(
        steensgaardResult,
        steensgaardResult.findFunction(functionName),
        functionName,
        [&](const AliasQuery& q) { return querySteensgaard(steensgaardResult, q); });
}

} // namespace rkcc::alias
