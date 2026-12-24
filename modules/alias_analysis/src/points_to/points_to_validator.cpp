#include "points_to/points_to_validator.h"

#include "cfg/cfg_validator.h"

#include <unordered_set>

namespace rkcc::alias {

PointsToValidator::PointsToValidator(DiagnosticEngine& diagnostics) noexcept
    : diagnostics_(diagnostics) {}

bool PointsToValidator::validate(const PointsToAnalysisResult& result,
                                 const IRProgram& program,
                                 const CFGBuildResult& cfgResult) {
    bool valid = true;

    if (!cfgResult.success()) {
        reportError("PTA-001", "Cannot validate points-to results against failed CFG build");
        return false;
    }

    if (result.functions.size() != program.functions.size()) {
        reportError("PTA-009",
                    "PointsToAnalysisResult function count does not match IRProgram");
        return false;
    }

    CFGValidator cfgValidator(diagnostics_);
    for (std::size_t i = 0; i < program.functions.size(); ++i) {
        const IRFunction& fn = program.functions[i];
        const FunctionPointsToResult& fnRes = result.functions[i];
        const ControlFlowGraph* cfg = cfgResult.findGraphForFunction(fn.name);
        if (cfg == nullptr || !cfgValidator.validate(*cfg, fn)) {
            reportError("PTA-003",
                        "Missing or mismatched CFG while validating points-to result for '" +
                            fn.name + "'");
            valid = false;
            continue;
        }
        if (!validateFunction(fnRes, fn, *cfg)) {
            valid = false;
        }
    }

    return valid;
}

bool PointsToValidator::validateFunction(const FunctionPointsToResult& fnResult,
                                         const IRFunction& function,
                                         const ControlFlowGraph& cfg) {
    bool valid = true;

    if (fnResult.functionName.empty() || fnResult.functionName != function.name) {
        reportError("PTA-009",
                    "FunctionPointsToResult name '" + fnResult.functionName +
                        "' does not match IR function '" + function.name + "'");
        valid = false;
    }

    if (!validateMemoryModel(fnResult.memoryModel, function)) {
        valid = false;
    }

    if (fnResult.snapshots.size() != function.instructions.size()) {
        reportError("PTA-009",
                    "Snapshot vector size does not match IR instruction count in '" +
                        function.name + "'");
        return false;
    }

    for (std::size_t pt = 0; pt < function.instructions.size(); ++pt) {
        const IRInstruction& inst = function.instructions[pt];
        const ProgramPointState& snap = fnResult.snapshots[pt];

        if (snap.instructionId != inst.id || snap.programPoint != pt) {
            reportError("PTA-009",
                        "Snapshot identity mismatch at program point " + std::to_string(pt),
                        inst.range);
            valid = false;
        }

        const BasicBlockId expectedBlock = cfg.findBlockForProgramPoint(pt);
        if (snap.blockId != expectedBlock) {
            reportError("PTA-009",
                        "Snapshot blockId mismatch at program point " + std::to_string(pt),
                        inst.range);
            valid = false;
        }

        const bool expectedReachable = cfg.isReachable(expectedBlock);
        if (snap.reachable != expectedReachable) {
            reportError("PTA-011",
                        "Snapshot reachability disagrees with CFG at program point " +
                            std::to_string(pt),
                        inst.range);
            valid = false;
        }

        if (!snap.reachable) {
            if (!snap.before.empty() || !snap.after.empty() ||
                !snap.before.locationLiveness().empty() ||
                !snap.after.locationLiveness().empty()) {
                reportError("PTA-011",
                            "Unreachable instruction #" + std::to_string(inst.id) +
                                " must not contain executed points-to snapshots",
                            inst.range);
                valid = false;
            }
            continue;
        }

        if (!validateState(snap.before, fnResult.memoryModel, function) ||
            !validateState(snap.after, fnResult.memoryModel, function)) {
            valid = false;
        }
    }

    if (!validateState(fnResult.lastReachableState, fnResult.memoryModel, function)) {
        valid = false;
    }
    if (!validateState(fnResult.exitState, fnResult.memoryModel, function)) {
        valid = false;
    }

    return valid;
}

bool PointsToValidator::validateMemoryModel(const AbstractMemoryModel& model,
                                            const IRFunction& function) {
    bool valid = true;
    std::unordered_set<MemoryLocationId> seenLocations;
    std::unordered_set<SymbolId> seenSymbols;

    for (const AbstractObject& obj : model.objects()) {
        if (!obj.isValid()) {
            reportError("PTA-010",
                        "AbstractMemoryModel contains invalid MemoryLocationId 0",
                        obj.declarationRange);
            valid = false;
            continue;
        }
        if (!seenLocations.insert(obj.id).second) {
            reportError("PTA-010",
                        "Duplicate MemoryLocationId L" + std::to_string(obj.id),
                        obj.declarationRange);
            valid = false;
        }
        if (model.findObject(obj.id) != &obj) {
            reportError("PTA-010",
                        "AbstractMemoryModel lookup index corrupted for L" +
                            std::to_string(obj.id),
                        obj.declarationRange);
            valid = false;
        }
        if (obj.symbolId != kInvalidSymbolId) {
            if (!seenSymbols.insert(obj.symbolId).second) {
                reportError("PTA-010",
                            "Duplicate SymbolId " + std::to_string(obj.symbolId) +
                                " in AbstractMemoryModel",
                            obj.declarationRange);
                valid = false;
            }
            if (model.findLocationBySymbol(obj.symbolId) != obj.id) {
                reportError("PTA-010",
                            "Symbol-to-location lookup mismatch for SymbolId " +
                                std::to_string(obj.symbolId),
                            obj.declarationRange);
                valid = false;
            }
        }
    }

    for (const IRSymbolInfo& sym : function.symbols) {
        const AbstractObject* obj = model.findObjectBySymbol(sym.id);
        if (obj == nullptr) {
            reportError("PTA-010",
                        "Missing AbstractObject for IR symbol '" + sym.name + "'",
                        sym.declarationRange);
            valid = false;
            continue;
        }
        if (obj->type != sym.type || obj->scopeId != sym.scopeId || obj->name != sym.name) {
            reportError("PTA-010",
                        "AbstractObject metadata mismatch for symbol '" + sym.name + "'",
                        sym.declarationRange);
            valid = false;
        }
    }

    return valid;
}

bool PointsToValidator::validateState(const PointsToState& state,
                                      const AbstractMemoryModel& model,
                                      const IRFunction& function) {
    bool valid = true;

    for (const auto& [loc, _live] : state.locationLiveness()) {
        (void)_live;
        if (!model.isValidLocation(loc)) {
            reportError("PTA-013",
                        "PointsToState references unknown MemoryLocationId L" +
                            std::to_string(loc));
            valid = false;
        }
    }

    for (const auto& [ptr, ptrState] : state.pointerStates()) {
        if (!ptr.isValid()) {
            reportError("PTA-012", "PointsToState contains invalid PointerId 0");
            valid = false;
            continue;
        }

        if (ptr.isSymbol()) {
            const IRSymbolInfo* sym = function.findSymbol(ptr.rawId);
            if (sym == nullptr || !sym->type.isPointer()) {
                reportError("PTA-012",
                            "PointerId references missing or non-pointer SymbolId " +
                                std::to_string(ptr.rawId));
                valid = false;
            }
        } else {
            const IRTempInfo* tmp = function.findTemporary(ptr.rawId);
            if (tmp == nullptr || !tmp->type.isPointer()) {
                reportError("PTA-012",
                            "PointerId references missing or non-pointer TempId " +
                                std::to_string(ptr.rawId));
                valid = false;
            }
        }

        if (!ptrState.declared && !ptrState.locations.empty()) {
            reportError("PTA-014", "Undeclared pointer state has non-empty target locations");
            valid = false;
        }

        const auto& elems = ptrState.locations.elements();
        MemoryLocationId prev = kInvalidMemoryLocationId;
        for (MemoryLocationId loc : elems) {
            if (loc == kInvalidMemoryLocationId || loc <= prev) {
                reportError("PTA-013",
                            "PointsToSet contains invalid, duplicate, or unsorted location");
                valid = false;
                break;
            }
            prev = loc;

            const AbstractObject* obj = model.findObject(loc);
            if (obj == nullptr) {
                reportError("PTA-013",
                            "PointsToSet targets nonexistent MemoryLocationId L" +
                                std::to_string(loc));
                valid = false;
                continue;
            }
            if (!obj->isSentinel() && !obj->type.isInt()) {
                reportError("PTA-013",
                            "Tier-1 int* points to incompatible non-int target L" +
                                std::to_string(loc));
                valid = false;
            }
            if (state.hasExpiredLocation(loc) && !ptrState.mayPointToExpired) {
                reportError("PTA-014",
                            "Pointer references expired location L" + std::to_string(loc) +
                                " without mayPointToExpired uncertainty flag");
                valid = false;
            }
        }
    }

    return valid;
}

void PointsToValidator::reportError(const std::string& code,
                                    const std::string& message,
                                    SourceRange range) {
    diagnostics_.reportError(code, CompilerPhase::PointsTo, message, range);
}

} // namespace rkcc::alias
