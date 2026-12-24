#include "alias_analysis.h"
#include "andersen/andersen_solver.h"
#include "andersen/constraint_graph.h"
#include "steensgaard/disjoint_set.h"
#include "steensgaard/steensgaard_solver.h"

#include <iostream>
#include <set>
#include <string>
#include <vector>

namespace {

using namespace rkcc::alias;

int gTotalAssertions = 0;
int gFailedAssertions = 0;
int gFocusedCases = 0;

void checkImpl(bool cond, const char* expr, int line) {
    ++gTotalAssertions;
    if (!cond) {
        std::cerr << "FAIL line " << line << ": " << expr << '\n';
        ++gFailedAssertions;
    }
}

#define CHECK(cond) checkImpl((cond), #cond, __LINE__)

const PointsToEntry* findByName(const std::vector<PointsToEntry>& entries, const std::string& n) {
    for (const auto& e : entries) {
        if (e.pointerName == n) {
            return &e;
        }
    }
    return nullptr;
}

std::set<std::string> targetSet(const PointsToEntry* e) {
    if (e == nullptr) {
        return {};
    }
    return std::set<std::string>(e->targetNames.begin(), e->targetNames.end());
}

void testSelfCopyDuplicateConstraintsAndReassignment() {
    ++gFocusedCases;
    Analyzer analyzer;

    // 1. Self-copy + duplicate AddressOf + duplicate Copy across all 3 algorithms
    const std::string dupCode =
        "int main() {\n"
        "    int a = 10;\n"
        "    int *p = &a;\n"
        "    p = p;\n"
        "    p = &a;\n"
        "    int *q = p;\n"
        "    q = p;\n"
        "    return 0;\n"
        "}\n";

    for (AnalysisAlgorithm algo :
         {AnalysisAlgorithm::Sequential, AnalysisAlgorithm::Andersen, AnalysisAlgorithm::Steensgaard}) {
        AnalysisOptions opts;
        opts.algorithm = algo;
        const AnalysisResult r = analyzer.analyzeSource(dupCode, opts);
        CHECK(r.ok());
        CHECK(targetSet(findByName(r.pointsToSets(), "p")) == std::set<std::string>{"a"});
        CHECK(targetSet(findByName(r.pointsToSets(), "q")) == std::set<std::string>{"a"});
        CHECK(*r.queryAlias("p", "q").kind == AliasKind::MustAlias);
    }

    // 2. Standalone reassignment without pointer copy: p = &a; p = &b;
    const std::string soloReassign =
        "int main() { int a = 1; int b = 2; int *p = &a; p = &b; return 0; }\n";
    {
        const AnalysisResult seq = analyzer.analyzeSource(soloReassign);
        AnalysisOptions andOpts;
        andOpts.algorithm = AnalysisAlgorithm::Andersen;
        const AnalysisResult andR = analyzer.analyzeSource(soloReassign, andOpts);
        AnalysisOptions stOpts;
        stOpts.algorithm = AnalysisAlgorithm::Steensgaard;
        const AnalysisResult stR = analyzer.analyzeSource(soloReassign, stOpts);

        CHECK(seq.ok() && andR.ok() && stR.ok());
        CHECK(seq.formatTAC() == andR.formatTAC() && andR.formatTAC() == stR.formatTAC());
        CHECK(targetSet(findByName(seq.pointsToSets(), "p")) == std::set<std::string>{"b"});
        CHECK(targetSet(findByName(andR.pointsToSets(), "p")) == (std::set<std::string>{"a", "b"}));
        CHECK(targetSet(findByName(stR.pointsToSets(), "p")) == (std::set<std::string>{"a", "b"}));
    }
}

void testSharedConcreteTargetAndMultipleOutgoingAndersenEdges() {
    ++gFocusedCases;
    Analyzer analyzer;

    // 1. Shared concrete target: p=&a; q=&a; p=&b;
    // Andersen preserves q -> {a}, Steensgaard collapses {p, q} -> {a, b}.
    const std::string sharedTarget =
        "int main() { int a = 1; int b = 2; int *p = &a; int *q = &a; p = &b; return 0; }\n";
    const AnalysisResult seq = analyzer.analyzeSource(sharedTarget);
    AnalysisOptions andOpts;
    andOpts.algorithm = AnalysisAlgorithm::Andersen;
    const AnalysisResult andR = analyzer.analyzeSource(sharedTarget, andOpts);
    AnalysisOptions stOpts;
    stOpts.algorithm = AnalysisAlgorithm::Steensgaard;
    const AnalysisResult stR = analyzer.analyzeSource(sharedTarget, stOpts);

    CHECK(seq.ok() && andR.ok() && stR.ok());
    CHECK(targetSet(findByName(seq.pointsToSets(), "p")) == std::set<std::string>{"b"});
    CHECK(targetSet(findByName(seq.pointsToSets(), "q")) == std::set<std::string>{"a"});
    CHECK(*seq.queryAlias("p", "q").kind == AliasKind::NoAlias);

    CHECK(targetSet(findByName(andR.pointsToSets(), "p")) == (std::set<std::string>{"a", "b"}));
    CHECK(targetSet(findByName(andR.pointsToSets(), "q")) == std::set<std::string>{"a"});
    CHECK(*andR.queryAlias("p", "q").kind == AliasKind::MayAlias);

    CHECK(targetSet(findByName(stR.pointsToSets(), "p")) == (std::set<std::string>{"a", "b"}));
    CHECK(targetSet(findByName(stR.pointsToSets(), "q")) == (std::set<std::string>{"a", "b"}));
    CHECK(stR.equivalenceClasses().size() == 1);
    CHECK(*stR.queryAlias("p", "q").kind == AliasKind::MayAlias);

    // 2. Multiple outgoing Andersen inclusion edges from p: q = p; r = p; q = &b;
    const std::string fanOut =
        "int main() {\n"
        "    int a = 1; int b = 2;\n"
        "    int *p = &a; int *q = p; int *r = p;\n"
        "    q = &b;\n"
        "    return 0;\n"
        "}\n";
    const AnalysisResult fanAnd = analyzer.analyzeSource(fanOut, andOpts);
    const AnalysisResult fanSt = analyzer.analyzeSource(fanOut, stOpts);
    CHECK(fanAnd.ok() && fanSt.ok());
    CHECK(fanAnd.statistics().uniqueEdges == 2);
    CHECK(targetSet(findByName(fanAnd.pointsToSets(), "p")) == std::set<std::string>{"a"});
    CHECK(targetSet(findByName(fanAnd.pointsToSets(), "r")) == std::set<std::string>{"a"});
    CHECK(targetSet(findByName(fanAnd.pointsToSets(), "q")) == (std::set<std::string>{"a", "b"}));
    CHECK(*fanAnd.queryAlias("p", "r").kind == AliasKind::MustAlias);
    // Steensgaard collapses all three via p
    CHECK(*fanSt.queryAlias("p", "r").kind == AliasKind::MayAlias);
}

void testEmptyGraphSeedlessCyclesDisconnectedDsuAndInvalidIds() {
    ++gFocusedCases;
    Analyzer analyzer;

    // 1. Function with zero pointers / zero pointer constraints across all 3 algorithms
    const std::string noPtrs = "int main() { int a = 10; int b = a + 5; return b; }\n";
    for (AnalysisAlgorithm algo :
         {AnalysisAlgorithm::Sequential, AnalysisAlgorithm::Andersen, AnalysisAlgorithm::Steensgaard}) {
        AnalysisOptions opts;
        opts.algorithm = algo;
        const AnalysisResult r = analyzer.analyzeSource(noPtrs, opts);
        CHECK(r.ok());
        CHECK(r.pointsToSets().empty());
        CHECK(r.equivalenceClasses().empty());
        CHECK(r.pairwiseAliases().empty());
    }

    // 2. White-box seedless cycles on AndersenSolver & SteensgaardSolver
    {
        const PointerId p1 = PointerId::fromSymbol(10);
        const PointerId p2 = PointerId::fromSymbol(11);
        const std::vector<InclusionConstraint> cycle{
            InclusionConstraint::makeCopy(p1, p2, "main", 1, 1),
            InclusionConstraint::makeCopy(p2, p1, "main", 2, 2),
        };
        const ConstraintGraph g = ConstraintGraph::buildFromConstraints({p1, p2}, cycle);
        AndersenSolver andSolver;
        AndersenSolvedState andOut;
        CHECK(andSolver.solve(g, cycle, nullptr, andOut));
        CHECK(andOut.pointsToSets.at(p1).empty() && andOut.pointsToSets.at(p2).empty());

        SteensgaardSolver stSolver;
        SteensgaardSolvedState stOut;
        CHECK(stSolver.solve({p1, p2}, {}, cycle, nullptr, stOut));
        CHECK(stOut.equivalenceClasses.size() == 1);
        CHECK(stOut.expandedPointsToSets.at(p1).empty() &&
              stOut.expandedPointsToSets.at(p2).empty());
    }

    // 3. Disconnected DSU components & invalid IDs
    {
        DisjointSet dsu(4);
        CHECK(dsu.unite(0, 1));
        CHECK(dsu.unite(2, 3));
        CHECK(dsu.classCount() == 2);
        CHECK(!dsu.connected(0, 3));
        CHECK(!dsu.find(99).has_value());

        DiagnosticEngine diag;
        SteensgaardSolver solver(diag);
        SteensgaardSolvedState stOut;
        CHECK(!solver.solve({PointerId{}}, {}, {}, nullptr, stOut));
        CHECK(diag.hasErrors());

        DiagnosticEngine diag2;
        SteensgaardSolver solver2(diag2);
        SteensgaardSolvedState stOut2;
        CHECK(!solver2.solve({}, {kInvalidMemoryLocationId}, {}, nullptr, stOut2));
        CHECK(diag2.hasErrors());
    }
}

void testAllNegativeAndInvalidQueryEdgeCasesAcrossAlgorithms() {
    ++gFocusedCases;
    Analyzer analyzer;

    const std::vector<std::string> invalidPrograms = {
        "int main() { int a = 10; return 0; /* unterminated\n", // Lexical error
        "int main() { int a = 10 return 0; }\n",                 // Parser error
        "int main() { x = 10; return 0; }\n",                    // Undeclared variable
        "int main() { int a = 10; int *p = &a; int **pp = &p; return 0; }\n", // Unsupported int**
        "int main() { int a = 10; int x = *a; return 0; }\n",    // Invalid dereference
    };

    for (const std::string& badCode : invalidPrograms) {
        for (AnalysisAlgorithm algo :
             {AnalysisAlgorithm::Sequential, AnalysisAlgorithm::Andersen, AnalysisAlgorithm::Steensgaard}) {
            AnalysisOptions opts;
            opts.algorithm = algo;
            const AnalysisResult res = analyzer.analyzeSource(badCode, opts);
            CHECK(!res.ok());
            CHECK(res.tacLines().empty());
            CHECK(res.pointsToSets().empty());
            CHECK(!res.diagnostics().empty());
        }
    }

    // Ambiguous shadowed pointer name across all 3 algorithms + missing file + invalid option
    const std::string ambCode =
        "int main() {\n"
        "    int a = 1; int b = 2;\n"
        "    int *p = &a;\n"
        "    { int *s = &a; }\n"
        "    { int *s = &b; }\n"
        "    return 0;\n"
        "}\n";
    for (AnalysisAlgorithm algo :
         {AnalysisAlgorithm::Sequential, AnalysisAlgorithm::Andersen, AnalysisAlgorithm::Steensgaard}) {
        AnalysisOptions opts;
        opts.algorithm = algo;
        const AnalysisResult r = analyzer.analyzeSource(ambCode, opts);
        CHECK(r.ok());
        const auto q = r.queryAlias("p", "s");
        CHECK(!q.succeeded());
        CHECK(q.status == AliasQueryStatus::AmbiguousSymbol);

        const auto missingFile = analyzer.analyzeFile("missing_rkcc_fixture_xyz.cpp", opts);
        CHECK(!missingFile.ok());
        CHECK(!missingFile.diagnostics().empty());
    }

    AnalysisOptions invalidAlgo;
    invalidAlgo.algorithm = static_cast<AnalysisAlgorithm>(4242);
    const AnalysisResult badOptsRes =
        analyzer.analyzeSource("int main() { return 0; }\n", invalidAlgo);
    CHECK(!badOptsRes.ok());
    CHECK(!badOptsRes.diagnostics().empty());
    CHECK(badOptsRes.diagnostics().front().code == "API-002");
}

void testDeterministicDifferentialSourceCorpus() {
    ++gFocusedCases;
    Analyzer analyzer;

    const std::vector<std::string> corpus = {
        "int main() { int a=1; int *p=&a; return 0; }\n",
        "int main() { int a=1; int b=2; int *p=&a; p=&b; return 0; }\n",
        "int main() { int a=1; int b=2; int *p=&a; int *q=&a; p=&b; return 0; }\n",
        "int main() { int a=1; int b=2; int c=3; int *p=&a; int *q=&b; int *r=&c; q=p; r=q; p=r; return 0; }\n",
        "int main() { int a=1; int b=2; int *p=&a; int *q=&b; int *r=p; int *s=q; r=s; *r=42; return 0; }\n",
        "int main() { int a=1; int b=2; int *p=&a; int *q=p; p=&b; q=&a; return 0; }\n",
        "int main() { int a=1; int *p=&a; return 0; int *q=&a; p=q; }\n",
        "int main() { int a=1; int b=2; int *p=&a; int *q=&b; int *r=p; int *s=q; *p=*s+1; return *q; }\n",
        "int main() { int x=1; int *p=&x; { int y=2; int *q=&y; } return 0; }\n",
        "int main() { int a=1; int b=2; int *p=&a; int *q=&b; p=q; q=p; return 0; }\n",
    };

    for (const std::string& src : corpus) {
        AnalysisOptions andOpts;
        andOpts.algorithm = AnalysisAlgorithm::Andersen;
        AnalysisOptions stOpts;
        stOpts.algorithm = AnalysisAlgorithm::Steensgaard;

        const AnalysisResult seq = analyzer.analyzeSource(src);
        const AnalysisResult andR = analyzer.analyzeSource(src, andOpts);
        const AnalysisResult stR = analyzer.analyzeSource(src, stOpts);

        CHECK(seq.ok() && andR.ok() && stR.ok());
        CHECK(seq.formatTAC() == andR.formatTAC());
        CHECK(andR.formatTAC() == stR.formatTAC());

        // Containment AndersenPointsTo(p) <= SteensgaardPointsTo(p)
        const auto andPts = andR.pointsToSets();
        const auto stPts = stR.pointsToSets();
        for (const auto& ae : andPts) {
            const auto* se = findByName(stPts, ae.pointerName);
            CHECK(se != nullptr);
            if (se != nullptr) {
                const auto andTargets = targetSet(&ae);
                const auto stTargets = targetSet(se);
                for (const auto& name : andTargets) {
                    CHECK(stTargets.count(name) == 1);
                }
            }
        }

        // Pairwise NoAlias monotonicity: Steensgaard NoAlias ==> Andersen NoAlias
        const auto andPairs = andR.pairwiseAliases();
        const auto stPairs = stR.pairwiseAliases();
        CHECK(andPairs.size() == stPairs.size());
        for (std::size_t i = 0; i < stPairs.size(); ++i) {
            if (stPairs[i].succeeded() && *stPairs[i].kind == AliasKind::NoAlias) {
                CHECK(andPairs[i].succeeded() && *andPairs[i].kind == AliasKind::NoAlias);
            }
        }
    }
}

void testReliabilityAndBoundaryStressAcrossAlgorithms() {
    ++gFocusedCases;

    // 1. Analyzer lifetime independence & empty source handling across all 3 algorithms
    AnalysisResult savedSeq;
    AnalysisResult savedAnd;
    AnalysisResult savedSt;
    {
        std::string transientSource =
            "int main() { int a = 7; int *p = &a; int *q = p; return 0; }\n";
        Analyzer transientAnalyzer;
        savedSeq = transientAnalyzer.analyzeSource(transientSource);

        AnalysisOptions andOpts;
        andOpts.algorithm = AnalysisAlgorithm::Andersen;
        savedAnd = transientAnalyzer.analyzeSource(transientSource, andOpts);

        AnalysisOptions stOpts;
        stOpts.algorithm = AnalysisAlgorithm::Steensgaard;
        savedSt = transientAnalyzer.analyzeSource(transientSource, stOpts);

        for (AnalysisAlgorithm algo :
             {AnalysisAlgorithm::Sequential, AnalysisAlgorithm::Andersen, AnalysisAlgorithm::Steensgaard}) {
            AnalysisOptions emptyOpts;
            emptyOpts.algorithm = algo;
            const AnalysisResult emptyRes = transientAnalyzer.analyzeSource("", emptyOpts);
            CHECK(!emptyRes.ok());
            CHECK(emptyRes.tacLines().empty());
            CHECK(emptyRes.pointsToSets().empty());
            CHECK(!emptyRes.diagnostics().empty());
        }
        transientSource.assign(transientSource.size(), 'X');
    }
    CHECK(savedSeq.ok() && savedAnd.ok() && savedSt.ok());
    CHECK(*savedSeq.queryAlias("p", "q").kind == AliasKind::MustAlias);
    CHECK(*savedAnd.queryAlias("p", "q").kind == AliasKind::MustAlias);
    CHECK(*savedSt.queryAlias("p", "q").kind == AliasKind::MustAlias);
    CHECK(savedSeq.queryAlias("p", "q", "missing_fn").status == AliasQueryStatus::UnknownFunction);

    // 2. Bounded 60-variable copy chain across all 3 algorithms
    std::string chainSrc = "int main() {\n    int a = 1;\n    int *p0 = &a;\n";
    for (int i = 1; i <= 59; ++i) {
        chainSrc += "    int *p" + std::to_string(i) + " = p" + std::to_string(i - 1) + ";\n";
    }
    chainSrc += "    return 0;\n}\n";

    Analyzer analyzer;
    for (AnalysisAlgorithm algo :
         {AnalysisAlgorithm::Sequential, AnalysisAlgorithm::Andersen, AnalysisAlgorithm::Steensgaard}) {
        AnalysisOptions opts;
        opts.algorithm = algo;
        const AnalysisResult r = analyzer.analyzeSource(chainSrc, opts);
        CHECK(r.ok());
        CHECK(r.pointsToSets().size() == 60);
        CHECK(*r.queryAlias("p0", "p59").kind == AliasKind::MustAlias);
        if (algo == AnalysisAlgorithm::Steensgaard) {
            CHECK(r.equivalenceClasses().size() == 1);
            CHECK(r.equivalenceClasses()[0].pointerNames.size() == 60);
        }
    }

    // 3. Multiple nested scope exits & expired target followed by valid reassignment
    const std::string nestedExpiredThenValid =
        "int main() {\n"
        "    int a = 1;\n"
        "    int *p = &a;\n"
        "    {\n"
        "        {\n"
        "            int b = 2;\n"
        "            p = &b;\n"
        "        }\n"
        "    }\n"
        "    p = &a;\n"
        "    return 0;\n"
        "}\n";
    {
        const AnalysisResult seq = analyzer.analyzeSource(nestedExpiredThenValid);
        AnalysisOptions andOpts;
        andOpts.algorithm = AnalysisAlgorithm::Andersen;
        const AnalysisResult andR = analyzer.analyzeSource(nestedExpiredThenValid, andOpts);
        AnalysisOptions stOpts;
        stOpts.algorithm = AnalysisAlgorithm::Steensgaard;
        const AnalysisResult stR = analyzer.analyzeSource(nestedExpiredThenValid, stOpts);

        CHECK(seq.ok() && andR.ok() && stR.ok());
        const auto seqPts = seq.pointsToSets();
        const auto andPts = andR.pointsToSets();
        const auto stPts = stR.pointsToSets();
        const PointsToEntry* seqP = findByName(seqPts, "p");
        const PointsToEntry* andP = findByName(andPts, "p");
        const PointsToEntry* stP = findByName(stPts, "p");
        CHECK(seqP != nullptr && !seqP->mayPointToExpired);
        CHECK(targetSet(seqP) == std::set<std::string>{"a"});
        CHECK(andP != nullptr && andP->mayPointToExpired);
        CHECK(targetSet(andP) == (std::set<std::string>{"a", "b"}));
        CHECK(stP != nullptr && stP->mayPointToExpired);
        CHECK(targetSet(stP) == (std::set<std::string>{"a", "b"}));
    }
}

} // namespace

int main() {
    testSelfCopyDuplicateConstraintsAndReassignment();
    testSharedConcreteTargetAndMultipleOutgoingAndersenEdges();
    testEmptyGraphSeedlessCyclesDisconnectedDsuAndInvalidIds();
    testAllNegativeAndInvalidQueryEdgeCasesAcrossAlgorithms();
    testDeterministicDifferentialSourceCorpus();
    testReliabilityAndBoundaryStressAcrossAlgorithms();

    std::cout << "cross_algorithm_focused_test summary: cases=" << gFocusedCases
              << ", total_assertions=" << gTotalAssertions
              << ", failed_assertions=" << gFailedAssertions << '\n';

    if (gFailedAssertions != 0) {
        std::cerr << "cross_algorithm_focused_test FAILED\n";
        return 1;
    }
    std::cout << "cross_algorithm_focused_test PASSED (" << gFocusedCases << " cases)\n";
    return 0;
}
