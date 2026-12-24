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

void testSequentialVsAndersenComparisonAndTacPreservation() {
    ++gCasesRun;
    using namespace rkcc::alias;

    const std::string code =
        "int main() {\n"
        "    int a = 10;\n"
        "    int b = 20;\n"
        "    int *p = &a;\n"
        "    int *q = p;\n"
        "    p = &b;\n"
        "    return 0;\n"
        "}\n";

    Analyzer analyzer;

    // Default must remain Sequential
    const AnalysisResult seqDefault = analyzer.analyzeSource(code);
    CHECK(seqDefault.ok());
    CHECK(seqDefault.algorithm() == AnalysisAlgorithm::Sequential);
    CHECK(*seqDefault.queryAlias("p", "q").kind == AliasKind::NoAlias);

    AnalysisOptions andOpts;
    andOpts.algorithm = AnalysisAlgorithm::Andersen;
    andOpts.includeExplanations = true;
    andOpts.includeConstraintsReport = true;
    andOpts.virtualFileName = "compare.cpp";

    const AnalysisResult andRes = analyzer.analyzeSource(code, andOpts);
    CHECK(andRes.ok());
    CHECK(andRes.algorithm() == AnalysisAlgorithm::Andersen);

    // Identical TAC regardless of algorithm
    CHECK(andRes.formatTAC() == seqDefault.formatTAC());

    // Divergent points-to & alias results
    const auto andEntries = andRes.pointsToSets();
    CHECK(andEntries.size() == 2);
    CHECK(andEntries[0].targetNames.size() == 2); // p -> {a, b}
    CHECK(andEntries[1].targetNames.size() == 2); // q -> {a, b}
    CHECK(*andRes.queryAlias("p", "q").kind == AliasKind::MayAlias);
    CHECK(andRes.pairwiseAliases().size() == 1);

    // Statistics & reports
    CHECK(andRes.statistics().addressOfConstraints == 2);
    CHECK(andRes.statistics().copyConstraints == 1);
    CHECK(andRes.statistics().uniqueEdges == 1);
    CHECK(andRes.statistics().discoveredFacts >= 4);
    CHECK(andRes.formatConstraintsReport().find("Constraint Graph Edges") != std::string::npos);

    std::ostringstream reportStream;
    andRes.printAliasReport(reportStream);
    CHECK(reportStream.str().find("MayAlias") != std::string::npos);
}

void testUnsupportedQueriesInvalidOptionsAndDeterminism() {
    ++gCasesRun;
    using namespace rkcc::alias;

    Analyzer analyzer;
    const std::string code = "int main() { int a = 1; int *p = &a; int *q = p; return 0; }\n";

    AnalysisOptions andOpts;
    andOpts.algorithm = AnalysisAlgorithm::Andersen;

    const AnalysisResult res1 = analyzer.analyzeSource(code, andOpts);
    const AnalysisResult res2 = analyzer.analyzeSource(code, andOpts);
    CHECK(res1.ok() && res2.ok());
    CHECK(res1.formatPointsToReport() == res2.formatPointsToReport());
    CHECK(res1.formatAliasReport() == res2.formatAliasReport());

    // Program-point query unsupported in flow-insensitive Andersen mode
    const auto instId = res1.instructionIdAtProgramPoint(1);
    CHECK(instId.has_value());
    const auto ppQuery = res1.queryAlias(
        "p", "q", ProgramPointSelection::BeforeInstruction, *instId);
    CHECK(!ppQuery.succeeded());
    CHECK(ppQuery.status == AliasQueryStatus::UnsupportedQueryContext);
    CHECK(res1.pointsToSetsAt(*instId, ProgramPointSelection::AfterInstruction).empty());

    // Invalid algorithm option rejected cleanly
    AnalysisOptions badOpts;
    badOpts.algorithm = static_cast<AnalysisAlgorithm>(999);
    const AnalysisResult badRes = analyzer.analyzeSource(code, badOpts);
    CHECK(!badRes.ok());
    CHECK(!badRes.diagnostics().empty());
    CHECK(badRes.diagnostics().front().code == "API-002");
}

} // namespace

int main() {
    testSequentialVsAndersenComparisonAndTacPreservation();
    testUnsupportedQueriesInvalidOptionsAndDeterminism();

    if (gFailures != 0) {
        std::cerr << "andersen_api_test FAILED (" << gFailures << " failures)\n";
        return 1;
    }
    std::cout << "andersen_api_test PASSED (" << gCasesRun << " cases)\n";
    return 0;
}
