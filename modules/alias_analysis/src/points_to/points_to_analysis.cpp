#include "points_to/points_to_analysis.h"

#include "cfg/cfg_validator.h"
#include "ir/ir_validator.h"
#include "memory/memory_model_builder.h"
#include "points_to/points_to_validator.h"

#include <algorithm>
#include <unordered_map>
#include <unordered_set>
#include <vector>

namespace rkcc::alias {

namespace {

enum class VisitColor { Unvisited, Visiting, Visited };

bool hasCfgCycle(const ControlFlowGraph& cfg,
                 BasicBlockId nodeId,
                 std::unordered_map<BasicBlockId, VisitColor>& colors) {
    colors[nodeId] = VisitColor::Visiting;
    const BasicBlock* node = cfg.findBlock(nodeId);
    if (node != nullptr) {
        for (BasicBlockId succ : node->successors) {
            const auto it = colors.find(succ);
            const VisitColor color =
                it != colors.end() ? it->second : VisitColor::Unvisited;
            if (color == VisitColor::Visiting) {
                return true;
            }
            if (color == VisitColor::Unvisited && hasCfgCycle(cfg, succ, colors)) {
                return true;
            }
        }
    }
    colors[nodeId] = VisitColor::Visited;
    return false;
}

class ScopeTracker {
public:
    ScopeTracker(const IRFunction& fn,
                 const AbstractMemoryModel& model,
                 DiagnosticEngine& diagnostics)
        : fn_(fn), model_(model), diagnostics_(diagnostics) {}

    bool indexEvents() {
        const std::size_t maxBoundary = fn_.instructions.size();
        eventsAtBoundary_.assign(maxBoundary + 1, {});

        std::size_t prevBoundary = 0;
        for (const IRScopeEvent& ev : fn_.scopeEvents) {
            if (ev.instructionIndex > maxBoundary) {
                diagnostics_.reportError("PTA-007",
                                         CompilerPhase::PointsTo,
                                         "IRScopeEvent instructionIndex " +
                                             std::to_string(ev.instructionIndex) +
                                             " exceeds instruction count " +
                                             std::to_string(maxBoundary),
                                         ev.range);
                return false;
            }
            if (ev.instructionIndex < prevBoundary) {
                diagnostics_.reportError("PTA-007",
                                         CompilerPhase::PointsTo,
                                         "IRScopeEvent sequence is not monotonically non-decreasing",
                                         ev.range);
                return false;
            }
            prevBoundary = ev.instructionIndex;

            if (ev.kind == IRScopeEventKind::VariableDeclared &&
                model_.findLocationBySymbol(ev.symbolId) == kInvalidMemoryLocationId) {
                diagnostics_.reportError("PTA-007",
                                         CompilerPhase::PointsTo,
                                         "VariableDeclared references unmodeled SymbolId " +
                                             std::to_string(ev.symbolId),
                                         ev.range);
                return false;
            }

            eventsAtBoundary_[ev.instructionIndex].push_back(&ev);
        }
        return true;
    }

    void seedWithoutScopeEvents(PointsToState& state) {
        for (const AbstractObject& obj : model_.objects()) {
            if (obj.isSentinel()) {
                continue;
            }
            state.markLocationLive(obj.id);
            scopeLocations_[obj.scopeId].push_back(obj.id);
            if (obj.type.isPointer() && obj.symbolId != kInvalidSymbolId) {
                const PointerId ptr = PointerId::fromSymbol(obj.symbolId);
                state.setDeclaredUninitialized(ptr);
                scopePointers_[obj.scopeId].push_back(ptr);
            }
            if (std::find(activeScopes_.begin(), activeScopes_.end(), obj.scopeId) ==
                activeScopes_.end()) {
                activeScopes_.push_back(obj.scopeId);
            }
        }
    }

    void applyDeclarationsOnly(std::size_t boundaryIndex, PointsToState& state) {
        if (boundaryIndex >= eventsAtBoundary_.size()) {
            return;
        }
        for (const IRScopeEvent* ev : eventsAtBoundary_[boundaryIndex]) {
            applyNonExitEvent(*ev, state);
        }
    }

    void applyBoundary(std::size_t boundaryIndex, PointsToState& state) {
        if (boundaryIndex >= eventsAtBoundary_.size()) {
            return;
        }
        for (const IRScopeEvent* ev : eventsAtBoundary_[boundaryIndex]) {
            if (!applyNonExitEvent(*ev, state) && ev->kind == IRScopeEventKind::ScopeExit) {
                closeScope(ev->scopeId, state);
            }
        }
    }

    void closeRemainingScopes(std::size_t afterLastPoint, PointsToState& state) {
        for (std::size_t b = afterLastPoint; b < eventsAtBoundary_.size(); ++b) {
            for (const IRScopeEvent* ev : eventsAtBoundary_[b]) {
                if (ev->kind == IRScopeEventKind::ScopeExit) {
                    closeScope(ev->scopeId, state);
                }
            }
        }
        while (!activeScopes_.empty()) {
            const ScopeId scopeId = activeScopes_.back();
            closeScope(scopeId, state);
        }
    }

private:
    const IRFunction& fn_;
    const AbstractMemoryModel& model_;
    DiagnosticEngine& diagnostics_;
    std::vector<std::vector<const IRScopeEvent*>> eventsAtBoundary_;
    std::vector<ScopeId> activeScopes_;
    std::unordered_map<ScopeId, std::vector<MemoryLocationId>> scopeLocations_;
    std::unordered_map<ScopeId, std::vector<PointerId>> scopePointers_;

    bool applyNonExitEvent(const IRScopeEvent& ev, PointsToState& state) {
        if (ev.kind == IRScopeEventKind::ScopeEnter) {
            if (std::find(activeScopes_.begin(), activeScopes_.end(), ev.scopeId) ==
                activeScopes_.end()) {
                activeScopes_.push_back(ev.scopeId);
            }
            return true;
        }
        if (ev.kind == IRScopeEventKind::VariableDeclared) {
            const AbstractObject* obj = model_.findObjectBySymbol(ev.symbolId);
            if (obj == nullptr) {
                return true;
            }
            state.markLocationLive(obj->id);
            scopeLocations_[ev.scopeId].push_back(obj->id);
            if (obj->type.isPointer()) {
                const PointerId ptr = PointerId::fromSymbol(ev.symbolId);
                state.setDeclaredUninitialized(ptr);
                scopePointers_[ev.scopeId].push_back(ptr);
            }
            return true;
        }
        return false;
    }

    void closeScope(ScopeId scopeId, PointsToState& state) {
        const auto locIt = scopeLocations_.find(scopeId);
        if (locIt != scopeLocations_.end()) {
            for (MemoryLocationId loc : locIt->second) {
                state.markLocationExpired(loc);
            }
        }
        const auto ptrIt = scopePointers_.find(scopeId);
        if (ptrIt != scopePointers_.end()) {
            for (PointerId ptr : ptrIt->second) {
                state.deactivatePointer(ptr);
            }
        }
        activeScopes_.erase(
            std::remove(activeScopes_.begin(), activeScopes_.end(), scopeId),
            activeScopes_.end());
    }
};

} // namespace

PointsToAnalysis::PointsToAnalysis(DiagnosticEngine& diagnostics) noexcept
    : diagnostics_(diagnostics) {}

PointsToAnalysisResult PointsToAnalysis::analyze(const IRProgram& program,
                                                 const CFGBuildResult& cfgResult) {
    PointsToAnalysisResult result;

    if (!cfgResult.success()) {
        diagnostics_.reportError("PTA-001",
                                 CompilerPhase::PointsTo,
                                 "Cannot run points-to analysis on failed CFG build result",
                                 SourceRange{});
        return result;
    }

    IRValidator irValidator(diagnostics_);
    if (!irValidator.validate(program)) {
        diagnostics_.reportError("PTA-002",
                                 CompilerPhase::PointsTo,
                                 "Cannot run points-to analysis on invalid IR program",
                                 SourceRange{});
        return result;
    }

    if (program.functions.size() != cfgResult.graphs.size()) {
        diagnostics_.reportError("PTA-003",
                                 CompilerPhase::PointsTo,
                                 "Function count mismatch between IRProgram and CFGBuildResult",
                                 SourceRange{});
        return result;
    }

    CFGValidator cfgValidator(diagnostics_);
    result.functions.reserve(program.functions.size());

    for (const IRFunction& fn : program.functions) {
        const ControlFlowGraph* cfg = cfgResult.findGraphForFunction(fn.name);
        if (cfg == nullptr) {
            diagnostics_.reportError("PTA-003",
                                     CompilerPhase::PointsTo,
                                     "Missing CFG for IR function '" + fn.name + "'",
                                     SourceRange{});
            result.functions.clear();
            return result;
        }
        if (!cfgValidator.validate(*cfg, fn)) {
            diagnostics_.reportError("PTA-003",
                                     CompilerPhase::PointsTo,
                                     "CFG does not match IR function '" + fn.name + "'",
                                     SourceRange{});
            result.functions.clear();
            return result;
        }
        if (!verifyStraightLineCfg(*cfg)) {
            result.functions.clear();
            return result;
        }

        FunctionPointsToResult fnResult;
        if (!analyzeFunction(fn, *cfg, fnResult)) {
            result.functions.clear();
            return result;
        }
        result.functions.push_back(std::move(fnResult));
    }

    PointsToValidator resultValidator(diagnostics_);
    if (!resultValidator.validate(result, program, cfgResult)) {
        result.functions.clear();
        result.ok = false;
        return result;
    }

    result.ok = true;
    return result;
}

bool PointsToAnalysis::verifyStraightLineCfg(const ControlFlowGraph& cfg) {
    for (const BasicBlock& block : cfg.blocks()) {
        if (block.successors.size() > 1) {
            diagnostics_.reportError("PTA-004",
                                     CompilerPhase::PointsTo,
                                     "Unsupported branching control flow in basic block B" +
                                         std::to_string(block.id) + " of function '" +
                                         cfg.functionName() + "'",
                                     block.range);
            return false;
        }
        if (block.kind != BasicBlockKind::Exit && block.predecessors.size() > 1) {
            diagnostics_.reportError("PTA-004",
                                     CompilerPhase::PointsTo,
                                     "Unsupported merge control flow at basic block B" +
                                         std::to_string(block.id) + " of function '" +
                                         cfg.functionName() + "'",
                                     block.range);
            return false;
        }
    }

    std::unordered_map<BasicBlockId, VisitColor> colors;
    for (const BasicBlock& block : cfg.blocks()) {
        if (colors.find(block.id) == colors.end() && hasCfgCycle(cfg, block.id, colors)) {
            diagnostics_.reportError("PTA-004",
                                     CompilerPhase::PointsTo,
                                     "Unsupported cyclic control flow in function '" +
                                         cfg.functionName() + "'",
                                     block.range);
            return false;
        }
    }

    return true;
}

bool PointsToAnalysis::analyzeFunction(const IRFunction& function,
                                       const ControlFlowGraph& cfg,
                                       FunctionPointsToResult& outFunction) {
    outFunction.functionName = function.name;

    MemoryModelBuilder memBuilder(diagnostics_);
    if (!memBuilder.buildForFunction(function, outFunction.memoryModel)) {
        return false;
    }

    ScopeTracker scopeTracker(function, outFunction.memoryModel, diagnostics_);
    if (!scopeTracker.indexEvents()) {
        return false;
    }

    const std::size_t irCount = function.instructions.size();
    outFunction.snapshots.resize(irCount);
    for (std::size_t pt = 0; pt < irCount; ++pt) {
        outFunction.snapshots[pt].instructionId = function.instructions[pt].id;
        outFunction.snapshots[pt].programPoint = pt;
        outFunction.snapshots[pt].blockId = cfg.findBlockForProgramPoint(pt);
        outFunction.snapshots[pt].reachable = false;
    }

    PointsToState currentState;
    const bool useScopeEvents = !function.scopeEvents.empty();
    if (!useScopeEvents) {
        scopeTracker.seedWithoutScopeEvents(currentState);
    }

    std::unordered_set<BasicBlockId> visitedBlocks;
    BasicBlockId currentBlockId = cfg.entryBlockId();
    std::size_t lastExecutedBoundary = 0;

    while (currentBlockId != kInvalidBasicBlockId) {
        if (!visitedBlocks.insert(currentBlockId).second) {
            diagnostics_.reportError("PTA-004",
                                     CompilerPhase::PointsTo,
                                     "Cycle detected during straight-line CFG traversal",
                                     SourceRange{});
            return false;
        }

        const BasicBlock* block = cfg.findBlock(currentBlockId);
        if (block == nullptr) {
            diagnostics_.reportError("PTA-003",
                                     CompilerPhase::PointsTo,
                                     "Missing CFG block B" + std::to_string(currentBlockId),
                                     SourceRange{});
            return false;
        }

        if (block->kind == BasicBlockKind::Exit) {
            break;
        }

        if (block->kind == BasicBlockKind::Normal) {
            for (const ProgramPoint pt : block->programPoints) {
                const IRInstruction& inst = function.instructions[pt];

                if (useScopeEvents) {
                    scopeTracker.applyBoundary(pt, currentState);
                }

                ProgramPointState& snap = outFunction.snapshots[pt];
                snap.reachable = true;
                snap.before = currentState;

                switch (inst.opcode()) {
                    case IROpcode::Assign: {
                        const auto* p = inst.asAssign();
                        if (p == nullptr || !p->destination.type().isInt()) {
                            diagnostics_.reportError("PTA-005",
                                                     CompilerPhase::PointsTo,
                                                     "Unsupported non-integer Assign target",
                                                     inst.range);
                            return false;
                        }
                        break;
                    }

                    case IROpcode::AddressOf: {
                        const auto* p = inst.asAddressOf();
                        const auto dstPtr = p != nullptr
                                                ? PointerId::fromOperand(p->destination)
                                                : std::nullopt;
                        if (p == nullptr || !dstPtr.has_value() || !p->object.type.isInt()) {
                            diagnostics_.reportError("PTA-005",
                                                     CompilerPhase::PointsTo,
                                                     "Invalid AddressOf operands in points-to analysis",
                                                     inst.range);
                            return false;
                        }
                        const MemoryLocationId targetLoc =
                            outFunction.memoryModel.findLocationBySymbol(p->object.id);
                        if (targetLoc == kInvalidMemoryLocationId) {
                            diagnostics_.reportError("PTA-005",
                                                     CompilerPhase::PointsTo,
                                                     "AddressOf target SymbolId " +
                                                         std::to_string(p->object.id) +
                                                         " has no abstract memory object",
                                                     inst.range);
                            return false;
                        }
                        PointerState nextState = PointerState::makeSingleton(targetLoc);
                        if (currentState.hasExpiredLocation(targetLoc)) {
                            nextState.mayPointToExpired = true;
                        }
                        currentState.assignState(*dstPtr, nextState);
                        break;
                    }

                    case IROpcode::Copy: {
                        const auto* p = inst.asCopy();
                        if (p == nullptr) {
                            return false;
                        }
                        if (p->destination.type().isPointer() || p->source.type().isPointer()) {
                            const auto dstPtr = PointerId::fromOperand(p->destination);
                            const auto srcPtr = PointerId::fromOperand(p->source);
                            if (!dstPtr.has_value() || !srcPtr.has_value()) {
                                diagnostics_.reportError("PTA-005",
                                                         CompilerPhase::PointsTo,
                                                         "Unsupported pointer Copy operand",
                                                         inst.range);
                                return false;
                            }
                            PointerState copied = currentState.pointerStateOrUndeclared(*srcPtr);
                            if (!copied.declared) {
                                copied.declared = true;
                                copied.mayBeUnknown = true;
                                diagnostics_.reportWarning("PTA-006",
                                                           CompilerPhase::PointsTo,
                                                           "Copying from undeclared pointer identity",
                                                           inst.range);
                            } else if (copied.mayBeUninitialized) {
                                diagnostics_.reportWarning("PTA-008",
                                                           CompilerPhase::PointsTo,
                                                           "Copying potentially uninitialized pointer",
                                                           inst.range);
                            }
                            currentState.assignState(*dstPtr, copied);
                        }
                        break;
                    }

                    case IROpcode::Load: {
                        const auto* p = inst.asLoad();
                        const auto srcPtr = p != nullptr
                                                ? PointerId::fromOperand(p->pointer)
                                                : std::nullopt;
                        if (p == nullptr || !p->destination.type().isInt() || !srcPtr.has_value()) {
                            diagnostics_.reportError("PTA-005",
                                                     CompilerPhase::PointsTo,
                                                     "Unsupported Load operand types in Tier 1",
                                                     inst.range);
                            return false;
                        }
                        const PointerState srcState = currentState.pointerStateOrUndeclared(*srcPtr);
                        if (srcState.hasUncertainty()) {
                            diagnostics_.reportWarning(
                                "PTA-008",
                                CompilerPhase::PointsTo,
                                "Dereference Load uses pointer with conservative uncertainty",
                                inst.range);
                        }
                        break;
                    }

                    case IROpcode::Store: {
                        const auto* p = inst.asStore();
                        const auto dstPtr = p != nullptr
                                                ? PointerId::fromOperand(p->pointer)
                                                : std::nullopt;
                        if (p == nullptr || !p->value.type().isInt() || !dstPtr.has_value()) {
                            diagnostics_.reportError("PTA-005",
                                                     CompilerPhase::PointsTo,
                                                     "Unsupported Store operand types in Tier 1",
                                                     inst.range);
                            return false;
                        }
                        const PointerState dstState = currentState.pointerStateOrUndeclared(*dstPtr);
                        if (dstState.hasUncertainty()) {
                            diagnostics_.reportWarning(
                                "PTA-008",
                                CompilerPhase::PointsTo,
                                "Dereference Store uses pointer with conservative uncertainty",
                                inst.range);
                        }
                        break;
                    }

                    case IROpcode::BinaryOp: {
                        const auto* p = inst.asBinaryOp();
                        if (p == nullptr || !p->destination.type().isInt() ||
                            !p->lhs.type().isInt() || !p->rhs.type().isInt()) {
                            diagnostics_.reportError("PTA-005",
                                                     CompilerPhase::PointsTo,
                                                     "Unsupported non-integer BinaryOp",
                                                     inst.range);
                            return false;
                        }
                        break;
                    }

                    case IROpcode::UnaryOp: {
                        const auto* p = inst.asUnaryOp();
                        if (p == nullptr || !p->destination.type().isInt() ||
                            !p->operand.type().isInt()) {
                            diagnostics_.reportError("PTA-005",
                                                     CompilerPhase::PointsTo,
                                                     "Unsupported non-integer UnaryOp",
                                                     inst.range);
                            return false;
                        }
                        break;
                    }

                    case IROpcode::Return:
                        break;
                }

                snap.after = currentState;
                outFunction.lastReachableState = currentState;
                lastExecutedBoundary = pt + 1;
            }
        }

        if (block->successors.empty()) {
            break;
        }
        currentBlockId = block->successors.front();
    }

    if (irCount == 0 && useScopeEvents) {
        scopeTracker.applyDeclarationsOnly(0, currentState);
        outFunction.lastReachableState = currentState;
    }

    PointsToState exitState = currentState;
    if (useScopeEvents) {
        scopeTracker.closeRemainingScopes(lastExecutedBoundary, exitState);
    }
    outFunction.exitState = std::move(exitState);

    return true;
}

} // namespace rkcc::alias
