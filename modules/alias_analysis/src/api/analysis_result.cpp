#include "api/analysis_impl.h"

#include "alias/alias_printer.h"
#include "cfg/cfg_printer.h"
#include "points_to/points_to_printer.h"

#include <ostream>
#include <sstream>
#include <vector>

namespace rkcc::alias {

namespace {

const detail::AnalysisResultData& emptyData() {
    static const detail::AnalysisResultData kEmpty;
    return kEmpty;
}

const PointsToState* selectStateForEntryQuery(const FunctionPointsToResult& fnRes,
                                              ProgramPointSelection selection,
                                              InstructionId instructionId) {
    if (selection == ProgramPointSelection::LastReachableState) {
        return &fnRes.lastReachableState;
    }
    const ProgramPointState* snap = fnRes.findSnapshot(instructionId);
    if (snap == nullptr || !snap->reachable) {
        return nullptr;
    }
    return (selection == ProgramPointSelection::BeforeInstruction)
               ? &snap->before
               : &snap->after;
}

std::vector<PointsToEntry> collectPointsToEntries(const detail::AnalysisResultData& data,
                                                  std::string_view functionName,
                                                  ProgramPointSelection selection,
                                                  InstructionId instructionId) {
    std::vector<PointsToEntry> entries;
    if (!data.ok || !data.pointsToResult.success()) {
        return entries;
    }

    const FunctionPointsToResult* fnRes =
        data.pointsToResult.findFunction(std::string(functionName));
    if (fnRes == nullptr) {
        return entries;
    }

    const PointsToState* state = selectStateForEntryQuery(*fnRes, selection, instructionId);
    if (state == nullptr) {
        return entries;
    }

    for (const auto& [ptrId, ptrState] : state->pointerStates()) {
        PointsToEntry entry;
        entry.pointerId = detail::toPublicPointerId(ptrId);
        entry.functionName = fnRes->functionName;
        entry.mayBeUninitialized = ptrState.mayBeUninitialized;
        entry.mayBeUnknown = ptrState.mayBeUnknown;
        entry.mayBeNull = ptrState.mayBeNull;
        entry.mayPointToExpired = ptrState.mayPointToExpired;

        if (ptrId.isTemporary()) {
            entry.pointerName = "t" + std::to_string(ptrId.rawId);
        } else if (const AbstractObject* obj = fnRes->memoryModel.findObjectBySymbol(ptrId.rawId)) {
            entry.pointerName = obj->name;
        } else {
            entry.pointerName = "sym#" + std::to_string(ptrId.rawId);
        }

        for (MemoryLocationId locId : ptrState.locations.elements()) {
            entry.targetLocationIds.push_back(locId);
            if (const AbstractObject* targetObj = fnRes->memoryModel.findObject(locId)) {
                entry.targetNames.push_back(targetObj->name);
            } else {
                entry.targetNames.push_back("L" + std::to_string(locId));
            }
        }
        entries.push_back(std::move(entry));
    }

    return entries;
}

} // namespace

AnalysisResult::AnalysisResult()
    : data_(std::make_shared<detail::AnalysisResultData>()) {}

AnalysisResult::AnalysisResult(std::shared_ptr<const detail::AnalysisResultData> data)
    : data_(data ? std::move(data) : std::make_shared<detail::AnalysisResultData>()) {}

bool AnalysisResult::ok() const noexcept {
    return data_ && data_->ok;
}

const std::vector<AnalysisDiagnostic>& AnalysisResult::diagnostics() const noexcept {
    return data_ ? data_->publicDiagnostics : emptyData().publicDiagnostics;
}

std::string AnalysisResult::formatDiagnostics() const {
    return data_ ? data_->formattedDiagnostics : std::string{};
}

const std::vector<std::string>& AnalysisResult::tacLines() const noexcept {
    return data_ ? data_->tacLines : emptyData().tacLines;
}

std::string AnalysisResult::formatTAC() const {
    return data_ ? data_->formattedTac : std::string{};
}

void AnalysisResult::printTAC(std::ostream& os) const {
    if (!ok() || data_->formattedTac.empty()) {
        return;
    }
    os << data_->formattedTac << '\n';
}

std::vector<PointsToEntry> AnalysisResult::pointsToSets(std::string_view functionName) const {
    if (!data_) {
        return {};
    }
    return collectPointsToEntries(*data_,
                                  functionName,
                                  ProgramPointSelection::LastReachableState,
                                  kInvalidInstructionId);
}

std::vector<PointsToEntry> AnalysisResult::pointsToSetsAt(std::uint32_t instructionId,
                                                          ProgramPointSelection selection,
                                                          std::string_view functionName) const {
    if (!data_) {
        return {};
    }
    return collectPointsToEntries(*data_, functionName, selection, instructionId);
}

AliasQueryResult AnalysisResult::queryAlias(std::string_view lhs,
                                            std::string_view rhs,
                                            std::string_view functionName) const {
    return queryAlias(lhs,
                      rhs,
                      ProgramPointSelection::LastReachableState,
                      kInvalidInstructionId,
                      functionName);
}

AliasQueryResult AnalysisResult::queryAlias(std::string_view lhs,
                                            std::string_view rhs,
                                            ProgramPointSelection selection,
                                            std::uint32_t instructionId,
                                            std::string_view functionName) const {
    if (!ok()) {
        AliasAnalysis engine;
        PointsToAnalysisResult emptyPta;
        return detail::toPublicAliasQueryResult(
            engine.queryByName(emptyPta, lhs, rhs, std::string(functionName), selection, instructionId));
    }

    AliasAnalysis engine;
    return detail::toPublicAliasQueryResult(
        engine.queryByName(data_->pointsToResult,
                           lhs,
                           rhs,
                           std::string(functionName),
                           selection,
                           instructionId));
}

AliasQueryResult AnalysisResult::queryAlias(PublicPointerId lhs,
                                            PublicPointerId rhs,
                                            ProgramPointSelection selection,
                                            std::uint32_t instructionId,
                                            std::string_view functionName) const {
    AliasQuery q;
    q.functionName = std::string(functionName);
    q.lhs = detail::toInternalPointerId(lhs);
    q.rhs = detail::toInternalPointerId(rhs);
    q.selection = selection;
    q.instructionId = instructionId;

    if (!ok()) {
        AliasAnalysis engine;
        PointsToAnalysisResult emptyPta;
        return detail::toPublicAliasQueryResult(engine.query(emptyPta, q));
    }

    AliasAnalysis engine;
    return detail::toPublicAliasQueryResult(engine.query(data_->pointsToResult, q));
}

std::optional<PublicPointerId> AnalysisResult::findPointerId(
    std::string_view name,
    ProgramPointSelection selection,
    std::uint32_t instructionId,
    std::string_view functionName) const {
    if (!ok() || name.empty()) {
        return std::nullopt;
    }

    const FunctionPointsToResult* fnRes =
        data_->pointsToResult.findFunction(std::string(functionName));
    if (fnRes == nullptr) {
        return std::nullopt;
    }

    const PointsToState* state = selectStateForEntryQuery(*fnRes, selection, instructionId);
    if (state == nullptr) {
        return std::nullopt;
    }

    std::optional<PublicPointerId> matched;
    for (const auto& [ptrId, ptrState] : state->pointerStates()) {
        (void)ptrState;
        if (!ptrId.isSymbol()) {
            continue;
        }
        const AbstractObject* obj = fnRes->memoryModel.findObjectBySymbol(ptrId.rawId);
        if (obj != nullptr && obj->name == name) {
            if (matched.has_value()) {
                return std::nullopt; // Ambiguous active symbol
            }
            matched = detail::toPublicPointerId(ptrId);
        }
    }
    return matched;
}

std::optional<std::uint32_t> AnalysisResult::instructionIdAtProgramPoint(
    std::size_t programPoint,
    std::string_view functionName) const {
    if (!ok() || !data_->irResult.success()) {
        return std::nullopt;
    }
    for (const IRFunction& fn : data_->irResult.program->functions) {
        if (fn.name == functionName) {
            if (programPoint >= fn.instructions.size()) {
                return std::nullopt;
            }
            return fn.instructions[programPoint].id;
        }
    }
    return std::nullopt;
}

std::vector<AliasQueryResult> AnalysisResult::pairwiseAliases(
    std::string_view functionName,
    ProgramPointSelection selection,
    std::uint32_t instructionId) const {
    std::vector<AliasQueryResult> out;
    if (!ok()) {
        return out;
    }
    AliasAnalysis engine;
    const AliasReport report = engine.buildPairwiseReport(
        data_->pointsToResult, std::string(functionName), selection, instructionId);
    out.reserve(report.pairs.size());
    for (const AliasPairEntry& pair : report.pairs) {
        out.push_back(detail::toPublicAliasQueryResult(pair.result));
    }
    return out;
}

std::string AnalysisResult::formatPointsToReport() const {
    if (!ok()) {
        return {};
    }
    return formatPointsToResult(data_->pointsToResult,
                                data_->irResult.program.get(),
                                &data_->tacResult,
                                data_->options.includeProgramPointSnapshots);
}

void AnalysisResult::printPointsToReport(std::ostream& os) const {
    if (!ok()) {
        return;
    }
    os << formatPointsToReport();
}

std::string AnalysisResult::formatAliasReport() const {
    if (!ok()) {
        return {};
    }
    std::ostringstream oss;
    AliasAnalysis engine;
    for (std::size_t i = 0; i < data_->pointsToResult.functions.size(); ++i) {
        const std::string& fnName = data_->pointsToResult.functions[i].functionName;
        const AliasReport report = engine.buildPairwiseReport(
            data_->pointsToResult,
            fnName,
            ProgramPointSelection::LastReachableState,
            kInvalidInstructionId);
        if (i > 0) {
            oss << '\n';
        }
        oss << ::rkcc::alias::formatAliasReport(report,
                                                data_->pointsToResult,
                                                data_->options.includeExplanations);
    }
    return oss.str();
}

void AnalysisResult::printAliasReport(std::ostream& os) const {
    if (!ok()) {
        return;
    }
    os << formatAliasReport();
}

std::string AnalysisResult::formatCfgReport() const {
    if (!ok()) {
        return {};
    }
    return formatCfgProgram(data_->cfgResult,
                            data_->irResult.program.get(),
                            &data_->tacResult);
}

} // namespace rkcc::alias
