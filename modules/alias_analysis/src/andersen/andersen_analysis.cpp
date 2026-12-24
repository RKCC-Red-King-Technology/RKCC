#include "andersen/andersen_analysis.h"

#include "andersen/andersen_solver.h"
#include "andersen/andersen_validator.h"
#include "andersen/constraint_builder.h"
#include "cfg/cfg_validator.h"
#include "ir/ir_validator.h"
#include "points_to/flow_insensitive_overlay.h"
#include "points_to/points_to_analysis.h"

namespace rkcc::alias {

AndersenAnalysis::AndersenAnalysis(DiagnosticEngine& diagnostics) noexcept
    : diagnostics_(diagnostics) {}

AndersenAnalysisResult AndersenAnalysis::analyze(const IRProgram& program,
                                               const CFGBuildResult& cfgResult) {
    AndersenAnalysisResult result;

    if (!cfgResult.success()) {
        diagnostics_.reportError("AND-005",
                                 CompilerPhase::PointsTo,
                                 "Cannot run Andersen analysis on failed CFG build result",
                                 SourceRange{});
        return result;
    }

    IRValidator irValidator(diagnostics_);
    if (!irValidator.validate(program)) {
        diagnostics_.reportError("AND-005",
                                 CompilerPhase::PointsTo,
                                 "Cannot run Andersen analysis on invalid IR program",
                                 SourceRange{});
        return result;
    }

    if (program.functions.size() != cfgResult.graphs.size()) {
        diagnostics_.reportError("AND-005",
                                 CompilerPhase::PointsTo,
                                 "Function count mismatch between IRProgram and CFGBuildResult",
                                 SourceRange{});
        return result;
    }

    CFGValidator cfgValidator(diagnostics_);
    for (const IRFunction& fn : program.functions) {
        const ControlFlowGraph* cfg = cfgResult.findGraphForFunction(fn.name);
        if (cfg == nullptr || !cfgValidator.validate(*cfg, fn)) {
            diagnostics_.reportError("AND-005",
                                     CompilerPhase::PointsTo,
                                     "CFG does not match IR function '" + fn.name + "'",
                                     SourceRange{});
            return result;
        }
    }

    // Reuse Sequential Analysis strictly as an independent validity & lifetime
    // evidence layer (uninitialized reads, scope exits, expired locations).
    // Its strong-update points-to sets NEVER replace Andersen's solved sets.
    PointsToAnalysis seqEngine(diagnostics_);
    const PointsToAnalysisResult seqValidityResult = seqEngine.analyze(program, cfgResult);
    if (!seqValidityResult.success()) {
        diagnostics_.reportError("AND-005",
                                 CompilerPhase::PointsTo,
                                 "Sequential validity layer failed during Andersen analysis",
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

        FunctionAndersenResult fnRes;
        if (!analyzeFunction(fn, *cfg, *seqFn, fnRes)) {
            result.functions.clear();
            return result;
        }

        result.totalStats.pointerNodes += fnRes.stats.pointerNodes;
        result.totalStats.memoryObjects += fnRes.stats.memoryObjects;
        result.totalStats.addressOfConstraints += fnRes.stats.addressOfConstraints;
        result.totalStats.copyConstraints += fnRes.stats.copyConstraints;
        result.totalStats.uniqueEdges += fnRes.stats.uniqueEdges;
        result.totalStats.discoveredFacts += fnRes.stats.discoveredFacts;
        result.totalStats.worklistPops += fnRes.stats.worklistPops;
        result.totalStats.successfulPropagations += fnRes.stats.successfulPropagations;
        result.totalStats.duplicatePropagations += fnRes.stats.duplicatePropagations;
        result.functions.push_back(std::move(fnRes));
    }

    AndersenValidator validator(diagnostics_);
    if (!validator.validate(result, program, cfgResult)) {
        result.functions.clear();
        result.ok = false;
        return result;
    }

    result.ok = true;
    return result;
}

bool AndersenAnalysis::analyzeFunction(const IRFunction& function,
                                       const ControlFlowGraph& cfg,
                                       const FunctionPointsToResult& seqValidity,
                                       FunctionAndersenResult& outFunction) {
    outFunction.functionName = function.name;
    outFunction.memoryModel = seqValidity.memoryModel;

    ExtractedConstraints extracted;
    ConstraintBuilder builder(diagnostics_);
    if (!builder.buildForFunction(function, cfg, outFunction.memoryModel, extracted)) {
        return false;
    }

    outFunction.constraints = std::move(extracted.constraints);
    outFunction.constraintGraph = ConstraintGraph::buildFromConstraints(
        extracted.pointerNodes, outFunction.constraints);

    AndersenSolvedState solved;
    AndersenSolver solver(diagnostics_);
    if (!solver.solve(outFunction.constraintGraph,
                      outFunction.constraints,
                      &outFunction.memoryModel,
                      solved)) {
        return false;
    }
    outFunction.stats = solved.stats;

    detail::applyFlowInsensitiveValidityOverlay(seqValidity,
                                                solved.pointsToSets,
                                                outFunction.functionWideState,
                                                outFunction.pointerActiveAtExit,
                                                outFunction.pointerHasDefiniteValidity);

    return true;
}

} // namespace rkcc::alias
