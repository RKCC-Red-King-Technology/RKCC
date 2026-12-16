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

std::string formatAliasReport(const AliasReport& report,
                              const PointsToAnalysisResult& ptaResult,
                              bool includeExplanations) {
    std::ostringstream oss;
    oss << "Alias Analysis: " << report.functionName << '\n';
    oss << "State: ";
    switch (report.selection) {
        case ProgramPointSelection::LastReachableState:
            oss << "Last reachable state\n";
            break;
        case ProgramPointSelection::BeforeInstruction:
            oss << "Before instruction #" << report.instructionId << '\n';
            break;
        case ProgramPointSelection::AfterInstruction:
            oss << "After instruction #" << report.instructionId << '\n';
            break;
    }

    const FunctionPointsToResult* fnRes = ptaResult.findFunction(report.functionName);
    if (!report.available || fnRes == nullptr) {
        oss << "  (analysis unavailable at requested state)\n";
        return oss.str();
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

    oss << "\nPoints-to Relationships:\n";
    if (state->pointerStates().empty()) {
        oss << "  (none)\n";
    } else {
        for (const auto& [ptrId, ptrState] : state->pointerStates()) {
            oss << "  " << formatPointerDisplay(ptrId, fnRes->memoryModel) << " -> "
                << formatPointerState(ptrState, fnRes->memoryModel) << '\n';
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

void printAliasReport(const AliasReport& report,
                      const PointsToAnalysisResult& ptaResult,
                      std::ostream& os,
                      bool includeExplanations) {
    os << formatAliasReport(report, ptaResult, includeExplanations);
}

} // namespace rkcc::alias
