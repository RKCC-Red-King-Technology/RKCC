#include "steensgaard/steensgaard_analysis.h"

#include "andersen/constraint_builder.h"
#include "cfg/cfg_validator.h"
#include "ir/ir_validator.h"
#include "points_to/flow_insensitive_overlay.h"
#include "points_to/points_to_analysis.h"
#include "steensgaard/steensgaard_solver.h"
#include "steensgaard/steensgaard_validator.h"

#include <vector>

namespace rkcc::alias {

SteensgaardAnalysis::SteensgaardAnalysis(DiagnosticEngine& diagnostics) noexcept
    : diagnostics_(diagnostics) {}

SteensgaardAnalysisResult SteensgaardAnalysis::analyze(const IRProgram& program,
                                                     const CFGBuildResult& cfgResult) {
    SteensgaardAnalysisResult result;

    if (!cfgResult.success()) {
        diagnostics_.reportError("STE-005",
                                 CompilerPhase::PointsTo,
                                 "Cannot run Steensgaard analysis on failed CFG build result",
                                 SourceRange{});
        return result;
    }

    IRValidator irValidator(diagnostics_);
    if (!irValidator.validate(program)) {
        diagnostics_.reportError("STE-005",
                                 CompilerPhase::PointsTo,
                                 "Cannot run Steensgaard analysis on invalid IR program",
                                 SourceRange{});
        return result;
    }

    if (program.functions.size() != cfgResult.graphs.size()) {
        diagnostics_.reportError("STE-005",
                                 CompilerPhase::PointsTo,
                                 "Function count mismatch between IRProgram and CFGBuildResult",
                                 SourceRange{});
        return result;
    }

    CFGValidator cfgValidator(diagnostics_);
    for (const IRFunction& fn : program.functions) {
        const ControlFlowGraph* cfg = cfgResult.findGraphForFunction(fn.name);
        if (cfg == nullptr || !cfgValidator.validate(*cfg, fn)) {
            diagnostics_.reportError("STE-005",
                                     CompilerPhase::PointsTo,
                                     "CFG does not match IR function '" + fn.name + "'",
                                     SourceRange{});
            return result;
        }
    }

    PointsToAnalysis seqEngine(diagnostics_);
    const PointsToAnalysisResult seqValidityResult = seqEngine.analyze(program, cfgResult);
    if (!seqValidityResult.success()) {
        diagnostics_.reportError("STE-005",
                                 CompilerPhase::PointsTo,
                                 "Sequential validity layer failed during Steensgaard analysis",
                                 SourceRange{});
        return result;
    }

    result.functions.reserve(program.functions.size());
    for (const IRFunction& fn : program.functions) {
        const ControlFlowGraph* cfg = cfgResult.findGraphForFunction(fn.name);
        const FunctionPointsToResult* seqFn = seqValidityResult.findFunction(fn.name);
        if (cfg == nullptr || seqFn == nullptr) {
            result.functions.clear();
            return result;
        }

        FunctionSteensgaardResult fnRes;
        if (!analyzeFunction(fn, *cfg, *seqFn, fnRes)) {
            result.functions.clear();
            return result;
        }

        result.totalStats.pointerTargetNodes += fnRes.stats.pointerTargetNodes;
        result.totalStats.concreteObjectNodes += fnRes.stats.concreteObjectNodes;
        result.totalStats.totalDsuNodes += fnRes.stats.totalDsuNodes;
        result.totalStats.addressOfConstraints += fnRes.stats.addressOfConstraints;
        result.totalStats.copyConstraints += fnRes.stats.copyConstraints;
        result.totalStats.unionAttempts += fnRes.stats.unionAttempts;
        result.totalStats.successfulUnions += fnRes.stats.successfulUnions;
        result.totalStats.redundantUnions += fnRes.stats.redundantUnions;
        result.totalStats.findOperations += fnRes.stats.findOperations;
        result.totalStats.equivalenceClassCount += fnRes.stats.equivalenceClassCount;
        if (fnRes.stats.maxClassSize > result.totalStats.maxClassSize) {
            result.totalStats.maxClassSize = fnRes.stats.maxClassSize;
        }
        result.totalStats.discoveredFacts += fnRes.stats.discoveredFacts;
        result.functions.push_back(std::move(fnRes));
    }

    SteensgaardValidator validator(diagnostics_);
    if (!validator.validate(result, program, cfgResult)) {
        result.functions.clear();
        result.ok = false;
        return result;
    }

    result.ok = true;
    return result;
}

bool SteensgaardAnalysis::analyzeFunction(const IRFunction& function,
                                          const ControlFlowGraph& cfg,
                                          const FunctionPointsToResult& seqValidity,
                                          FunctionSteensgaardResult& outFunction) {
    outFunction.functionName = function.name;
    outFunction.memoryModel = seqValidity.memoryModel;

    ExtractedConstraints extracted;
    ConstraintBuilder builder(diagnostics_);
    if (!builder.buildForFunction(function, cfg, outFunction.memoryModel, extracted)) {
        return false;
    }
    outFunction.constraints = std::move(extracted.constraints);

    // Seed only concrete pointable objects (non-pointer variables / sentinels),
    // keeping pointer variable storage slots separate from target abstractions.
    std::vector<MemoryLocationId> concreteObjects;
    concreteObjects.reserve(outFunction.memoryModel.size());
    for (const AbstractObject& obj : outFunction.memoryModel.objects()) {
        if (!obj.isPointerStorage() && (obj.isSentinel() || obj.type.isInt())) {
            concreteObjects.push_back(obj.id);
        }
    }

    SteensgaardSolvedState solved;
    SteensgaardSolver solver(diagnostics_);
    if (!solver.solve(extracted.pointerNodes,
                      concreteObjects,
                      outFunction.constraints,
                      &outFunction.memoryModel,
                      solved)) {
        return false;
    }

    outFunction.equivalenceClasses = std::move(solved.equivalenceClasses);
    outFunction.pointerToClassId = std::move(solved.pointerToClassId);
    outFunction.stats = solved.stats;

    detail::applyFlowInsensitiveValidityOverlay(seqValidity,
                                                solved.expandedPointsToSets,
                                                outFunction.functionWideState,
                                                outFunction.pointerActiveAtExit,
                                                outFunction.pointerHasDefiniteValidity);
    return true;
}

} // namespace rkcc::alias
