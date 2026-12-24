#include "steensgaard/steensgaard_printer.h"

#include "points_to/points_to_printer.h"

#include <ostream>
#include <sstream>
#include <string>

namespace rkcc::alias {

namespace {

std::string formatSteensgaardPointerName(PointerId ptr, const AbstractMemoryModel& model) {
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

std::string formatSteensgaardEquivalenceClasses(const FunctionSteensgaardResult& fnResult) {
    std::ostringstream oss;
    oss << "Steensgaard Unification Constraints: " << fnResult.functionName << '\n';
    if (fnResult.constraints.empty()) {
        oss << "  (none)\n";
    } else {
        for (const InclusionConstraint& c : fnResult.constraints) {
            oss << "  [#" << c.instructionId << " @pp" << c.programPoint << "] ";
            const std::string dstLabel = formatSteensgaardPointerName(c.destination, fnResult.memoryModel);
            if (c.kind == ConstraintKind::AddressOf) {
                const AbstractObject* obj = fnResult.memoryModel.findObject(c.targetLocation);
                oss << "UnifyTarget(" << dstLabel << ", L" << c.targetLocation;
                if (obj != nullptr) {
                    oss << ": " << obj->name;
                }
                oss << ")\n";
            } else {
                const std::string srcLabel =
                    formatSteensgaardPointerName(c.sourcePointer, fnResult.memoryModel);
                oss << "UnifyTarget(" << dstLabel << ", " << srcLabel << ")\n";
            }
        }
    }

    oss << "\nNormalized Equivalence Classes: " << fnResult.functionName << '\n';
    if (fnResult.equivalenceClasses.empty()) {
        oss << "  (none)\n";
    } else {
        for (const EquivalenceClassInfo& cls : fnResult.equivalenceClasses) {
            oss << "  C" << cls.classId << ": pointers={";
            for (std::size_t i = 0; i < cls.pointers.size(); ++i) {
                if (i > 0) {
                    oss << ", ";
                }
                oss << formatSteensgaardPointerName(cls.pointers[i], fnResult.memoryModel);
            }
            oss << "}, targets={";
            for (std::size_t i = 0; i < cls.concreteTargets.size(); ++i) {
                if (i > 0) {
                    oss << ", ";
                }
                const MemoryLocationId loc = cls.concreteTargets[i];
                oss << 'L' << loc;
                if (const AbstractObject* obj = fnResult.memoryModel.findObject(loc)) {
                    oss << ": " << obj->name;
                }
            }
            oss << "}\n";
        }
    }

    return oss.str();
}

std::string formatSteensgaardFunction(const FunctionSteensgaardResult& fnResult,
                                      bool includeClassesAndConstraints) {
    std::ostringstream oss;
    oss << formatMemoryModel(fnResult.memoryModel, fnResult.functionName) << '\n';

    if (includeClassesAndConstraints) {
        oss << formatSteensgaardEquivalenceClasses(fnResult) << '\n';
    }

    oss << "Steensgaard Points-to Sets (unification, function-wide): "
        << fnResult.functionName << '\n';
    if (fnResult.functionWideState.pointerStates().empty()) {
        oss << "  (no pointers)\n";
    } else {
        for (const auto& [ptrId, state] : fnResult.functionWideState.pointerStates()) {
            oss << "  " << formatSteensgaardPointerName(ptrId, fnResult.memoryModel)
                << " [C" << fnResult.findEquivalenceClassId(ptrId) << "] -> "
                << formatPointerState(state, fnResult.memoryModel);
            if (!fnResult.isActiveAtExit(ptrId)) {
                oss << " [inactive-at-exit]";
            }
            oss << '\n';
        }
    }

    oss << "\nSolver Statistics: " << fnResult.functionName << '\n';
    oss << "  pointerNodes=" << fnResult.stats.pointerTargetNodes
        << ", concreteObjects=" << fnResult.stats.concreteObjectNodes
        << ", dsuNodes=" << fnResult.stats.totalDsuNodes
        << ", addressOf=" << fnResult.stats.addressOfConstraints
        << ", copy=" << fnResult.stats.copyConstraints
        << ", unionAttempts=" << fnResult.stats.unionAttempts
        << ", successfulUnions=" << fnResult.stats.successfulUnions
        << ", redundantUnions=" << fnResult.stats.redundantUnions
        << ", findOps=" << fnResult.stats.findOperations
        << ", equivClasses=" << fnResult.stats.equivalenceClassCount
        << ", maxClassSize=" << fnResult.stats.maxClassSize
        << ", facts=" << fnResult.stats.discoveredFacts << '\n';

    return oss.str();
}

std::string formatSteensgaardResult(const SteensgaardAnalysisResult& result,
                                    bool includeClassesAndConstraints) {
    std::ostringstream oss;
    for (std::size_t i = 0; i < result.functions.size(); ++i) {
        if (i > 0) {
            oss << '\n';
        }
        oss << formatSteensgaardFunction(result.functions[i], includeClassesAndConstraints);
    }
    return oss.str();
}

void printSteensgaardResult(const SteensgaardAnalysisResult& result,
                            std::ostream& os,
                            bool includeClassesAndConstraints) {
    os << formatSteensgaardResult(result, includeClassesAndConstraints);
}

} // namespace rkcc::alias
