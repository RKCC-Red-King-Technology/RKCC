#include "api/analysis_impl.h"

#include "alias/alias_printer.h"
#include "andersen/andersen_printer.h"
#include "cfg/cfg_printer.h"
#include "points_to/points_to_printer.h"
#include "steensgaard/steensgaard_printer.h"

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

std::vector<PointsToEntry> collectEntriesFromState(const PointsToState& state,
                                                   const AbstractMemoryModel& model,
                                                   const std::string& functionName) {
    std::vector<PointsToEntry> entries;
    for (const auto& [ptrId, ptrState] : state.pointerStates()) {
        PointsToEntry entry;
        entry.pointerId = detail::toPublicPointerId(ptrId);
        entry.functionName = functionName;
        entry.mayBeUninitialized = ptrState.mayBeUninitialized;
        entry.mayBeUnknown = ptrState.mayBeUnknown;
        entry.mayBeNull = ptrState.mayBeNull;
        entry.mayPointToExpired = ptrState.mayPointToExpired;

        if (ptrId.isTemporary()) {
            entry.pointerName = "t" + std::to_string(ptrId.rawId);
        } else if (const AbstractObject* obj = model.findObjectBySymbol(ptrId.rawId)) {
            entry.pointerName = obj->name;
        } else {
            entry.pointerName = "sym#" + std::to_string(ptrId.rawId);
        }

        for (MemoryLocationId locId : ptrState.locations.elements()) {
            entry.targetLocationIds.push_back(locId);
            if (const AbstractObject* targetObj = model.findObject(locId)) {
                entry.targetNames.push_back(targetObj->name);
            } else {
                entry.targetNames.push_back("L" + std::to_string(locId));
            }
        }
        entries.push_back(std::move(entry));
    }
    return entries;
}

std::vector<PointsToEntry> collectPointsToEntries(const detail::AnalysisResultData& data,
                                                  std::string_view functionName,
                                                  ProgramPointSelection selection,
                                                  InstructionId instructionId) {
    if (!data.ok) {
        return {};
    }

    if (data.options.algorithm == AnalysisAlgorithm::Andersen) {
        if (!data.andersenResult.success() ||
            selection != ProgramPointSelection::LastReachableState) {
            return {};
        }
        const FunctionAndersenResult* fnRes =
            data.andersenResult.findFunction(std::string(functionName));
        if (fnRes == nullptr) {
            return {};
        }
        return collectEntriesFromState(
            fnRes->functionWideState, fnRes->memoryModel, fnRes->functionName);
    }

    if (data.options.algorithm == AnalysisAlgorithm::Steensgaard) {
        if (!data.steensgaardResult.success() ||
            selection != ProgramPointSelection::LastReachableState) {
            return {};
        }
        const FunctionSteensgaardResult* fnRes =
            data.steensgaardResult.findFunction(std::string(functionName));
        if (fnRes == nullptr) {
            return {};
        }
        return collectEntriesFromState(
            fnRes->functionWideState, fnRes->memoryModel, fnRes->functionName);
    }

    if (!data.pointsToResult.success()) {
        return {};
    }
    const FunctionPointsToResult* fnRes =
        data.pointsToResult.findFunction(std::string(functionName));
    if (fnRes == nullptr) {
        return {};
    }
    const PointsToState* state = selectStateForEntryQuery(*fnRes, selection, instructionId);
    if (state == nullptr) {
        return {};
    }
    return collectEntriesFromState(*state, fnRes->memoryModel, fnRes->functionName);
}

} // namespace

AnalysisResult::AnalysisResult()
    : data_(std::make_shared<detail::AnalysisResultData>()) {}

AnalysisResult::AnalysisResult(std::shared_ptr<const detail::AnalysisResultData> data)
    : data_(data ? std::move(data) : std::make_shared<detail::AnalysisResultData>()) {}

bool AnalysisResult::ok() const noexcept {
    return data_ && data_->ok;
}

AnalysisAlgorithm AnalysisResult::algorithm() const noexcept {
    return data_ ? data_->options.algorithm : AnalysisAlgorithm::Sequential;
}

const AnalysisStatistics& AnalysisResult::statistics() const noexcept {
    return data_ ? data_->statistics : emptyData().statistics;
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

std::vector<EquivalenceClassEntry> AnalysisResult::equivalenceClasses(
    std::string_view functionName) const {
    std::vector<EquivalenceClassEntry> out;
    if (!ok() || data_->options.algorithm != AnalysisAlgorithm::Steensgaard) {
        return out;
    }
    const FunctionSteensgaardResult* fnRes =
        data_->steensgaardResult.findFunction(std::string(functionName));
    if (fnRes == nullptr) {
        return out;
    }

    out.reserve(fnRes->equivalenceClasses.size());
    for (const EquivalenceClassInfo& cls : fnRes->equivalenceClasses) {
        EquivalenceClassEntry entry;
        entry.classId = cls.classId;
        entry.functionName = fnRes->functionName;
        for (PointerId ptr : cls.pointers) {
            entry.pointerIds.push_back(detail::toPublicPointerId(ptr));
            if (ptr.isTemporary()) {
                entry.pointerNames.push_back("t" + std::to_string(ptr.rawId));
            } else if (const AbstractObject* obj = fnRes->memoryModel.findObjectBySymbol(ptr.rawId)) {
                entry.pointerNames.push_back(obj->name);
            } else {
                entry.pointerNames.push_back("sym#" + std::to_string(ptr.rawId));
            }
        }
        for (MemoryLocationId loc : cls.concreteTargets) {
            entry.targetLocationIds.push_back(loc);
            if (const AbstractObject* obj = fnRes->memoryModel.findObject(loc)) {
                entry.targetNames.push_back(obj->name);
            } else {
                entry.targetNames.push_back("L" + std::to_string(loc));
            }
        }
        out.push_back(std::move(entry));
    }
    return out;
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
    AliasAnalysis engine;
    if (!ok()) {
        if (algorithm() == AnalysisAlgorithm::Andersen) {
            AndersenAnalysisResult emptyAnd;
            return detail::toPublicAliasQueryResult(
                engine.queryAndersenByName(
                    emptyAnd, lhs, rhs, std::string(functionName), selection, instructionId));
        }
        if (algorithm() == AnalysisAlgorithm::Steensgaard) {
            SteensgaardAnalysisResult emptySte;
            return detail::toPublicAliasQueryResult(
                engine.querySteensgaardByName(
                    emptySte, lhs, rhs, std::string(functionName), selection, instructionId));
        }
        PointsToAnalysisResult emptyPta;
        return detail::toPublicAliasQueryResult(
            engine.queryByName(emptyPta, lhs, rhs, std::string(functionName), selection, instructionId));
    }

    if (data_->options.algorithm == AnalysisAlgorithm::Andersen) {
        return detail::toPublicAliasQueryResult(engine.queryAndersenByName(
            data_->andersenResult, lhs, rhs, std::string(functionName), selection, instructionId));
    }
    if (data_->options.algorithm == AnalysisAlgorithm::Steensgaard) {
        return detail::toPublicAliasQueryResult(engine.querySteensgaardByName(
            data_->steensgaardResult, lhs, rhs, std::string(functionName), selection, instructionId));
    }

    return detail::toPublicAliasQueryResult(engine.queryByName(
        data_->pointsToResult, lhs, rhs, std::string(functionName), selection, instructionId));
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

    AliasAnalysis engine;
    if (!ok()) {
        if (algorithm() == AnalysisAlgorithm::Andersen) {
            AndersenAnalysisResult emptyAnd;
            return detail::toPublicAliasQueryResult(engine.queryAndersen(emptyAnd, q));
        }
        if (algorithm() == AnalysisAlgorithm::Steensgaard) {
            SteensgaardAnalysisResult emptySte;
            return detail::toPublicAliasQueryResult(engine.querySteensgaard(emptySte, q));
        }
        PointsToAnalysisResult emptyPta;
        return detail::toPublicAliasQueryResult(engine.query(emptyPta, q));
    }

    if (data_->options.algorithm == AnalysisAlgorithm::Andersen) {
        return detail::toPublicAliasQueryResult(engine.queryAndersen(data_->andersenResult, q));
    }
    if (data_->options.algorithm == AnalysisAlgorithm::Steensgaard) {
        return detail::toPublicAliasQueryResult(engine.querySteensgaard(data_->steensgaardResult, q));
    }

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

    const PointsToState* state = nullptr;
    const AbstractMemoryModel* model = nullptr;

    if (data_->options.algorithm == AnalysisAlgorithm::Andersen) {
        if (selection != ProgramPointSelection::LastReachableState) {
            return std::nullopt;
        }
        const FunctionAndersenResult* fnRes =
            data_->andersenResult.findFunction(std::string(functionName));
        if (fnRes == nullptr) {
            return std::nullopt;
        }
        state = &fnRes->functionWideState;
        model = &fnRes->memoryModel;
    } else if (data_->options.algorithm == AnalysisAlgorithm::Steensgaard) {
        if (selection != ProgramPointSelection::LastReachableState) {
            return std::nullopt;
        }
        const FunctionSteensgaardResult* fnRes =
            data_->steensgaardResult.findFunction(std::string(functionName));
        if (fnRes == nullptr) {
            return std::nullopt;
        }
        state = &fnRes->functionWideState;
        model = &fnRes->memoryModel;
    } else {
        const FunctionPointsToResult* fnRes =
            data_->pointsToResult.findFunction(std::string(functionName));
        if (fnRes == nullptr) {
            return std::nullopt;
        }
        state = selectStateForEntryQuery(*fnRes, selection, instructionId);
        model = &fnRes->memoryModel;
    }

    if (state == nullptr || model == nullptr) {
        return std::nullopt;
    }

    std::optional<PublicPointerId> matched;
    for (const auto& [ptrId, ptrState] : state->pointerStates()) {
        (void)ptrState;
        if (!ptrId.isSymbol()) {
            continue;
        }
        if (data_->options.algorithm == AnalysisAlgorithm::Andersen) {
            const FunctionAndersenResult* fnRes =
                data_->andersenResult.findFunction(std::string(functionName));
            if (fnRes != nullptr && !fnRes->isActiveAtExit(ptrId)) {
                continue;
            }
        } else if (data_->options.algorithm == AnalysisAlgorithm::Steensgaard) {
            const FunctionSteensgaardResult* fnRes =
                data_->steensgaardResult.findFunction(std::string(functionName));
            if (fnRes != nullptr && !fnRes->isActiveAtExit(ptrId)) {
                continue;
            }
        }
        const AbstractObject* obj = model->findObjectBySymbol(ptrId.rawId);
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
    AliasReport report;
    if (data_->options.algorithm == AnalysisAlgorithm::Andersen) {
        if (selection != ProgramPointSelection::LastReachableState) {
            return out;
        }
        report = engine.buildAndersenPairwiseReport(
            data_->andersenResult, std::string(functionName));
    } else if (data_->options.algorithm == AnalysisAlgorithm::Steensgaard) {
        if (selection != ProgramPointSelection::LastReachableState) {
            return out;
        }
        report = engine.buildSteensgaardPairwiseReport(
            data_->steensgaardResult, std::string(functionName));
    } else {
        report = engine.buildPairwiseReport(
            data_->pointsToResult, std::string(functionName), selection, instructionId);
    }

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
    if (data_->options.algorithm == AnalysisAlgorithm::Andersen) {
        return formatAndersenResult(data_->andersenResult,
                                    data_->options.includeConstraintsReport);
    }
    if (data_->options.algorithm == AnalysisAlgorithm::Steensgaard) {
        return formatSteensgaardResult(data_->steensgaardResult,
                                       data_->options.includeConstraintsReport);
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

    if (data_->options.algorithm == AnalysisAlgorithm::Andersen) {
        for (std::size_t i = 0; i < data_->andersenResult.functions.size(); ++i) {
            const std::string& fnName = data_->andersenResult.functions[i].functionName;
            const AliasReport report =
                engine.buildAndersenPairwiseReport(data_->andersenResult, fnName);
            if (i > 0) {
                oss << '\n';
            }
            oss << ::rkcc::alias::formatAliasReport(report,
                                                    data_->andersenResult,
                                                    data_->options.includeExplanations);
        }
        return oss.str();
    }

    if (data_->options.algorithm == AnalysisAlgorithm::Steensgaard) {
        for (std::size_t i = 0; i < data_->steensgaardResult.functions.size(); ++i) {
            const std::string& fnName = data_->steensgaardResult.functions[i].functionName;
            const AliasReport report =
                engine.buildSteensgaardPairwiseReport(data_->steensgaardResult, fnName);
            if (i > 0) {
                oss << '\n';
            }
            oss << ::rkcc::alias::formatAliasReport(report,
                                                    data_->steensgaardResult,
                                                    data_->options.includeExplanations);
        }
        return oss.str();
    }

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

std::string AnalysisResult::formatConstraintsReport() const {
    if (!ok()) {
        return {};
    }
    std::ostringstream oss;
    if (data_->options.algorithm == AnalysisAlgorithm::Andersen) {
        for (std::size_t i = 0; i < data_->andersenResult.functions.size(); ++i) {
            if (i > 0) {
                oss << '\n';
            }
            oss << formatAndersenConstraints(data_->andersenResult.functions[i]);
        }
        return oss.str();
    }
    if (data_->options.algorithm == AnalysisAlgorithm::Steensgaard) {
        for (std::size_t i = 0; i < data_->steensgaardResult.functions.size(); ++i) {
            if (i > 0) {
                oss << '\n';
            }
            oss << formatSteensgaardEquivalenceClasses(data_->steensgaardResult.functions[i]);
        }
        return oss.str();
    }
    return {};
}

void AnalysisResult::printConstraintsReport(std::ostream& os) const {
    if (!ok()) {
        return;
    }
    const std::string text = formatConstraintsReport();
    if (!text.empty()) {
        os << text;
    }
}

} // namespace rkcc::alias
