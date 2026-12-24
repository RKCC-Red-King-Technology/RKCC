#include "andersen/andersen_validator.h"

#include "cfg/cfg_validator.h"

namespace rkcc::alias {

AndersenValidator::AndersenValidator(DiagnosticEngine& diagnostics) noexcept
    : diagnostics_(diagnostics) {}

bool AndersenValidator::validate(const AndersenAnalysisResult& result,
                                 const IRProgram& program,
                                 const CFGBuildResult& cfgResult) {
    if (!cfgResult.success()) {
        reportError("AND-007", "Cannot validate Andersen results against failed CFG build");
        return false;
    }
    if (result.functions.size() != program.functions.size()) {
        reportError("AND-007", "Andersen function count does not match IRProgram");
        return false;
    }

    bool valid = true;
    CFGValidator cfgValidator(diagnostics_);
    for (std::size_t i = 0; i < program.functions.size(); ++i) {
        const IRFunction& fn = program.functions[i];
        const FunctionAndersenResult& fnRes = result.functions[i];
        const ControlFlowGraph* cfg = cfgResult.findGraphForFunction(fn.name);
        if (cfg == nullptr || !cfgValidator.validate(*cfg, fn)) {
            reportError("AND-007", "Missing or mismatched CFG for function '" + fn.name + "'");
            valid = false;
            continue;
        }
        if (!validateFunction(fnRes, fn, *cfg)) {
            valid = false;
        }
    }
    return valid;
}

bool AndersenValidator::validateFunction(const FunctionAndersenResult& fnResult,
                                         const IRFunction& function,
                                         const ControlFlowGraph& cfg) {
    bool valid = true;

    if (fnResult.functionName.empty() || fnResult.functionName != function.name) {
        reportError("AND-007", "Andersen function name mismatch with IR function");
        valid = false;
    }

    // Validate all pointer identities and solved target sets
    for (const auto& [ptr, state] : fnResult.functionWideState.pointerStates()) {
        if (!ptr.isValid()) {
            reportError("AND-008", "Invalid PointerId 0 in Andersen solved state");
            valid = false;
            continue;
        }
        if (ptr.isSymbol()) {
            const IRSymbolInfo* sym = function.findSymbol(ptr.rawId);
            if (sym == nullptr || !sym->type.isPointer()) {
                reportError("AND-008",
                            "Andersen result references missing or non-pointer SymbolId " +
                                std::to_string(ptr.rawId));
                valid = false;
            }
        } else {
            const IRTempInfo* tmp = function.findTemporary(ptr.rawId);
            if (tmp == nullptr || !tmp->type.isPointer()) {
                reportError("AND-008",
                            "Andersen result references missing or non-pointer TempId " +
                                std::to_string(ptr.rawId));
                valid = false;
            }
        }

        const auto& elems = state.locations.elements();
        MemoryLocationId prev = kInvalidMemoryLocationId;
        for (MemoryLocationId loc : elems) {
            if (loc == kInvalidMemoryLocationId || loc <= prev) {
                reportError("AND-008",
                            "Andersen PointsToSet is unsorted, invalid, or contains duplicates");
                valid = false;
                break;
            }
            prev = loc;
            const AbstractObject* obj = fnResult.memoryModel.findObject(loc);
            if (obj == nullptr) {
                reportError("AND-008",
                            "Andersen target L" + std::to_string(loc) +
                                " does not belong to AbstractMemoryModel");
                valid = false;
            } else if (!obj->isSentinel() && !obj->type.isInt()) {
                reportError("AND-008",
                            "Andersen target L" + std::to_string(loc) + " is not an int object");
                valid = false;
            }
        }
    }

    // Verify extracted constraints obey CFG reachability, graph edges, and inclusion containment
    for (const InclusionConstraint& c : fnResult.constraints) {
        const BasicBlockId bb = cfg.findBlockForProgramPoint(c.programPoint);
        if (bb == kInvalidBasicBlockId || !cfg.isReachable(bb)) {
            reportError("AND-009",
                        "Constraint extracted from unreachable program point " +
                            std::to_string(c.programPoint),
                        c.range);
            valid = false;
        }

        const PointerState* dstState = fnResult.findPointerState(c.destination);
        if (dstState == nullptr) {
            reportError("AND-010",
                        "Constraint destination missing from solved Andersen state",
                        c.range);
            valid = false;
            continue;
        }

        if (c.kind == ConstraintKind::AddressOf) {
            if (!fnResult.memoryModel.isValidLocation(c.targetLocation) ||
                !dstState->locations.contains(c.targetLocation)) {
                reportError("AND-010",
                            "Solved Andersen state fails to satisfy AddressOf constraint",
                            c.range);
                valid = false;
            }
        } else {
            if (!fnResult.constraintGraph.hasEdge(c.sourcePointer, c.destination)) {
                reportError("AND-009",
                            "ConstraintGraph missing inclusion edge for Copy constraint",
                            c.range);
                valid = false;
            }
            const PointerState* srcState = fnResult.findPointerState(c.sourcePointer);
            if (srcState == nullptr) {
                reportError("AND-010",
                            "Copy constraint source missing from solved Andersen state",
                            c.range);
                valid = false;
                continue;
            }
            for (MemoryLocationId loc : srcState->locations.elements()) {
                if (!dstState->locations.contains(loc)) {
                    reportError("AND-010",
                                "Solved Andersen state fails Copy inclusion invariant",
                                c.range);
                    valid = false;
                    break;
                }
            }
        }
    }

    return valid;
}

void AndersenValidator::reportError(const std::string& code,
                                    const std::string& message,
                                    SourceRange range) {
    diagnostics_.reportError(code, CompilerPhase::PointsTo, message, range);
}

} // namespace rkcc::alias
