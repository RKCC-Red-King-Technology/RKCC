#include "andersen/constraint_graph.h"

#include <algorithm>

namespace rkcc::alias {

bool ConstraintGraph::addNode(PointerId node) {
    if (!node.isValid()) {
        return false;
    }
    if (outgoing_.find(node) != outgoing_.end()) {
        return false;
    }
    outgoing_[node] = {};
    incoming_[node] = {};
    nodes_.push_back(node);
    return true;
}

bool ConstraintGraph::addEdge(PointerId from, PointerId to) {
    if (!from.isValid() || !to.isValid()) {
        return false;
    }
    addNode(from);
    addNode(to);

    auto& outVec = outgoing_[from];
    if (std::find(outVec.begin(), outVec.end(), to) != outVec.end()) {
        return false;
    }
    outVec.push_back(to);
    incoming_[to].push_back(from);
    edges_.push_back(InclusionEdge{from, to});
    return true;
}

bool ConstraintGraph::hasNode(PointerId node) const noexcept {
    return outgoing_.find(node) != outgoing_.end();
}

bool ConstraintGraph::hasEdge(PointerId from, PointerId to) const noexcept {
    const auto it = outgoing_.find(from);
    if (it == outgoing_.end()) {
        return false;
    }
    return std::find(it->second.begin(), it->second.end(), to) != it->second.end();
}

const std::vector<PointerId>& ConstraintGraph::outgoing(PointerId node) const noexcept {
    static const std::vector<PointerId> kEmpty;
    const auto it = outgoing_.find(node);
    return it != outgoing_.end() ? it->second : kEmpty;
}

const std::vector<PointerId>& ConstraintGraph::incoming(PointerId node) const noexcept {
    static const std::vector<PointerId> kEmpty;
    const auto it = incoming_.find(node);
    return it != incoming_.end() ? it->second : kEmpty;
}

ConstraintGraph ConstraintGraph::buildFromConstraints(
    const std::vector<PointerId>& seedNodes,
    const std::vector<InclusionConstraint>& constraints) {
    ConstraintGraph graph;
    for (PointerId node : seedNodes) {
        graph.addNode(node);
    }
    for (const InclusionConstraint& c : constraints) {
        if (c.kind == ConstraintKind::AddressOf) {
            graph.addNode(c.destination);
        } else if (c.kind == ConstraintKind::Copy) {
            graph.addEdge(c.sourcePointer, c.destination);
        }
    }
    return graph;
}

} // namespace rkcc::alias
