#include "cfg/control_flow_graph.h"

#include <algorithm>
#include <utility>

namespace rkcc::alias {

ControlFlowGraph::ControlFlowGraph(std::string functionName)
    : functionName_(std::move(functionName)) {}

BasicBlockId ControlFlowGraph::addBlock(BasicBlockKind kind) {
    BasicBlock block;
    block.id = nextBlockId_++;
    block.kind = kind;

    const BasicBlockId assignedId = block.id;
    blockIndexById_[assignedId] = blocks_.size();
    blocks_.push_back(std::move(block));

    if (kind == BasicBlockKind::Entry && entryBlockId_ == kInvalidBasicBlockId) {
        entryBlockId_ = assignedId;
    } else if (kind == BasicBlockKind::Exit && exitBlockId_ == kInvalidBasicBlockId) {
        exitBlockId_ = assignedId;
    }

    return assignedId;
}

bool ControlFlowGraph::addExplicitBlock(BasicBlock block) {
    if (block.id == kInvalidBasicBlockId) {
        return false;
    }
    if (blockIndexById_.find(block.id) != blockIndexById_.end()) {
        return false;
    }

    if (block.id >= nextBlockId_) {
        nextBlockId_ = block.id + 1;
    }
    const BasicBlockId id = block.id;
    blockIndexById_[id] = blocks_.size();
    blocks_.push_back(std::move(block));
    return true;
}

bool ControlFlowGraph::addEdge(BasicBlockId from, BasicBlockId to, CFGEdgeKind kind) {
    BasicBlock* fromBlock = findBlock(from);
    BasicBlock* toBlock = findBlock(to);
    if (fromBlock == nullptr || toBlock == nullptr) {
        return false;
    }

    for (const CFGEdge& existing : edges_) {
        if (existing.from == from && existing.to == to) {
            return false;
        }
    }

    edges_.push_back(CFGEdge{from, to, kind});
    if (std::find(fromBlock->successors.begin(), fromBlock->successors.end(), to) ==
        fromBlock->successors.end()) {
        fromBlock->successors.push_back(to);
    }
    if (std::find(toBlock->predecessors.begin(), toBlock->predecessors.end(), from) ==
        toBlock->predecessors.end()) {
        toBlock->predecessors.push_back(from);
    }
    return true;
}

void ControlFlowGraph::mapInstruction(InstructionId instructionId,
                                      ProgramPoint programPoint,
                                      BasicBlockId blockId) {
    if (instructionId != kInvalidInstructionId) {
        blockByInstructionId_[instructionId] = blockId;
    }
    blockByProgramPoint_[programPoint] = blockId;
}

void ControlFlowGraph::rebuildIndexMaps() {
    blockIndexById_.clear();
    blockByInstructionId_.clear();
    blockByProgramPoint_.clear();

    BasicBlockId maxId = 0;
    for (std::size_t i = 0; i < blocks_.size(); ++i) {
        const BasicBlock& block = blocks_[i];
        if (block.id != kInvalidBasicBlockId) {
            blockIndexById_.emplace(block.id, i);
            if (block.id > maxId) {
                maxId = block.id;
            }
        }
        for (InstructionId instId : block.instructionIds) {
            blockByInstructionId_.emplace(instId, block.id);
        }
        for (ProgramPoint point : block.programPoints) {
            blockByProgramPoint_.emplace(point, block.id);
        }
    }
    nextBlockId_ = maxId + 1;
}

const BasicBlock* ControlFlowGraph::findBlock(BasicBlockId id) const noexcept {
    const auto it = blockIndexById_.find(id);
    if (it == blockIndexById_.end() || it->second >= blocks_.size()) {
        return nullptr;
    }
    return &blocks_[it->second];
}

BasicBlock* ControlFlowGraph::findBlock(BasicBlockId id) noexcept {
    const auto it = blockIndexById_.find(id);
    if (it == blockIndexById_.end() || it->second >= blocks_.size()) {
        return nullptr;
    }
    return &blocks_[it->second];
}

const BasicBlock* ControlFlowGraph::entryBlock() const noexcept {
    return findBlock(entryBlockId_);
}

const BasicBlock* ControlFlowGraph::exitBlock() const noexcept {
    return findBlock(exitBlockId_);
}

BasicBlockId ControlFlowGraph::findBlockForInstruction(InstructionId id) const noexcept {
    const auto it = blockByInstructionId_.find(id);
    if (it == blockByInstructionId_.end()) {
        return kInvalidBasicBlockId;
    }
    return it->second;
}

BasicBlockId ControlFlowGraph::findBlockForProgramPoint(ProgramPoint point) const noexcept {
    const auto it = blockByProgramPoint_.find(point);
    if (it == blockByProgramPoint_.end()) {
        return kInvalidBasicBlockId;
    }
    return it->second;
}

bool ControlFlowGraph::isReachable(BasicBlockId id) const noexcept {
    const BasicBlock* block = findBlock(id);
    return block != nullptr && block->reachable;
}

std::size_t ControlFlowGraph::normalBlockCount() const noexcept {
    std::size_t count = 0;
    for (const BasicBlock& block : blocks_) {
        if (block.kind == BasicBlockKind::Normal) {
            ++count;
        }
    }
    return count;
}

std::size_t ControlFlowGraph::reachableBlockCount() const noexcept {
    std::size_t count = 0;
    for (const BasicBlock& block : blocks_) {
        if (block.reachable) {
            ++count;
        }
    }
    return count;
}

std::size_t ControlFlowGraph::unreachableBlockCount() const noexcept {
    std::size_t count = 0;
    for (const BasicBlock& block : blocks_) {
        if (!block.reachable) {
            ++count;
        }
    }
    return count;
}

std::vector<BasicBlockId> ControlFlowGraph::reachableBlockIds() const {
    std::vector<BasicBlockId> ids;
    for (const BasicBlock& block : blocks_) {
        if (block.reachable) {
            ids.push_back(block.id);
        }
    }
    return ids;
}

std::vector<BasicBlockId> ControlFlowGraph::unreachableBlockIds() const {
    std::vector<BasicBlockId> ids;
    for (const BasicBlock& block : blocks_) {
        if (!block.reachable) {
            ids.push_back(block.id);
        }
    }
    return ids;
}

const std::vector<BasicBlockId>& ControlFlowGraph::predecessors(BasicBlockId id) const noexcept {
    static const std::vector<BasicBlockId> kEmpty;
    const BasicBlock* block = findBlock(id);
    return block != nullptr ? block->predecessors : kEmpty;
}

const std::vector<BasicBlockId>& ControlFlowGraph::successors(BasicBlockId id) const noexcept {
    static const std::vector<BasicBlockId> kEmpty;
    const BasicBlock* block = findBlock(id);
    return block != nullptr ? block->successors : kEmpty;
}

} // namespace rkcc::alias
