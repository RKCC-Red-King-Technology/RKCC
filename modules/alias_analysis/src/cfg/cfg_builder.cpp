#include "cfg/cfg_builder.h"

#include "cfg/cfg_validator.h"
#include "ir/ir_validator.h"

#include <queue>
#include <unordered_set>
#include <utility>
#include <vector>

namespace rkcc::alias {

namespace {

bool hasSourceRange(const SourceRange& range) noexcept {
    return !range.begin.file.empty();
}

SourceRange mergeSourceRanges(const SourceRange& first, const SourceRange& last) {
    if (!hasSourceRange(first)) {
        return last;
    }
    if (!hasSourceRange(last)) {
        return first;
    }
    if (first.begin.file == last.end.file) {
        return SourceRange{first.begin, last.end};
    }
    return first;
}

} // namespace

CFGBuilder::CFGBuilder(DiagnosticEngine& diagnostics) noexcept
    : diagnostics_(diagnostics) {}

CFGBuildResult CFGBuilder::build(const IRGenerationResult& irResult) {
    CFGBuildResult result;
    if (!irResult.success()) {
        diagnostics_.reportError("CFG-001",
                                 CompilerPhase::CFG,
                                 "Cannot construct CFG from failed IR generation result",
                                 SourceRange{});
        return result;
    }
    return build(*irResult.program);
}

CFGBuildResult CFGBuilder::build(const IRProgram& program) {
    CFGBuildResult result;

    IRValidator irValidator(diagnostics_);
    if (!irValidator.validate(program)) {
        diagnostics_.reportError("CFG-002",
                                 CompilerPhase::CFG,
                                 "Cannot construct CFG from invalid IR program",
                                 SourceRange{});
        return result;
    }

    CFGValidator cfgValidator(diagnostics_);
    result.graphs.reserve(program.functions.size());

    for (const IRFunction& fn : program.functions) {
        ControlFlowGraph cfg = buildFunctionCfg(fn);
        if (!cfgValidator.validate(cfg, fn)) {
            result.graphs.clear();
            result.ok = false;
            return result;
        }
        result.graphs.push_back(std::move(cfg));
    }

    result.ok = true;
    return result;
}

ControlFlowGraph CFGBuilder::buildFunctionCfg(const IRFunction& function) {
    ControlFlowGraph cfg(function.name);

    const BasicBlockId entryId = cfg.addBlock(BasicBlockKind::Entry);

    struct BlockSlice {
        std::size_t beginIndex = 0;
        std::size_t endIndex = 0;
        BasicBlockId blockId = kInvalidBasicBlockId;
    };

    std::vector<BlockSlice> slices;
    const std::size_t instCount = function.instructions.size();
    std::size_t idx = 0;
    while (idx < instCount) {
        const std::size_t begin = idx;
        while (idx < instCount) {
            const bool isReturn = function.instructions[idx].opcode() == IROpcode::Return;
            ++idx;
            if (isReturn) {
                break;
            }
        }
        slices.push_back(BlockSlice{begin, idx, kInvalidBasicBlockId});
    }

    for (BlockSlice& slice : slices) {
        const BasicBlockId normalId = cfg.addBlock(BasicBlockKind::Normal);
        slice.blockId = normalId;

        BasicBlock* block = cfg.findBlock(normalId);
        if (block == nullptr) {
            continue;
        }

        SourceRange span;
        const std::size_t count = slice.endIndex - slice.beginIndex;
        block->instructionIds.reserve(count);
        block->programPoints.reserve(count);

        for (std::size_t p = slice.beginIndex; p < slice.endIndex; ++p) {
            const IRInstruction& inst = function.instructions[p];
            block->instructionIds.push_back(inst.id);
            block->programPoints.push_back(p);
            cfg.mapInstruction(inst.id, p, normalId);
            if (hasSourceRange(inst.range)) {
                span = hasSourceRange(span) ? mergeSourceRanges(span, inst.range) : inst.range;
            }
        }
        block->range = span;
    }

    const BasicBlockId exitId = cfg.addBlock(BasicBlockKind::Exit);

    if (slices.empty()) {
        cfg.addEdge(entryId, exitId, CFGEdgeKind::EntryTransfer);
    } else {
        cfg.addEdge(entryId, slices.front().blockId, CFGEdgeKind::EntryTransfer);

        for (std::size_t i = 0; i < slices.size(); ++i) {
            const BlockSlice& slice = slices[i];
            const IRInstruction& lastInst = function.instructions[slice.endIndex - 1];

            if (lastInst.opcode() == IROpcode::Return) {
                cfg.addEdge(slice.blockId, exitId, CFGEdgeKind::ReturnToExit);
            } else if (i + 1 < slices.size()) {
                cfg.addEdge(slice.blockId,
                            slices[i + 1].blockId,
                            CFGEdgeKind::Fallthrough);
            } else {
                cfg.addEdge(slice.blockId, exitId, CFGEdgeKind::Fallthrough);
            }
        }
    }

    computeReachability(cfg);
    return cfg;
}

void CFGBuilder::computeReachability(ControlFlowGraph& cfg) {
    for (BasicBlock& block : cfg.mutableBlocks()) {
        block.reachable = false;
    }

    const BasicBlockId entryId = cfg.entryBlockId();
    if (entryId == kInvalidBasicBlockId || cfg.findBlock(entryId) == nullptr) {
        return;
    }

    std::unordered_set<BasicBlockId> visited;
    std::queue<BasicBlockId> worklist;
    visited.insert(entryId);
    worklist.push(entryId);

    while (!worklist.empty()) {
        const BasicBlockId currentId = worklist.front();
        worklist.pop();

        BasicBlock* current = cfg.findBlock(currentId);
        if (current == nullptr) {
            continue;
        }
        current->reachable = true;

        for (BasicBlockId succId : current->successors) {
            if (visited.insert(succId).second) {
                worklist.push(succId);
            }
        }
    }
}

} // namespace rkcc::alias
