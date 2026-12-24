#pragma once

#include "cfg/basic_block.h"

#include <cstddef>
#include <string>
#include <unordered_map>
#include <vector>

namespace rkcc::alias {

// Function-level Control Flow Graph referencing IR instructions by InstructionId
// and ProgramPoint rather than duplicating or owning IRInstruction payloads.
// Callers inspecting instruction contents should pair this graph with the
// originating const IRFunction&.
class ControlFlowGraph {
public:
    explicit ControlFlowGraph(std::string functionName = {});

    const std::string& functionName() const noexcept { return functionName_; }
    void setFunctionName(std::string name) { functionName_ = std::move(name); }

    BasicBlockId entryBlockId() const noexcept { return entryBlockId_; }
    void setEntryBlockId(BasicBlockId id) noexcept { entryBlockId_ = id; }

    BasicBlockId exitBlockId() const noexcept { return exitBlockId_; }
    void setExitBlockId(BasicBlockId id) noexcept { exitBlockId_ = id; }

    const std::vector<BasicBlock>& blocks() const noexcept { return blocks_; }
    std::vector<BasicBlock>& mutableBlocks() noexcept { return blocks_; }

    const std::vector<CFGEdge>& edges() const noexcept { return edges_; }
    std::vector<CFGEdge>& mutableEdges() noexcept { return edges_; }

    BasicBlockId addBlock(BasicBlockKind kind);
    bool addExplicitBlock(BasicBlock block);
    bool addEdge(BasicBlockId from, BasicBlockId to, CFGEdgeKind kind);

    void mapInstruction(InstructionId instructionId,
                        ProgramPoint programPoint,
                        BasicBlockId blockId);
    void rebuildIndexMaps();

    const BasicBlock* findBlock(BasicBlockId id) const noexcept;
    BasicBlock* findBlock(BasicBlockId id) noexcept;

    const BasicBlock* entryBlock() const noexcept;
    const BasicBlock* exitBlock() const noexcept;

    BasicBlockId findBlockForInstruction(InstructionId id) const noexcept;
    BasicBlockId findBlockForProgramPoint(ProgramPoint point) const noexcept;

    bool isReachable(BasicBlockId id) const noexcept;

    std::size_t blockCount() const noexcept { return blocks_.size(); }
    std::size_t normalBlockCount() const noexcept;
    std::size_t edgeCount() const noexcept { return edges_.size(); }
    std::size_t reachableBlockCount() const noexcept;
    std::size_t unreachableBlockCount() const noexcept;

    std::vector<BasicBlockId> reachableBlockIds() const;
    std::vector<BasicBlockId> unreachableBlockIds() const;

    const std::vector<BasicBlockId>& predecessors(BasicBlockId id) const noexcept;
    const std::vector<BasicBlockId>& successors(BasicBlockId id) const noexcept;

private:
    std::string functionName_;
    BasicBlockId entryBlockId_ = kInvalidBasicBlockId;
    BasicBlockId exitBlockId_ = kInvalidBasicBlockId;
    BasicBlockId nextBlockId_ = 1;
    std::vector<BasicBlock> blocks_;
    std::vector<CFGEdge> edges_;
    std::unordered_map<BasicBlockId, std::size_t> blockIndexById_;
    std::unordered_map<InstructionId, BasicBlockId> blockByInstructionId_;
    std::unordered_map<ProgramPoint, BasicBlockId> blockByProgramPoint_;
};

} // namespace rkcc::alias
