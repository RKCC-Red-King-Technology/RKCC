#pragma once

#include "cfg/control_flow_graph.h"

#include <string>
#include <vector>

namespace rkcc::alias {

struct CFGBuildResult {
    std::vector<ControlFlowGraph> graphs;
    bool ok = false;

    bool success() const noexcept { return ok; }

    const ControlFlowGraph* findGraphForFunction(const std::string& name) const noexcept {
        for (const ControlFlowGraph& graph : graphs) {
            if (graph.functionName() == name) {
                return &graph;
            }
        }
        return nullptr;
    }

    const ControlFlowGraph* mainGraph() const noexcept {
        return findGraphForFunction("main");
    }
};

} // namespace rkcc::alias
