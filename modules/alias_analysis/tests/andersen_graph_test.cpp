#include "andersen/constraint_graph.h"

#include <iostream>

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

void testGraphNodesEdgesAndCycles() {
    ++gCasesRun;
    using namespace rkcc::alias;

    ConstraintGraph emptyGraph;
    CHECK(emptyGraph.empty());
    CHECK(emptyGraph.nodeCount() == 0);
    CHECK(emptyGraph.edgeCount() == 0);

    const PointerId p = PointerId::fromSymbol(1);
    const PointerId q = PointerId::fromSymbol(2);
    const PointerId r = PointerId::fromSymbol(3);
    const PointerId isolated = PointerId::fromSymbol(4);

    // Build edges q = p (p -> q), r = p (p -> r), p = q (q -> p), p = p (p -> p)
    std::vector<InclusionConstraint> constraints = {
        InclusionConstraint::makeCopy(q, p, "main", 1, 0),
        InclusionConstraint::makeCopy(q, p, "main", 2, 1), // duplicate edge
        InclusionConstraint::makeCopy(r, p, "main", 3, 2),
        InclusionConstraint::makeCopy(p, q, "main", 4, 3), // cycle p <-> q
        InclusionConstraint::makeCopy(p, p, "main", 5, 4), // self-loop
    };

    const ConstraintGraph graph =
        ConstraintGraph::buildFromConstraints({p, q, r, isolated}, constraints);
    CHECK(!graph.empty());
    CHECK(graph.nodeCount() == 4);
    CHECK(graph.edgeCount() == 4); // (p->q), (p->r), (q->p), (p->p) deduplicated
    CHECK(graph.hasNode(isolated));
    CHECK(graph.hasEdge(p, q));
    CHECK(graph.hasEdge(q, p));
    CHECK(graph.hasEdge(p, r));
    CHECK(graph.hasEdge(p, p));
    CHECK(!graph.hasEdge(r, p));
    CHECK(graph.outgoing(isolated).empty());
    CHECK(graph.outgoing(p).size() == 3);
    CHECK(graph.incoming(q).size() == 1);
    CHECK(graph.incoming(p).size() == 2); // q->p and p->p
}

} // namespace

int main() {
    testGraphNodesEdgesAndCycles();

    if (gFailures != 0) {
        std::cerr << "andersen_graph_test FAILED (" << gFailures << " failures)\n";
        return 1;
    }
    std::cout << "andersen_graph_test PASSED (" << gCasesRun << " cases)\n";
    return 0;
}
