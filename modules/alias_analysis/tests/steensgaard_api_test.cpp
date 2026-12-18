#include "alias_analysis.h"

#include <iostream>
#include <sstream>
#include <string>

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

void testThreeWayAlgorithmComparisonAndTacPreservation() {
    ++gCasesRun;
    using namespace rkcc::alias;

    const std::string code =
        "int main() {\n"
        "    int a = 1;\n"
        "    int b = 2;\n"
        "    int *p = &a;\n"
        "    int *q = &b;\n"
        "    int *r = p;\n"
        "    r = q;\n"
        "    return 0;\n"
        "}\n";

    Analyzer analyzer;

    // Default remains Sequential
    const AnalysisResult seqRes = analyzer.analyzeSource(code);
    CHECK(seqRes.ok());
    CHECK(seqRes.algorithm() == AnalysisAlgorithm::Sequential);
    CHECK(seqRes.equivalenceClasses().empty());
    CHECK(*seqRes.queryAlias("p", "q").kind == AliasKind::NoAlias);
    CHECK(*seqRes.queryAlias("p", "r").kind == AliasKind::NoAlias);
    CHECK(*seqRes.queryAlias("q", "r").kind == AliasKind::MustAlias);

    // Andersen
    AnalysisOptions andOpts;
    andOpts.algorithm = AnalysisAlgorithm::Andersen;
    andOpts.includeConstraintsReport = true;
    const AnalysisResult andRes = analyzer.analyzeSource(code, andOpts);
    CHECK(andRes.ok());
    CHECK(andRes.algorithm() == AnalysisAlgorithm::Andersen);
    CHECK(andRes.equivalenceClasses().empty());
    CHECK(*andRes.queryAlias("p", "q").kind == AliasKind::NoAlias);
    CHECK(*andRes.queryAlias("p", "r").kind == AliasKind::MayAlias);
    CHECK(*andRes.queryAlias("q", "r").kind == AliasKind::MayAlias);

    // Steensgaard
    AnalysisOptions stOpts;
    stOpts.algorithm = AnalysisAlgorithm::Steensgaard;
    stOpts.includeExplanations = true;
    stOpts.includeConstraintsReport = true;
    const AnalysisResult stRes = analyzer.analyzeSource(code, stOpts);
    CHECK(stRes.ok());
    CHECK(stRes.algorithm() == AnalysisAlgorithm::Steensgaard);
    CHECK(*stRes.queryAlias("p", "q").kind == AliasKind::MayAlias);
    CHECK(*stRes.queryAlias("p", "r").kind == AliasKind::MayAlias);
    CHECK(*stRes.queryAlias("q", "r").kind == AliasKind::MayAlias);

    // Exact TAC preservation across all three algorithms
    CHECK(stRes.formatTAC() == seqRes.formatTAC());
    CHECK(stRes.formatTAC() == andRes.formatTAC());
    CHECK(stRes.tacLines() == seqRes.tacLines());

    // Equivalence class public API & statistics
    const auto classes = stRes.equivalenceClasses();
    CHECK(classes.size() == 1);
    CHECK(classes[0].classId == 1);
    CHECK(classes[0].pointerNames.size() == 3);
    CHECK(classes[0].targetNames.size() == 2);

    const auto& stats = stRes.statistics();
    CHECK(stats.pointerNodes == 3);
    CHECK(stats.concreteObjectNodes == 2);
    CHECK(stats.addressOfConstraints == 2);
    CHECK(stats.copyConstraints == 2);
    CHECK(stats.equivalenceClassCount == 1);
    CHECK(stats.maxClassSize == 5);
    CHECK(stats.unionAttempts >= 4);
    CHECK(stats.successfulUnions >= 3);
    CHECK(stats.findOperations >= 4);

    // Public reports & print helpers
    CHECK(stRes.formatConstraintsReport().find("Equivalence Classes") != std::string::npos);
    CHECK(stRes.formatPointsToReport().find("Steensgaard") != std::string::npos);
    std::ostringstream os;
    stRes.printAliasReport(os);
    CHECK(os.str().find("MayAlias") != std::string::npos);
}

void testUnsupportedQueriesInvalidOptionsFailedBuildAndDeterminism() {
    ++gCasesRun;
    using namespace rkcc::alias;

    Analyzer analyzer;
    const std::string code = "int main() { int a = 1; int *p = &a; int *q = p; return 0; }\n";

    AnalysisOptions stOpts;
    stOpts.algorithm = AnalysisAlgorithm::Steensgaard;

    const AnalysisResult r1 = analyzer.analyzeSource(code, stOpts);
    const AnalysisResult r2 = analyzer.analyzeSource(code, stOpts);
    CHECK(r1.ok() && r2.ok());
    CHECK(r1.formatPointsToReport() == r2.formatPointsToReport());
    CHECK(r1.formatAliasReport() == r2.formatAliasReport());
    CHECK(r1.formatConstraintsReport() == r2.formatConstraintsReport());

    // Program-point query unsupported in flow-insensitive Steensgaard mode
    const auto instId = r1.instructionIdAtProgramPoint(1);
    CHECK(instId.has_value());
    const auto ppQuery = r1.queryAlias(
        "p", "q", ProgramPointSelection::BeforeInstruction, *instId);
    CHECK(!ppQuery.succeeded());
    CHECK(ppQuery.status == AliasQueryStatus::UnsupportedQueryContext);
    CHECK(r1.pointsToSetsAt(*instId, ProgramPointSelection::AfterInstruction).empty());

    // Unknown pointer lookup
    CHECK(!r1.findPointerId("missing").has_value());

    // Failed compilation with Steensgaard selected
    const AnalysisResult badCompile = analyzer.analyzeSource("int main() { unknown x; }", stOpts);
    CHECK(!badCompile.ok());
    CHECK(badCompile.equivalenceClasses().empty());
    CHECK(!badCompile.diagnostics().empty());

    // Invalid algorithm enum rejected
    AnalysisOptions badAlgo;
    badAlgo.algorithm = static_cast<AnalysisAlgorithm>(777);
    const AnalysisResult badAlgoRes = analyzer.analyzeSource(code, badAlgo);
    CHECK(!badAlgoRes.ok());
    CHECK(!badAlgoRes.diagnostics().empty());
    CHECK(badAlgoRes.diagnostics().front().code == "API-002");
}

} // namespace

int main() {
    testThreeWayAlgorithmComparisonAndTacPreservation();
    testUnsupportedQueriesInvalidOptionsFailedBuildAndDeterminism();

    if (gFailures != 0) {
        std::cerr << "steensgaard_api_test FAILED (" << gFailures << " failures)\n";
        return 1;
    }
    std::cout << "steensgaard_api_test PASSED (" << gCasesRun << " cases)\n";
    return 0;
}
