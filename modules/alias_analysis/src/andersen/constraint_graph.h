#pragma once

#include "andersen/constraint.h"
#include "points_to/points_to_state.h"

#include <cstddef>
#include <map>
#include <vector>

namespace rkcc::alias {

// Directed inclusion graph edge: from -> to encodes PointsTo(from) <= PointsTo(to).
struct InclusionEdge {
    PointerId from;
    PointerId to;

    bool operator==(const InclusionEdge& other) const noexcept {
        return from == other.from && to == other.to;
    }

    bool operator!=(const InclusionEdge& other) const noexcept {
        return !(*this == other);
    }
};

// Deterministic directed inclusion constraint graph supporting cyclic copies,
// self-loops, disconnected nodes, and deduplicated propagation edges.
class ConstraintGraph {
public:
    ConstraintGraph() = default;

    bool addNode(PointerId node);
    bool addEdge(PointerId from, PointerId to);
    bool hasNode(PointerId node) const noexcept;
    bool hasEdge(PointerId from, PointerId to) const noexcept;

    const std::vector<PointerId>& nodes() const noexcept { return nodes_; }
    const std::vector<InclusionEdge>& edges() const noexcept { return edges_; }

    const std::vector<PointerId>& outgoing(PointerId node) const noexcept;
    const std::vector<PointerId>& incoming(PointerId node) const noexcept;

    std::size_t nodeCount() const noexcept { return nodes_.size(); }
    std::size_t edgeCount() const noexcept { return edges_.size(); }
    bool empty() const noexcept { return nodes_.empty(); }

    static ConstraintGraph buildFromConstraints(
        const std::vector<PointerId>& seedNodes,
        const std::vector<InclusionConstraint>& constraints);

private:
    std::vector<PointerId> nodes_;
    std::vector<InclusionEdge> edges_;
    std::map<PointerId, std::vector<PointerId>> outgoing_;
    std::map<PointerId, std::vector<PointerId>> incoming_;
};

} // namespace rkcc::alias
