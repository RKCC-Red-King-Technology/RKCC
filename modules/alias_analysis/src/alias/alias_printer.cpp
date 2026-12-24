#include "alias/alias_printer.h"

#include "points_to/points_to_printer.h"

#include <ostream>
#include <sstream>
#include <string>

namespace rkcc::alias {

namespace {

std::string formatPointerDisplay(PointerId ptr, const AbstractMemoryModel& model) {
    if (ptr.isTemporary()) {
        return "t" + std::to_string(ptr.rawId);
    }
    const AbstractObject* obj = model.findObjectBySymbol(ptr.rawId);
    if (obj == nullptr) {
        return "sym#" + std::to_string(ptr.rawId);
    }
    std::size_t count = 0;
    for (const AbstractObject& other : model.objects()) {
        if (other.name == obj->name) {
            ++count;
        }
    }
    if (count > 1) {
        return obj->name + " (SymbolId=" + std::to_string(ptr.rawId) + ")";
    }
    return obj->name;
}

} // namespace

std::string formatAliasQuery(const InternalAliasQueryResult& result, bool includeExplanation) {
    std::ostringstream oss;
    oss << result.lhsLabel << ", " << result.rhsLabel << " : ";
    if (result.succeeded()) {
        oss << toString(*result.kind);
    } else {
        oss << "[" << toString(result.status) << "]";
    }
    if (includeExplanation && !result.explanation.empty()) {
        oss << "\n  Reason (" << toString(result.reason) << "): " << result.explanation;
    }
    return oss.str();
}

std::string formatAliasReportForState(const AliasReport& report,
                                      const PointsToState* state,
                                      const AbstractMemoryModel* model,
                                      const char* headerLabel,
                                      bool includeExplanations) {
    std::ostringstream oss;
    oss << "Alias Analysis: " << report.functionName << '\n';
    oss << "State: " << headerLabel << '\n';

    if (!report.available || state == nullptr || model == nullptr) {
        oss << "  (analysis unavailable at requested state)\n";
        return oss.str();
    }

    oss << "\nPoints-to Relationships:\n";
    if (state->pointerStates().empty()) {
        oss << "  (none)\n";
    } else {
        for (const auto& [ptrId, ptrState] : state->pointerStates()) {
            oss << "  " << formatPointerDisplay(ptrId, *model) << " -> "
                << formatPointerState(ptrState, *model) << '\n';
        }
    }

    oss << "\nAlias Relationships:\n";
    if (report.pairs.empty()) {
        oss << "  (fewer than two active pointers)\n";
    } else {
        for (const AliasPairEntry& entry : report.pairs) {
            oss << "  " << formatAliasQuery(entry.result, includeExplanations) << '\n';
        }
    }
    return oss.str();
}

std::string formatAliasReport(const AliasReport& report,
                              const PointsToAnalysisResult& ptaResult,
                              bool includeExplanations) {
    std::string header = "Last reachable state";
    if (report.selection == ProgramPointSelection::BeforeInstruction) {
        header = "Before instruction #" + std::to_string(report.instructionId);
    } else if (report.selection == ProgramPointSelection::AfterInstruction) {
        header = "After instruction #" + std::to_string(report.instructionId);
    }

    const FunctionPointsToResult* fnRes = ptaResult.findFunction(report.functionName);
    if (!report.available || fnRes == nullptr) {
        return formatAliasReportForState(report, nullptr, nullptr, header.c_str(), includeExplanations);
    }

    const PointsToState* state = &fnRes->lastReachableState;
    if (report.selection != ProgramPointSelection::LastReachableState) {
        const ProgramPointState* snap = fnRes->findSnapshot(report.instructionId);
        if (snap != nullptr && snap->reachable) {
            state = (report.selection == ProgramPointSelection::BeforeInstruction)
                        ? &snap->before
                        : &snap->after;
        }
    }

    return formatAliasReportForState(
        report, state, &fnRes->memoryModel, header.c_str(), includeExplanations);
}

std::string formatAliasReport(const AliasReport& report,
                              const AndersenAnalysisResult& andersenResult,
                              bool includeExplanations) {
    const FunctionAndersenResult* fnRes = andersenResult.findFunction(report.functionName);
    return formatAliasReportForState(
        report,
        fnRes != nullptr ? &fnRes->functionWideState : nullptr,
        fnRes != nullptr ? &fnRes->memoryModel : nullptr,
        "Function-wide flow-insensitive (Andersen)",
        includeExplanations);
}

std::string formatAliasReport(const AliasReport& report,
                              const SteensgaardAnalysisResult& steensgaardResult,
                              bool includeExplanations) {
    const FunctionSteensgaardResult* fnRes = steensgaardResult.findFunction(report.functionName);
    return formatAliasReportForState(
        report,
        fnRes != nullptr ? &fnRes->functionWideState : nullptr,
        fnRes != nullptr ? &fnRes->memoryModel : nullptr,
        "Function-wide unification (Steensgaard)",
        includeExplanations);
}

void printAliasReport(const AliasReport& report,
                      const PointsToAnalysisResult& ptaResult,
                      std::ostream& os,
                      bool includeExplanations) {
    os << formatAliasReport(report, ptaResult, includeExplanations);
}

} // namespace rkcc::alias
