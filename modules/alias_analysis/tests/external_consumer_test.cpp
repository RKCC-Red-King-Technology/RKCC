#include "alias_analysis.h"

#include <iostream>
#include <string>

rkcc::alias::AliasKind runSecondaryTuAnalysis(const std::string& source);

namespace {

int gFailures = 0;

void check(bool condition, const char* expr, int line) {
    if (!condition) {
        std::cerr << "FAIL line " << line << ": " << expr << '\n';
        ++gFailures;
    }
}

#define CHECK(cond) check((cond), #cond, __LINE__)

} // namespace

int main() {
    using namespace rkcc::alias;

    const std::string code =
        "int main() {\n"
        "    int a = 10;\n"
        "    int b = 20;\n"
        "    int *p = &a;\n"
        "    int *q = p;\n"
        "    int *r = &b;\n"
        "    *p = 50;\n"
        "    int c = *q + *r;\n"
        "    return 0;\n"
        "}\n";

    Analyzer analyzer;
    const AnalysisResult res = analyzer.analyzeSource(code);
    CHECK(res.ok());
    CHECK(res.algorithm() == AnalysisAlgorithm::Sequential);
    CHECK(res.tacLines().size() == 11);
    CHECK(*res.queryAlias("p", "q").kind == AliasKind::MustAlias);
    CHECK(*res.queryAlias("p", "r").kind == AliasKind::NoAlias);
    CHECK(*res.queryAlias("q", "r").kind == AliasKind::NoAlias);
    CHECK(runSecondaryTuAnalysis(code) == AliasKind::MustAlias);

    // Explicit Andersen selection via public header
    const std::string cmpCode =
        "int main() { int a = 1; int b = 2; int *p = &a; int *q = p; p = &b; return 0; }\n";
    AnalysisOptions andOpts;
    andOpts.algorithm = AnalysisAlgorithm::Andersen;
    const AnalysisResult andRes = analyzer.analyzeSource(cmpCode, andOpts);
    CHECK(andRes.ok());
    CHECK(andRes.algorithm() == AnalysisAlgorithm::Andersen);
    CHECK(andRes.statistics().addressOfConstraints == 2);
    CHECK(*andRes.queryAlias("p", "q").kind == AliasKind::MayAlias);
    CHECK(!andRes.formatConstraintsReport().empty());

    // Explicit Steensgaard selection via public header
    AnalysisOptions stOpts;
    stOpts.algorithm = AnalysisAlgorithm::Steensgaard;
    const AnalysisResult stRes = analyzer.analyzeSource(cmpCode, stOpts);
    CHECK(stRes.ok());
    CHECK(stRes.algorithm() == AnalysisAlgorithm::Steensgaard);
    CHECK(stRes.tacLines() == andRes.tacLines());
    CHECK(!stRes.equivalenceClasses().empty());
    CHECK(stRes.statistics().equivalenceClassCount >= 1);
    CHECK(*stRes.queryAlias("p", "q").kind == AliasKind::MayAlias);
    CHECK(!stRes.formatPointsToReport().empty());
    CHECK(!stRes.formatAliasReport().empty());
    CHECK(!stRes.formatConstraintsReport().empty());

    if (gFailures != 0) {
        std::cerr << "external_consumer_test FAILED (" << gFailures << " failures)\n";
        return 1;
    }
    std::cout << "external_consumer_test PASSED\n";
    return 0;
}
