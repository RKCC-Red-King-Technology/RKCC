#include "steensgaard/steensgaard_solver.h"

#include <algorithm>
#include <iostream>
#include <map>
#include <queue>
#include <random>
#include <set>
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

using namespace rkcc::alias;

// Independent BFS/DFS connected-components oracle over undirected bipartite/pointer
// equality graph WITHOUT reusing DisjointSet.
std::map<PointerId, std::set<MemoryLocationId>> solveConnectedComponentsOracle(
    const std::vector<PointerId>& seedPointers,
    const std::vector<InclusionConstraint>& constraints) {
    struct Node {
        bool isObj = false;
        PointerId ptr;
        MemoryLocationId loc = 0;

        bool operator<(const Node& other) const noexcept {
            if (isObj != other.isObj) {
                return !isObj && other.isObj;
            }
            if (isObj) {
                return loc < other.loc;
            }
            return ptr < other.ptr;
        }
    };

    std::set<Node> nodes;
    std::map<Node, std::set<Node>> adj;
    std::set<PointerId> allPtrs(seedPointers.begin(), seedPointers.end());

    for (const PointerId& ptr : seedPointers) {
        nodes.insert(Node{false, ptr, 0});
    }
    for (const InclusionConstraint& c : constraints) {
        const Node dst{false, c.destination, 0};
        nodes.insert(dst);
        allPtrs.insert(c.destination);
        if (c.kind == ConstraintKind::AddressOf) {
            const Node obj{true, PointerId{}, c.targetLocation};
            nodes.insert(obj);
            adj[dst].insert(obj);
            adj[obj].insert(dst);
        } else {
            const Node src{false, c.sourcePointer, 0};
            nodes.insert(src);
            allPtrs.insert(c.sourcePointer);
            adj[dst].insert(src);
            adj[src].insert(dst);
        }
    }

    std::set<Node> visited;
    std::map<PointerId, std::set<MemoryLocationId>> expected;
    for (const PointerId& ptr : allPtrs) {
        expected[ptr] = {};
    }

    for (const Node& start : nodes) {
        if (visited.count(start) != 0) {
            continue;
        }
        std::vector<PointerId> compPtrs;
        std::set<MemoryLocationId> compObjs;
        std::queue<Node> q;
        q.push(start);
        visited.insert(start);

        while (!q.empty()) {
            const Node cur = q.front();
            q.pop();
            if (cur.isObj) {
                compObjs.insert(cur.loc);
            } else {
                compPtrs.push_back(cur.ptr);
            }
            const auto it = adj.find(cur);
            if (it != adj.end()) {
                for (const Node& nxt : it->second) {
                    if (visited.insert(nxt).second) {
                        q.push(nxt);
                    }
                }
            }
        }

        for (const PointerId& ptr : compPtrs) {
            expected[ptr] = compObjs;
        }
    }

    return expected;
}

AbstractMemoryModel makeScalarPointerModel(std::size_t scalars, std::size_t pointers) {
    AbstractMemoryModel model;
    for (std::size_t i = 1; i <= scalars; ++i) {
        model.registerObject(static_cast<SymbolId>(i),
                             "v" + std::to_string(i),
                             SemanticType::makeInt(),
                             1,
                             "main",
                             SourceRange{},
                             ObjectKind::StackScalar);
    }
    for (std::size_t i = 1; i <= pointers; ++i) {
        model.registerObject(static_cast<SymbolId>(scalars + i),
                             "p" + std::to_string(i),
                             SemanticType::makeIntPointer(),
                             1,
                             "main",
                             SourceRange{},
                             ObjectKind::StackPointer);
    }
    return model;
}

void verifyAgainstOracle(const std::vector<PointerId>& seedPointers,
                         const std::vector<MemoryLocationId>& seedObjects,
                         const std::vector<InclusionConstraint>& constraints,
                         const AbstractMemoryModel* model) {
    DiagnosticEngine diag;
    SteensgaardSolver solver(diag);
    SteensgaardSolvedState solved;
    CHECK(solver.solve(seedPointers, seedObjects, constraints, model, solved));
    CHECK(!diag.hasErrors());

    const auto expected = solveConnectedComponentsOracle(seedPointers, constraints);
    CHECK(solved.expandedPointsToSets.size() == expected.size());
    for (const auto& [ptr, expLocs] : expected) {
        const auto it = solved.expandedPointsToSets.find(ptr);
        CHECK(it != solved.expandedPointsToSets.end());
        if (it != solved.expandedPointsToSets.end()) {
            const std::vector<MemoryLocationId>& actualVec = it->second.elements();
            std::set<MemoryLocationId> actualSet(actualVec.begin(), actualVec.end());
            CHECK(actualSet == expLocs);
        }
    }
}

void testHandwrittenUnificationCases() {
    ++gCasesRun;
    const auto model = makeScalarPointerModel(4, 5);
    const PointerId p1 = PointerId::fromSymbol(5);
    const PointerId p2 = PointerId::fromSymbol(6);
    const PointerId p3 = PointerId::fromSymbol(7);
    const PointerId p4 = PointerId::fromSymbol(8);
    const PointerId p5 = PointerId::fromSymbol(9);

    // 1. Empty / unseeded isolated pointers
    verifyAgainstOracle({p1, p2}, {1, 2}, {}, &model);

    // 2. Shared concrete target must unify pointer classes (Test 9 pattern):
    // p1 = &v1, p2 = &v1, p1 = &v2  => both p1 and p2 get {v1, v2}
    verifyAgainstOracle(
        {p1, p2, p3},
        {1, 2, 3},
        {
            InclusionConstraint::makeAddressOf(p1, 1, "main", 1, 1),
            InclusionConstraint::makeAddressOf(p2, 1, "main", 2, 2),
            InclusionConstraint::makeAddressOf(p1, 2, "main", 3, 3),
        },
        &model);

    // 3. Pointer-copy cycles + duplicates + unseeded pointers
    verifyAgainstOracle(
        {p1},
        {},
        {
            InclusionConstraint::makeCopy(p1, p2, "main", 1, 1),
            InclusionConstraint::makeCopy(p2, p3, "main", 2, 2),
            InclusionConstraint::makeCopy(p3, p1, "main", 3, 3),
            InclusionConstraint::makeAddressOf(p3, 4, "main", 4, 4),
            InclusionConstraint::makeCopy(p1, p2, "main", 5, 5),
            InclusionConstraint::makeCopy(p4, p5, "main", 6, 6),
        },
        &model);
}

void testDeterministicOrderInvariance() {
    ++gCasesRun;
    const auto model = makeScalarPointerModel(4, 4);
    const PointerId p1 = PointerId::fromSymbol(5);
    const PointerId p2 = PointerId::fromSymbol(6);
    const PointerId p3 = PointerId::fromSymbol(7);
    const PointerId p4 = PointerId::fromSymbol(8);

    std::vector<InclusionConstraint> base{
        InclusionConstraint::makeAddressOf(p1, 1, "main", 1, 1),
        InclusionConstraint::makeAddressOf(p2, 2, "main", 2, 2),
        InclusionConstraint::makeCopy(p3, p1, "main", 3, 3),
        InclusionConstraint::makeCopy(p3, p2, "main", 4, 4),
        InclusionConstraint::makeAddressOf(p4, 3, "main", 5, 5),
    };

    DiagnosticEngine d1;
    SteensgaardSolver s1(d1);
    SteensgaardSolvedState st1;
    CHECK(s1.solve({p1, p2, p3, p4}, {1, 2, 3, 4}, base, &model, st1));

    std::vector<InclusionConstraint> reversed(base.rbegin(), base.rend());
    DiagnosticEngine d2;
    SteensgaardSolver s2(d2);
    SteensgaardSolvedState st2;
    CHECK(s2.solve({p4, p3, p2, p1}, {4, 3, 2, 1}, reversed, &model, st2));

    CHECK(st1.equivalenceClasses.size() == st2.equivalenceClasses.size());
    for (std::size_t i = 0; i < st1.equivalenceClasses.size(); ++i) {
        CHECK(st1.equivalenceClasses[i].classId == st2.equivalenceClasses[i].classId);
        CHECK(st1.equivalenceClasses[i].pointers == st2.equivalenceClasses[i].pointers);
        CHECK(st1.equivalenceClasses[i].concreteTargets ==
              st2.equivalenceClasses[i].concreteTargets);
    }
    CHECK(st1.pointerToClassId == st2.pointerToClassId);
}

void testSeededRandomGraphsAgainstOracle() {
    ++gCasesRun;
    constexpr int kTrials = 60;
    std::mt19937 rng(20261218u);

    for (int trial = 0; trial < kTrials; ++trial) {
        const std::size_t numScalars = 2 + static_cast<std::size_t>(trial % 5);
        const std::size_t numPointers = 2 + static_cast<std::size_t>((trial * 3) % 7);
        const auto model = makeScalarPointerModel(numScalars, numPointers);

        std::vector<PointerId> seedPtrs;
        for (std::size_t i = 1; i <= numPointers; ++i) {
            seedPtrs.push_back(PointerId::fromSymbol(static_cast<SymbolId>(numScalars + i)));
        }
        std::vector<MemoryLocationId> seedObjs;
        for (std::size_t i = 1; i <= numScalars; ++i) {
            seedObjs.push_back(static_cast<MemoryLocationId>(i));
        }

        std::uniform_int_distribution<std::size_t> ptrDist(0, numPointers - 1);
        std::uniform_int_distribution<std::size_t> objDist(0, numScalars - 1);
        std::uniform_int_distribution<int> kindDist(0, 1);

        const std::size_t numConstraints = 1 + static_cast<std::size_t>(trial % 15);
        std::vector<InclusionConstraint> constraints;
        for (std::size_t c = 0; c < numConstraints; ++c) {
            const PointerId dst = seedPtrs[ptrDist(rng)];
            if (kindDist(rng) == 0) {
                constraints.push_back(InclusionConstraint::makeAddressOf(
                    dst, seedObjs[objDist(rng)], "main",
                    static_cast<InstructionId>(c + 1), static_cast<ProgramPoint>(c + 1)));
            } else {
                const PointerId src = seedPtrs[ptrDist(rng)];
                constraints.push_back(InclusionConstraint::makeCopy(
                    dst, src, "main",
                    static_cast<InstructionId>(c + 1), static_cast<ProgramPoint>(c + 1)));
            }
        }

        verifyAgainstOracle(seedPtrs, seedObjs, constraints, &model);
    }
}

void testSolverDiagnosticsForInvalidInputs() {
    ++gCasesRun;
    const auto model = makeScalarPointerModel(1, 2);
    const PointerId validPtr = PointerId::fromSymbol(2);
    const PointerId pointerSlotObjPtr = PointerId::fromSymbol(3);
    const PointerId invalidPtr;

    {
        DiagnosticEngine diag;
        SteensgaardSolver solver(diag);
        SteensgaardSolvedState state;
        CHECK(!solver.solve({invalidPtr}, {}, {}, &model, state));
        CHECK(diag.hasErrors());
        CHECK(diag.diagnostics()[0].code == "STE-001");
    }

    {
        DiagnosticEngine diag;
        SteensgaardSolver solver(diag);
        SteensgaardSolvedState state;
        CHECK(!solver.solve({validPtr}, {kInvalidMemoryLocationId}, {}, &model, state));
        CHECK(diag.hasErrors());
        CHECK(diag.diagnostics()[0].code == "STE-002");
    }

    {
        // Constraint pointing to a StackPointer storage slot (location 2) instead of scalar (1)
        // must fail with STE-002.
        DiagnosticEngine diag;
        SteensgaardSolver solver(diag);
        SteensgaardSolvedState state;
        const std::vector<InclusionConstraint> bad{
            InclusionConstraint::makeAddressOf(pointerSlotObjPtr, 2, "main", 1, 1),
        };
        CHECK(!solver.solve({pointerSlotObjPtr}, {1}, bad, &model, state));
        CHECK(diag.hasErrors());
        CHECK(diag.diagnostics()[0].code == "STE-002");
    }
}

} // namespace

int main() {
    testHandwrittenUnificationCases();
    testDeterministicOrderInvariance();
    testSeededRandomGraphsAgainstOracle();
    testSolverDiagnosticsForInvalidInputs();

    if (gFailures != 0) {
        std::cerr << "steensgaard_solver_test FAILED (" << gFailures << " failures)\n";
        return 1;
    }
    std::cout << "steensgaard_solver_test PASSED (" << gCasesRun << " cases)\n";
    return 0;
}
