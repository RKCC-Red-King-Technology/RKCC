#include "andersen/andersen_solver.h"

#include <map>
#include <queue>

namespace rkcc::alias {

AndersenSolver::AndersenSolver(DiagnosticEngine& diagnostics) noexcept
    : diagnostics_(&diagnostics) {}

bool AndersenSolver::solve(const ConstraintGraph& graph,
                           const std::vector<InclusionConstraint>& constraints,
                           const AbstractMemoryModel* memoryModel,
                           AndersenSolvedState& outState) const {
    outState = AndersenSolvedState{};
    outState.stats.pointerNodes = graph.nodeCount();
    outState.stats.uniqueEdges = graph.edgeCount();
    if (memoryModel != nullptr) {
        outState.stats.memoryObjects = memoryModel->size();
    }

    for (PointerId node : graph.nodes()) {
        outState.pointsToSets.emplace(node, PointsToSet{});
    }

    std::queue<PointerId> worklist;
    std::map<PointerId, bool> inWorklist;
    auto schedule = [&](PointerId ptr) {
        if (!inWorklist[ptr]) {
            inWorklist[ptr] = true;
            worklist.push(ptr);
        }
    };

    for (const InclusionConstraint& c : constraints) {
        if (!c.destination.isValid()) {
            reportError("AND-001", "Constraint destination has invalid PointerId", c.range);
            return false;
        }
        outState.pointsToSets.emplace(c.destination, PointsToSet{});

        if (c.kind == ConstraintKind::AddressOf) {
            ++outState.stats.addressOfConstraints;
            if (c.targetLocation == kInvalidMemoryLocationId ||
                (memoryModel != nullptr && !memoryModel->isValidLocation(c.targetLocation))) {
                reportError("AND-003",
                            "AddressOf constraint targets invalid MemoryLocationId L" +
                                std::to_string(c.targetLocation),
                            c.range);
                return false;
            }
            if (outState.pointsToSets[c.destination].insert(c.targetLocation)) {
                ++outState.stats.discoveredFacts;
                schedule(c.destination);
            }
        } else {
            ++outState.stats.copyConstraints;
            if (!c.sourcePointer.isValid()) {
                reportError("AND-001", "Copy constraint source has invalid PointerId", c.range);
                return false;
            }
            outState.pointsToSets.emplace(c.sourcePointer, PointsToSet{});
        }
    }

    outState.stats.pointerNodes = outState.pointsToSets.size();

    while (!worklist.empty()) {
        const PointerId src = worklist.front();
        worklist.pop();
        inWorklist[src] = false;
        ++outState.stats.worklistPops;

        const PointsToSet& srcSet = outState.pointsToSets[src];
        if (srcSet.empty()) {
            continue;
        }

        for (PointerId dst : graph.outgoing(src)) {
            if (dst == src) {
                ++outState.stats.duplicatePropagations;
                continue;
            }
            PointsToSet& dstSet = outState.pointsToSets[dst];
            const std::size_t beforeSize = dstSet.size();
            if (dstSet.unite(srcSet)) {
                const std::size_t delta = dstSet.size() - beforeSize;
                outState.stats.discoveredFacts += delta;
                ++outState.stats.successfulPropagations;
                schedule(dst);
            } else {
                ++outState.stats.duplicatePropagations;
            }
        }
    }

    return true;
}

void AndersenSolver::reportError(const std::string& code,
                                 const std::string& message,
                                 SourceRange range) const {
    if (diagnostics_ != nullptr) {
        diagnostics_->reportError(code, CompilerPhase::PointsTo, message, range);
    }
}

} // namespace rkcc::alias
