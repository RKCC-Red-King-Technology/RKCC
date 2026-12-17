#include "andersen/andersen_solver.h"

#include <algorithm>
#include <iostream>
#include <map>
#include <random>
#include <vector>

namespace {

int gFailures = 0;
int gCasesRun = 0;

void check(bool condition, const char* expr, int line) {
    if (!condition) {
        std::cerr << "FAIL line " << line << ": " << expr << '\n';
        ++gFailures;
    }
}

#define CHECK(cond) check((cond), #cond, __LINE__)

// Test-only independent brute-force reference oracle scanning the full
// constraint list repeatedly until fixed-point convergence.
std::map<rkcc::alias::PointerId, rkcc::alias::PointsToSet> solveReferenceOracle(
    const std::vector<rkcc::alias::PointerId>& nodes,
    const std::vector<rkcc::alias::InclusionConstraint>& constraints) {
    using namespace rkcc::alias;
    std::map<PointerId, PointsToSet> pts;
    for (PointerId n : nodes) {
        pts[n] = PointsToSet{};
    }
    for (const InclusionConstraint& c : constraints) {
        pts.emplace(c.destination, PointsToSet{});
        if (c.kind == ConstraintKind::AddressOf) {
            pts[c.destination].insert(c.targetLocation);
        } else {
            pts.emplace(c.sourcePointer, PointsToSet{});
        }
    }

    bool changed = true;
    while (changed) {
        changed = false;
        for (const InclusionConstraint& c : constraints) {
            if (c.kind == ConstraintKind::Copy) {
                if (pts[c.destination].unite(pts[c.sourcePointer])) {
                    changed = true;
                }
            }
        }
    }
    return pts;
}

void testCyclesChainsDisconnectedAndSeedless() {
    ++gCasesRun;
    using namespace rkcc::alias;
    AndersenSolver solver;

    // 1. Empty graph
    {
        const ConstraintGraph g;
        AndersenSolvedState out;
        CHECK(solver.solve(g, {}, nullptr, out));
        CHECK(out.pointsToSets.empty());
        CHECK(out.stats.discoveredFacts == 0);
    }

    // 2. Seedless cycle (no AddressOf): converges immediately to empty sets
    {
        const PointerId p = PointerId::fromSymbol(1);
        const PointerId q = PointerId::fromSymbol(2);
        const std::vector<InclusionConstraint> cs = {
            InclusionConstraint::makeCopy(q, p, "main", 1, 0),
            InclusionConstraint::makeCopy(p, q, "main", 2, 1),
        };
        const ConstraintGraph g = ConstraintGraph::buildFromConstraints({p, q}, cs);
        AndersenSolvedState out;
        CHECK(solver.solve(g, cs, nullptr, out));
        CHECK(out.pointsToSets[p].empty() && out.pointsToSets[q].empty());
        CHECK(out.pointsToSets == solveReferenceOracle({p, q}, cs));
    }

    // 3. Long copy chain p1 -> p2 -> ... -> p15
    {
        std::vector<PointerId> nodes;
        for (std::uint32_t i = 1; i <= 15; ++i) {
            nodes.push_back(PointerId::fromSymbol(i));
        }
        std::vector<InclusionConstraint> cs;
        cs.push_back(InclusionConstraint::makeAddressOf(nodes[0], 1, "main", 1, 0));
        for (std::size_t i = 1; i < nodes.size(); ++i) {
            cs.push_back(InclusionConstraint::makeCopy(
                nodes[i], nodes[i - 1], "main", static_cast<InstructionId>(i + 1), i));
        }
        const ConstraintGraph g = ConstraintGraph::buildFromConstraints(nodes, cs);
        AndersenSolvedState out;
        CHECK(solver.solve(g, cs, nullptr, out));
        CHECK(out.pointsToSets == solveReferenceOracle(nodes, cs));
        CHECK(out.stats.discoveredFacts == 15);
        CHECK(out.pointsToSets[nodes.back()] == PointsToSet::singleton(1));
    }
}

void testDifferentialRandomGraphsAndOrderIndependence() {
    ++gCasesRun;
    using namespace rkcc::alias;
    AndersenSolver solver;
    std::mt19937 rng(20261218u);

    for (int trial = 0; trial < 50; ++trial) {
        const std::size_t numPtrs = 4 + (rng() % 8);
        const std::size_t numObjs = 3 + (rng() % 6);
        const std::size_t numEdges = 5 + (rng() % 18);

        std::vector<PointerId> nodes;
        for (std::uint32_t i = 1; i <= numPtrs; ++i) {
            nodes.push_back(PointerId::fromSymbol(i));
        }

        std::vector<InclusionConstraint> cs;
        InstructionId nextInst = 1;
        for (std::size_t a = 0; a < numPtrs; ++a) {
            if ((rng() % 2) == 0) {
                const MemoryLocationId loc = 1 + static_cast<MemoryLocationId>(rng() % numObjs);
                cs.push_back(InclusionConstraint::makeAddressOf(
                    nodes[a], loc, "main", nextInst++, cs.size()));
            }
        }
        for (std::size_t e = 0; e < numEdges; ++e) {
            const PointerId dst = nodes[rng() % numPtrs];
            const PointerId src = nodes[rng() % numPtrs];
            cs.push_back(InclusionConstraint::makeCopy(dst, src, "main", nextInst++, cs.size()));
        }

        const ConstraintGraph g1 = ConstraintGraph::buildFromConstraints(nodes, cs);
        AndersenSolvedState out1;
        CHECK(solver.solve(g1, cs, nullptr, out1));

        // Shuffle constraint insertion order and verify identical least fixed point
        std::vector<InclusionConstraint> shuffled = cs;
        std::shuffle(shuffled.begin(), shuffled.end(), rng);
        const ConstraintGraph g2 = ConstraintGraph::buildFromConstraints(nodes, shuffled);
        AndersenSolvedState out2;
        CHECK(solver.solve(g2, shuffled, nullptr, out2));

        const auto oracle = solveReferenceOracle(nodes, cs);
        CHECK(out1.pointsToSets == oracle);
        CHECK(out2.pointsToSets == oracle);
    }
}

} // namespace

int main() {
    testCyclesChainsDisconnectedAndSeedless();
    testDifferentialRandomGraphsAndOrderIndependence();

    if (gFailures != 0) {
        std::cerr << "andersen_solver_test FAILED (" << gFailures << " failures)\n";
        return 1;
    }
    std::cout << "andersen_solver_test PASSED (" << gCasesRun << " cases)\n";
    return 0;
}
