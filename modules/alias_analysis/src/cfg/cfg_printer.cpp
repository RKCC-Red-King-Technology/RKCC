#include "cfg/cfg_printer.h"

#include "ir/ir_instruction.h"

#include <ostream>
#include <sstream>
#include <string>
#include <vector>

namespace rkcc::alias {

namespace {

std::string formatBlockIdList(const std::vector<BasicBlockId>& ids) {
    if (ids.empty()) {
        return "(none)";
    }
    std::ostringstream oss;
    for (std::size_t i = 0; i < ids.size(); ++i) {
        if (i > 0) {
            oss << ", ";
        }
        oss << 'B' << ids[i];
    }
    return oss.str();
}

const TACLine* findMatchingTacLine(const TACFormattingResult* tac,
                                   const std::string& functionName,
                                   InstructionId instId) {
    if (tac == nullptr) {
        return nullptr;
    }
    const TACLine* direct = tac->findLineForInstruction(instId);
    if (direct != nullptr && direct->functionName == functionName) {
        return direct;
    }
    for (const TACLine& line : tac->lines) {
        if (line.instructionId == instId && line.functionName == functionName) {
            return &line;
        }
    }
    return nullptr;
}

std::string formatBlockInstructionLine(const ControlFlowGraph& cfg,
                                       const IRFunction* function,
                                       const TACFormattingResult* tac,
                                       InstructionId instId,
                                       ProgramPoint pt) {
    std::ostringstream oss;
    oss << "[#" << instId << " @pp" << pt << "]";

    const TACLine* tacLine = findMatchingTacLine(tac, cfg.functionName(), instId);
    if (tacLine != nullptr) {
        oss << ' ' << tacLine->text;
        return oss.str();
    }

    if (function != nullptr && pt < function->instructions.size()) {
        const IRInstruction& inst = function->instructions[pt];
        oss << ' ' << toString(inst.opcode()) << " (scope S" << inst.scopeId << ')';
    }
    return oss.str();
}

std::string escapeDotString(const std::string& text) {
    std::string out;
    out.reserve(text.size() + 8);
    for (char ch : text) {
        switch (ch) {
            case '\\':
                out += "\\\\";
                break;
            case '"':
                out += "\\\"";
                break;
            case '\n':
                out += "\\n";
                break;
            case '\r':
                break;
            case '\t':
                out += "  ";
                break;
            case '<':
                out += "\\<";
                break;
            case '>':
                out += "\\>";
                break;
            case '{':
                out += "\\{";
                break;
            case '}':
                out += "\\}";
                break;
            case '|':
                out += "\\|";
                break;
            default:
                out.push_back(ch);
                break;
        }
    }
    return out;
}

} // namespace

std::string formatCfg(const ControlFlowGraph& cfg,
                      const IRFunction* function,
                      const TACFormattingResult* tac) {
    std::ostringstream oss;
    oss << "CFG function " << cfg.functionName()
        << " (blocks=" << cfg.blockCount()
        << ", edges=" << cfg.edgeCount()
        << ", reachable=" << cfg.reachableBlockCount()
        << ", unreachable=" << cfg.unreachableBlockCount() << ")\n";

    for (const BasicBlock& block : cfg.blocks()) {
        oss << "  B" << block.id << " [" << toString(block.kind) << ", "
            << (block.reachable ? "reachable" : "UNREACHABLE") << "]\n";
        oss << "    preds: " << formatBlockIdList(block.predecessors) << '\n';
        oss << "    succs: " << formatBlockIdList(block.successors) << '\n';

        if (block.instructionIds.empty()) {
            oss << "    instructions: (none)\n";
        } else {
            oss << "    instructions:\n";
            for (std::size_t i = 0; i < block.instructionIds.size(); ++i) {
                const InstructionId instId = block.instructionIds[i];
                const ProgramPoint pt =
                    i < block.programPoints.size() ? block.programPoints[i] : 0;
                oss << "      "
                    << formatBlockInstructionLine(cfg, function, tac, instId, pt)
                    << '\n';
            }
        }
    }

    oss << "  Edges:\n";
    if (cfg.edges().empty()) {
        oss << "    (none)\n";
    } else {
        for (const CFGEdge& edge : cfg.edges()) {
            oss << "    B" << edge.from << " -> B" << edge.to
                << " [" << toString(edge.kind) << "]\n";
        }
    }

    return oss.str();
}

void printCfg(const ControlFlowGraph& cfg,
              std::ostream& os,
              const IRFunction* function,
              const TACFormattingResult* tac) {
    os << formatCfg(cfg, function, tac);
}

std::string formatCfgProgram(const CFGBuildResult& result,
                             const IRProgram* program,
                             const TACFormattingResult* tac) {
    std::ostringstream oss;
    for (std::size_t i = 0; i < result.graphs.size(); ++i) {
        const ControlFlowGraph& cfg = result.graphs[i];
        const IRFunction* matchingFn = nullptr;
        if (program != nullptr) {
            for (const IRFunction& fn : program->functions) {
                if (fn.name == cfg.functionName()) {
                    matchingFn = &fn;
                    break;
                }
            }
        }
        if (i > 0) {
            oss << '\n';
        }
        oss << formatCfg(cfg, matchingFn, tac);
    }
    return oss.str();
}

std::string formatCfgDot(const ControlFlowGraph& cfg,
                         const IRFunction* function,
                         const TACFormattingResult* tac) {
    std::ostringstream oss;
    oss << "digraph \"" << escapeDotString("cfg_" + cfg.functionName()) << "\" {\n";
    oss << "  node [fontname=\"monospace\"];\n";

    for (const BasicBlock& block : cfg.blocks()) {
        oss << "  B" << block.id << " [label=\"B" << block.id << " ["
            << toString(block.kind) << "]";
        if (!block.reachable) {
            oss << " (UNREACHABLE)";
        }
        for (std::size_t i = 0; i < block.instructionIds.size(); ++i) {
            const InstructionId instId = block.instructionIds[i];
            const ProgramPoint pt =
                i < block.programPoints.size() ? block.programPoints[i] : 0;
            oss << "\\l"
                << escapeDotString(
                       formatBlockInstructionLine(cfg, function, tac, instId, pt));
        }
        if (!block.instructionIds.empty()) {
            oss << "\\l";
        }
        oss << "\"";

        if (block.kind == BasicBlockKind::Entry) {
            oss << ", shape=Mdiamond";
        } else if (block.kind == BasicBlockKind::Exit) {
            oss << ", shape=Msquare";
        } else {
            oss << ", shape=box";
        }

        if (!block.reachable) {
            oss << ", style=dashed, color=gray";
        }
        oss << "];\n";
    }

    for (const CFGEdge& edge : cfg.edges()) {
        oss << "  B" << edge.from << " -> B" << edge.to
            << " [label=\"" << escapeDotString(toString(edge.kind)) << "\"];\n";
    }

    oss << "}\n";
    return oss.str();
}

void printCfgDot(const ControlFlowGraph& cfg,
                 std::ostream& os,
                 const IRFunction* function,
                 const TACFormattingResult* tac) {
    os << formatCfgDot(cfg, function, tac);
}

} // namespace rkcc::alias
