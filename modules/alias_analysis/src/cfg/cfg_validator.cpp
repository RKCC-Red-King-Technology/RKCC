#include "cfg/cfg_validator.h"

#include <algorithm>
#include <cstdint>
#include <queue>
#include <unordered_map>
#include <unordered_set>
#include <vector>

namespace rkcc::alias {

namespace {

bool hasDuplicates(const std::vector<BasicBlockId>& ids) {
    std::unordered_set<BasicBlockId> seen;
    seen.reserve(ids.size());
    for (BasicBlockId id : ids) {
        if (!seen.insert(id).second) {
            return true;
        }
    }
    return false;
}

bool sameIdSet(std::vector<BasicBlockId> lhs, std::vector<BasicBlockId> rhs) {
    if (lhs.size() != rhs.size()) {
        return false;
    }
    std::sort(lhs.begin(), lhs.end());
    std::sort(rhs.begin(), rhs.end());
    return lhs == rhs;
}

std::uint64_t packEdgeKey(BasicBlockId from, BasicBlockId to) noexcept {
    return (static_cast<std::uint64_t>(from) << 32) | static_cast<std::uint64_t>(to);
}

} // namespace

CFGValidator::CFGValidator(DiagnosticEngine& diagnostics) noexcept
    : diagnostics_(diagnostics) {}

bool CFGValidator::validate(const ControlFlowGraph& cfg) {
    return validateCommon(cfg);
}

bool CFGValidator::validate(const ControlFlowGraph& cfg, const IRFunction& function) {
    if (!validateCommon(cfg)) {
        return false;
    }

    if (cfg.functionName() != function.name) {
        reportError("CFG-003",
                    "CFG function name '" + cfg.functionName() +
                        "' does not match IR function '" + function.name + "'");
        return false;
    }

    const std::size_t irCount = function.instructions.size();
    std::vector<bool> seenPoints(irCount, false);
    bool valid = true;

    for (const BasicBlock& block : cfg.blocks()) {
        if (block.instructionIds.size() != block.programPoints.size()) {
            reportError("CFG-005",
                        "Basic block B" + std::to_string(block.id) +
                            " has mismatched instructionIds and programPoints lengths",
                        block.range);
            valid = false;
            continue;
        }

        if (block.kind != BasicBlockKind::Normal) {
            continue;
        }

        for (std::size_t i = 0; i < block.instructionIds.size(); ++i) {
            const InstructionId instId = block.instructionIds[i];
            const ProgramPoint pt = block.programPoints[i];
            if (pt >= irCount) {
                reportError("CFG-005",
                            "Basic block B" + std::to_string(block.id) +
                                " references out-of-range program point " +
                                std::to_string(pt),
                            block.range);
                valid = false;
                continue;
            }

            const IRInstruction& irInst = function.instructions[pt];
            if (irInst.id != instId) {
                reportError("CFG-005",
                            "Basic block B" + std::to_string(block.id) +
                                " instruction ID #" + std::to_string(instId) +
                                " does not match IR instruction #" +
                                std::to_string(irInst.id) + " at program point " +
                                std::to_string(pt),
                            irInst.range);
                valid = false;
            }

            if (seenPoints[pt]) {
                reportError("CFG-008",
                            "IR instruction #" + std::to_string(instId) +
                                " appears in multiple basic blocks",
                            irInst.range);
                valid = false;
            }
            seenPoints[pt] = true;

            if (i > 0 && pt != block.programPoints[i - 1] + 1) {
                reportError("CFG-008",
                            "Basic block B" + std::to_string(block.id) +
                                " instructions are not in contiguous ascending IR order",
                            irInst.range);
                valid = false;
            }

            if (i + 1 < block.instructionIds.size() &&
                irInst.opcode() == IROpcode::Return) {
                reportError("CFG-009",
                            "Return instruction #" + std::to_string(instId) +
                                " appears before the end of basic block B" +
                                std::to_string(block.id),
                            irInst.range);
                valid = false;
            }
        }

        if (!block.empty()) {
            const ProgramPoint lastPt = block.programPoints.back();
            if (lastPt < irCount &&
                function.instructions[lastPt].opcode() == IROpcode::Return) {
                bool hasReturnToExit = false;
                for (const CFGEdge& edge : cfg.edges()) {
                    if (edge.from != block.id) {
                        continue;
                    }
                    if (edge.kind != CFGEdgeKind::ReturnToExit ||
                        edge.to != cfg.exitBlockId()) {
                        reportError("CFG-009",
                                    "Block B" + std::to_string(block.id) +
                                        " ending in Return has invalid outgoing edge to B" +
                                        std::to_string(edge.to),
                                    function.instructions[lastPt].range);
                        valid = false;
                    } else {
                        hasReturnToExit = true;
                    }
                }
                if (!hasReturnToExit) {
                    reportError("CFG-009",
                                "Block B" + std::to_string(block.id) +
                                    " ending in Return lacks a ReturnToExit edge to Exit",
                                function.instructions[lastPt].range);
                    valid = false;
                }
            }
        }
    }

    for (std::size_t pt = 0; pt < irCount; ++pt) {
        if (!seenPoints[pt]) {
            const IRInstruction& irInst = function.instructions[pt];
            reportError("CFG-008",
                        "IR instruction #" + std::to_string(irInst.id) +
                            " is not assigned to any basic block",
                        irInst.range);
            valid = false;
        }
    }

    return valid;
}

bool CFGValidator::validateCommon(const ControlFlowGraph& cfg) {
    bool valid = true;

    if (cfg.functionName().empty()) {
        reportError("CFG-003", "ControlFlowGraph has empty function name");
        valid = false;
    }

    const auto& blocks = cfg.blocks();
    if (blocks.empty()) {
        reportError("CFG-004", "ControlFlowGraph contains no basic blocks");
        return false;
    }

    std::unordered_map<BasicBlockId, const BasicBlock*> blockById;
    BasicBlockId foundEntryId = kInvalidBasicBlockId;
    BasicBlockId foundExitId = kInvalidBasicBlockId;
    std::size_t entryCount = 0;
    std::size_t exitCount = 0;

    for (const BasicBlock& block : blocks) {
        if (block.id == kInvalidBasicBlockId) {
            reportError("CFG-005", "BasicBlock uses invalid BasicBlockId 0", block.range);
            valid = false;
            continue;
        }

        if (!blockById.emplace(block.id, &block).second) {
            reportError("CFG-004",
                        "Duplicate BasicBlockId B" + std::to_string(block.id) +
                            " in function '" + cfg.functionName() + "'",
                        block.range);
            valid = false;
        }

        if (block.instructionIds.size() != block.programPoints.size()) {
            reportError("CFG-005",
                        "BasicBlock B" + std::to_string(block.id) +
                            " has mismatched instructionIds and programPoints sizes",
                        block.range);
            valid = false;
        }

        if (block.kind == BasicBlockKind::Entry) {
            ++entryCount;
            foundEntryId = block.id;
            if (!block.instructionIds.empty() || !block.programPoints.empty()) {
                reportError("CFG-005",
                            "Synthetic Entry block B" + std::to_string(block.id) +
                                " must not contain IR instructions",
                            block.range);
                valid = false;
            }
        } else if (block.kind == BasicBlockKind::Exit) {
            ++exitCount;
            foundExitId = block.id;
            if (!block.instructionIds.empty() || !block.programPoints.empty()) {
                reportError("CFG-005",
                            "Synthetic Exit block B" + std::to_string(block.id) +
                                " must not contain IR instructions",
                            block.range);
                valid = false;
            }
        }

        for (std::size_t i = 0; i < block.instructionIds.size(); ++i) {
            const InstructionId instId = block.instructionIds[i];
            if (cfg.findBlockForInstruction(instId) != block.id) {
                reportError("CFG-008",
                            "Instruction-to-block lookup mismatch for instruction #" +
                                std::to_string(instId),
                            block.range);
                valid = false;
            }
            if (i < block.programPoints.size()) {
                const ProgramPoint pt = block.programPoints[i];
                if (cfg.findBlockForProgramPoint(pt) != block.id) {
                    reportError("CFG-008",
                                "ProgramPoint-to-block lookup mismatch for point " +
                                    std::to_string(pt),
                                block.range);
                    valid = false;
                }
            }
        }
    }

    if (entryCount != 1) {
        reportError("CFG-004",
                    "Function '" + cfg.functionName() + "' must have exactly 1 Entry block, found " +
                        std::to_string(entryCount));
        valid = false;
    } else if (cfg.entryBlockId() != foundEntryId) {
        reportError("CFG-004",
                    "ControlFlowGraph entryBlockId does not match Entry block B" +
                        std::to_string(foundEntryId));
        valid = false;
    }

    if (exitCount != 1) {
        reportError("CFG-004",
                    "Function '" + cfg.functionName() + "' must have exactly 1 Exit block, found " +
                        std::to_string(exitCount));
        valid = false;
    } else if (cfg.exitBlockId() != foundExitId) {
        reportError("CFG-004",
                    "ControlFlowGraph exitBlockId does not match Exit block B" +
                        std::to_string(foundExitId));
        valid = false;
    }

    std::unordered_map<BasicBlockId, std::vector<BasicBlockId>> expectedPreds;
    std::unordered_map<BasicBlockId, std::vector<BasicBlockId>> expectedSuccs;
    std::unordered_set<std::uint64_t> seenEdges;

    for (const CFGEdge& edge : cfg.edges()) {
        if (edge.from == kInvalidBasicBlockId || edge.to == kInvalidBasicBlockId ||
            blockById.find(edge.from) == blockById.end() ||
            blockById.find(edge.to) == blockById.end()) {
            reportError("CFG-006",
                        "CFG edge references nonexistent basic block (B" +
                            std::to_string(edge.from) + " -> B" +
                            std::to_string(edge.to) + ")");
            valid = false;
            continue;
        }

        if (!seenEdges.insert(packEdgeKey(edge.from, edge.to)).second) {
            reportError("CFG-006",
                        "Duplicate CFG edge B" + std::to_string(edge.from) +
                            " -> B" + std::to_string(edge.to));
            valid = false;
        }

        if (entryCount == 1 && edge.to == foundEntryId) {
            reportError("CFG-006",
                        "Entry block B" + std::to_string(foundEntryId) +
                            " must not have incoming edges");
            valid = false;
        }
        if (exitCount == 1 && edge.from == foundExitId) {
            reportError("CFG-006",
                        "Exit block B" + std::to_string(foundExitId) +
                            " must not have outgoing edges");
            valid = false;
        }
        if (edge.kind == CFGEdgeKind::EntryTransfer &&
            entryCount == 1 && edge.from != foundEntryId) {
            reportError("CFG-009",
                        "EntryTransfer edge must originate from Entry block");
            valid = false;
        }

        expectedSuccs[edge.from].push_back(edge.to);
        expectedPreds[edge.to].push_back(edge.from);
    }

    for (const BasicBlock& block : blocks) {
        if (hasDuplicates(block.predecessors)) {
            reportError("CFG-007",
                        "Block B" + std::to_string(block.id) +
                            " has duplicate predecessor IDs",
                        block.range);
            valid = false;
        }
        if (hasDuplicates(block.successors)) {
            reportError("CFG-007",
                        "Block B" + std::to_string(block.id) +
                            " has duplicate successor IDs",
                        block.range);
            valid = false;
        }

        const auto predIt = expectedPreds.find(block.id);
        const std::vector<BasicBlockId> emptyVec;
        const std::vector<BasicBlockId>& expP =
            (predIt != expectedPreds.end()) ? predIt->second : emptyVec;
        if (!sameIdSet(block.predecessors, expP)) {
            reportError("CFG-007",
                        "Predecessor list of B" + std::to_string(block.id) +
                            " does not match CFG edges",
                        block.range);
            valid = false;
        }

        const auto succIt = expectedSuccs.find(block.id);
        const std::vector<BasicBlockId>& expS =
            (succIt != expectedSuccs.end()) ? succIt->second : emptyVec;
        if (!sameIdSet(block.successors, expS)) {
            reportError("CFG-007",
                        "Successor list of B" + std::to_string(block.id) +
                            " does not match CFG edges",
                        block.range);
            valid = false;
        }
    }

    if (entryCount == 1 && blockById.find(foundEntryId) != blockById.end()) {
        std::unordered_set<BasicBlockId> visited;
        std::queue<BasicBlockId> worklist;
        visited.insert(foundEntryId);
        worklist.push(foundEntryId);

        while (!worklist.empty()) {
            const BasicBlockId curr = worklist.front();
            worklist.pop();
            const auto succIt = expectedSuccs.find(curr);
            if (succIt == expectedSuccs.end()) {
                continue;
            }
            for (BasicBlockId next : succIt->second) {
                if (visited.insert(next).second) {
                    worklist.push(next);
                }
            }
        }

        for (const BasicBlock& block : blocks) {
            const bool actualReachable = visited.find(block.id) != visited.end();
            if (block.reachable != actualReachable) {
                reportError("CFG-010",
                            "Block B" + std::to_string(block.id) +
                                " has stale reachability flag (expected " +
                                std::string(actualReachable ? "true" : "false") + ")",
                            block.range);
                valid = false;
            }
        }
    }

    return valid;
}

void CFGValidator::reportError(const std::string& code,
                               const std::string& message,
                               SourceRange range) {
    diagnostics_.reportError(code, CompilerPhase::CFG, message, range);
}

} // namespace rkcc::alias
