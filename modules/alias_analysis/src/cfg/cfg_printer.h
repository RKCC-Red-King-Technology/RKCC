#pragma once

#include "cfg/cfg_result.h"
#include "cfg/control_flow_graph.h"
#include "ir/ir_program.h"
#include "tac/tac_result.h"

#include <iosfwd>
#include <string>

namespace rkcc::alias {

// Deterministic human-readable and Graphviz DOT formatters for ControlFlowGraph.
std::string formatCfg(const ControlFlowGraph& cfg,
                      const IRFunction* function = nullptr,
                      const TACFormattingResult* tac = nullptr);

void printCfg(const ControlFlowGraph& cfg,
              std::ostream& os,
              const IRFunction* function = nullptr,
              const TACFormattingResult* tac = nullptr);

std::string formatCfgProgram(const CFGBuildResult& result,
                             const IRProgram* program = nullptr,
                             const TACFormattingResult* tac = nullptr);

std::string formatCfgDot(const ControlFlowGraph& cfg,
                         const IRFunction* function = nullptr,
                         const TACFormattingResult* tac = nullptr);

void printCfgDot(const ControlFlowGraph& cfg,
                 std::ostream& os,
                 const IRFunction* function = nullptr,
                 const TACFormattingResult* tac = nullptr);

} // namespace rkcc::alias
