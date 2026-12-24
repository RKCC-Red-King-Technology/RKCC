#include "steensgaard/steensgaard_validator.h"

#include "cfg/cfg_validator.h"

#include <unordered_map>
#include <unordered_set>

namespace rkcc::alias {

SteensgaardValidator::SteensgaardValidator(DiagnosticEngine& diagnostics) noexcept
    : diagnostics_(diagnostics) {}

bool SteensgaardValidator::validate(const SteensgaardAnalysisResult& result,
                                    const IRProgram& program,
                                    const CFGBuildResult& cfgResult) {
    if (!cfgResult.success()) {
        reportError("STE-007", "Cannot validate Steensgaard results against failed CFG build");
        return false;
    }
    if (result.functions.size() != program.functions.size()) {
        reportError("STE-007", "Steensgaard function count does not match IRProgram");
        return false;
    }

    bool valid = true;
    CFGValidator cfgValidator(diagnostics_);
    for (std::size_t i = 0; i < program.functions.size(); ++i) {
        const IRFunction& fn = program.functions[i];
        const FunctionSteensgaardResult& fnRes = result.functions[i];
        const ControlFlowGraph* cfg = cfgResult.findGraphForFunction(fn.name);
        if (cfg == nullptr || !cfgValidator.validate(*cfg, fn)) {
            reportError("STE-007", "Missing or mismatched CFG for function '" + fn.name + "'");
            valid = false;
            continue;
        }
        if (!validateFunction(fnRes, fn, *cfg)) {
            valid = false;
        }
    }
    return valid;
}

bool SteensgaardValidator::validateFunction(const FunctionSteensgaardResult& fnResult,
                                            const IRFunction& function,
                                            const ControlFlowGraph& cfg) {
    bool valid = true;

    if (fnResult.functionName.empty() || fnResult.functionName != function.name) {
        reportError("STE-007", "Steensgaard function name mismatch with IR function");
        valid = false;
    }

    std::unordered_map<std::uint32_t, const EquivalenceClassInfo*> classById;
    std::unordered_set<MemoryLocationId> seenConcreteInClasses;
    std::uint32_t expectedClassId = 1;

    for (const EquivalenceClassInfo& cls : fnResult.equivalenceClasses) {
        if (cls.classId != expectedClassId++) {
            reportError("STE-008", "Equivalence classes are not canonically numbered from 1");
            valid = false;
        }
        classById[cls.classId] = &cls;

        if (cls.pointers.empty()) {
            reportError("STE-008", "Normalized pointer equivalence class must contain >= 1 pointer");
            valid = false;
        }

        for (std::size_t i = 0; i < cls.pointers.size(); ++i) {
            const PointerId ptr = cls.pointers[i];
            if (!ptr.isValid()) {
                reportError("STE-008", "Invalid PointerId 0 in equivalence class");
                valid = false;
            }
            if (i > 0 && !(cls.pointers[i - 1] < ptr)) {
                reportError("STE-008", "Pointers within equivalence class are unsorted or duplicated");
                valid = false;
            }
            if (fnResult.findEquivalenceClassId(ptr) != cls.classId) {
                reportError("STE-008", "pointerToClassId lookup mismatch");
                valid = false;
            }
        }

        for (std::size_t i = 0; i < cls.concreteTargets.size(); ++i) {
            const MemoryLocationId loc = cls.concreteTargets[i];
            if (loc == kInvalidMemoryLocationId || (i > 0 && cls.concreteTargets[i - 1] >= loc)) {
                reportError("STE-008", "Targets in equivalence class are unsorted, invalid, or duplicate");
                valid = false;
            }
            if (!seenConcreteInClasses.insert(loc).second) {
                reportError("STE-008", "Concrete target L" + std::to_string(loc) + " appears in multiple classes");
                valid = false;
            }
            const AbstractObject* obj = fnResult.memoryModel.findObject(loc);
            if (obj == nullptr || obj->isPointerStorage() || (!obj->isSentinel() && !obj->type.isInt())) {
                reportError("STE-008",
                            "Equivalence class target L" + std::to_string(loc) +
                                " is missing, pointer-storage, or non-scalar");
                valid = false;
            }
        }
    }

    for (const auto& [ptr, state] : fnResult.functionWideState.pointerStates()) {
        if (!ptr.isValid()) {
            reportError("STE-008", "Invalid PointerId 0 in functionWideState");
            valid = false;
            continue;
        }
        if (ptr.isSymbol()) {
            const IRSymbolInfo* sym = function.findSymbol(ptr.rawId);
            if (sym == nullptr || !sym->type.isPointer()) {
                reportError("STE-008", "Steensgaard state references non-pointer SymbolId");
                valid = false;
            }
        } else {
            const IRTempInfo* tmp = function.findTemporary(ptr.rawId);
            if (tmp == nullptr || !tmp->type.isPointer()) {
                reportError("STE-008", "Steensgaard state references non-pointer TempId");
                valid = false;
            }
        }

        const std::uint32_t classId = fnResult.findEquivalenceClassId(ptr);
        const auto clsIt = classById.find(classId);
        if (clsIt == classById.end()) {
            reportError("STE-008", "Pointer missing from normalized equivalence classes");
            valid = false;
            continue;
        }

        PointsToSet expectedSet;
        for (MemoryLocationId loc : clsIt->second->concreteTargets) {
            expectedSet.insert(loc);
        }
        if (state.locations != expectedSet) {
            reportError("STE-010",
                        "Expanded pointer target set does not match its equivalence class targets");
            valid = false;
        }
    }

    for (const InclusionConstraint& c : fnResult.constraints) {
        const BasicBlockId bb = cfg.findBlockForProgramPoint(c.programPoint);
        if (bb == kInvalidBasicBlockId || !cfg.isReachable(bb)) {
            reportError("STE-009",
                        "Constraint extracted from unreachable program point " +
                            std::to_string(c.programPoint),
                        c.range);
            valid = false;
        }

        const std::uint32_t dstClass = fnResult.findEquivalenceClassId(c.destination);
        if (dstClass == 0) {
            reportError("STE-010", "Constraint destination has no equivalence class", c.range);
            valid = false;
            continue;
        }

        if (c.kind == ConstraintKind::AddressOf) {
            const PointerState* dstState = fnResult.findPointerState(c.destination);
            if (dstState == nullptr || !dstState->locations.contains(c.targetLocation)) {
                reportError("STE-010", "AddressOf target missing from unified target class", c.range);
                valid = false;
            }
        } else {
            const std::uint32_t srcClass = fnResult.findEquivalenceClassId(c.sourcePointer);
            if (srcClass == 0 || srcClass != dstClass) {
                reportError("STE-010",
                            "Copy constraint pointers were not unified into the same equivalence class",
                            c.range);
                valid = false;
            }
        }
    }

    return valid;
}

void SteensgaardValidator::reportError(const std::string& code,
                                       const std::string& message,
                                       SourceRange range) {
    diagnostics_.reportError(code, CompilerPhase::PointsTo, message, range);
}

} // namespace rkcc::alias
