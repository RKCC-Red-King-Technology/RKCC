#include "andersen/andersen_printer.h"

#include "points_to/points_to_printer.h"

#include <ostream>
#include <sstream>
#include <string>

namespace rkcc::alias {

namespace {

std::string formatAndersenPointerName(PointerId ptr, const AbstractMemoryModel& model) {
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

std::string formatAndersenConstraints(const FunctionAndersenResult& fnResult) {
    std::ostringstream oss;
    oss << "Andersen Constraints: " << fnResult.functionName << '\n';
    if (fnResult.constraints.empty()) {
        oss << "  (none)\n";
    } else {
        for (const InclusionConstraint& c : fnResult.constraints) {
            oss << "  [#" << c.instructionId << " @pp" << c.programPoint << "] ";
            const std::string dstLabel = formatAndersenPointerName(c.destination, fnResult.memoryModel);
            if (c.kind == ConstraintKind::AddressOf) {
                const AbstractObject* targetObj = fnResult.memoryModel.findObject(c.targetLocation);
                oss << "{L" << c.targetLocation;
                if (targetObj != nullptr) {
                    oss << ": " << targetObj->name;
                }
                oss << "} <= PointsTo(" << dstLabel << ")\n";
            } else {
                const std::string srcLabel =
                    formatAndersenPointerName(c.sourcePointer, fnResult.memoryModel);
                oss << "PointsTo(" << srcLabel << ") <= PointsTo(" << dstLabel << ")\n";
            }
        }
    }

    oss << "\nConstraint Graph Edges: " << fnResult.functionName << '\n';
    if (fnResult.constraintGraph.edges().empty()) {
        oss << "  (none)\n";
    } else {
        for (const InclusionEdge& edge : fnResult.constraintGraph.edges()) {
            oss << "  " << formatAndersenPointerName(edge.from, fnResult.memoryModel)
                << " -> " << formatAndersenPointerName(edge.to, fnResult.memoryModel) << '\n';
        }
    }
    return oss.str();
}

std::string formatAndersenFunction(const FunctionAndersenResult& fnResult,
                                   bool includeConstraintsAndGraph) {
    std::ostringstream oss;
    oss << formatMemoryModel(fnResult.memoryModel, fnResult.functionName) << '\n';

    if (includeConstraintsAndGraph) {
        oss << formatAndersenConstraints(fnResult) << '\n';
    }

    oss << "Andersen Points-to Sets (flow-insensitive, function-wide): "
        << fnResult.functionName << '\n';
    if (fnResult.functionWideState.pointerStates().empty()) {
        oss << "  (no pointers)\n";
    } else {
        for (const auto& [ptrId, state] : fnResult.functionWideState.pointerStates()) {
            oss << "  " << formatAndersenPointerName(ptrId, fnResult.memoryModel) << " -> "
                << formatPointerState(state, fnResult.memoryModel);
            if (!fnResult.isActiveAtExit(ptrId)) {
                oss << " [inactive-at-exit]";
            }
            oss << '\n';
        }
    }

    oss << "\nSolver Statistics: " << fnResult.functionName << '\n';
    oss << "  pointerNodes=" << fnResult.stats.pointerNodes
        << ", memoryObjects=" << fnResult.stats.memoryObjects
        << ", addressOf=" << fnResult.stats.addressOfConstraints
        << ", copy=" << fnResult.stats.copyConstraints
        << ", uniqueEdges=" << fnResult.stats.uniqueEdges
        << ", facts=" << fnResult.stats.discoveredFacts
        << ", worklistPops=" << fnResult.stats.worklistPops
        << ", propagations=" << fnResult.stats.successfulPropagations
        << ", duplicateSkips=" << fnResult.stats.duplicatePropagations << '\n';
    return oss.str();
}

std::string formatAndersenResult(const AndersenAnalysisResult& result,
                                 bool includeConstraintsAndGraph) {
    std::ostringstream oss;
    for (std::size_t i = 0; i < result.functions.size(); ++i) {
        if (i > 0) {
            oss << '\n';
        }
        oss << formatAndersenFunction(result.functions[i], includeConstraintsAndGraph);
    }
    return oss.str();
}

void printAndersenResult(const AndersenAnalysisResult& result,
                         std::ostream& os,
                         bool includeConstraintsAndGraph) {
    os << formatAndersenResult(result, includeConstraintsAndGraph);
}

} // namespace rkcc::alias
