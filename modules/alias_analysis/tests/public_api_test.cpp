#include "alias_analysis.h"

#include <filesystem>
#include <fstream>
#include <iostream>
#include <memory>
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

void testSourceStringAndLifetime() {
    ++gCasesRun;
    using namespace rkcc::alias;

    AnalysisResult result;
    {
        Analyzer analyzer;
        AnalysisOptions opts;
        opts.virtualFileName = "api_demo.cpp";
        opts.includeExplanations = true;

        std::string source =
            "int main() {\n"
            "    int a = 10;\n"
            "    int b = 20;\n"
            "    int *p = &a;\n"
            "    int *q = p;\n"
            "    int *r = &b;\n"
            "    p = &b;\n"
            "    return 0;\n"
            "}\n";
        result = analyzer.analyzeSource(source, opts);
        source.assign(source.size(), 'X'); // Mutate caller buffer to ensure zero borrowing
    }

    CHECK(result.ok());
    CHECK(result.success());

    // Copy & move safety after Analyzer destroyed
    const AnalysisResult copied = result;
    AnalysisResult moved = std::move(result);
    CHECK(copied.ok() && moved.ok());

    const auto& lines = moved.tacLines();
    CHECK(lines.size() == 7);
    std::ostringstream tacStream;
    moved.printTAC(tacStream);
    CHECK(tacStream.str().find("p = &b") != std::string::npos);

    // Program-point query before vs after reassignment p = &b (instruction index 5)
    const auto idReassign = moved.instructionIdAtProgramPoint(5);
    CHECK(idReassign.has_value());
    const auto before = moved.queryAlias(
        "p", "q", ProgramPointSelection::BeforeInstruction, *idReassign);
    const auto after = moved.queryAlias(
        "p", "q", ProgramPointSelection::AfterInstruction, *idReassign);
    const auto finalPR = moved.queryAlias("p", "r");

    CHECK(before.succeeded() && *before.kind == AliasKind::MustAlias);
    CHECK(after.succeeded() && *after.kind == AliasKind::NoAlias);
    CHECK(finalPR.succeeded() && *finalPR.kind == AliasKind::MustAlias);

    // Identity-based query
    const auto ptrP = moved.findPointerId("p");
    const auto ptrQ = moved.findPointerId("q");
    CHECK(ptrP.has_value() && ptrQ.has_value());
    CHECK(*moved.queryAlias(*ptrP, *ptrQ).kind == AliasKind::NoAlias);

    // PointsTo entries & pairwise reports
    CHECK(moved.pointsToSets().size() == 3);
    CHECK(moved.pairwiseAliases().size() == 3);
    std::ostringstream aliasStream;
    moved.printAliasReport(aliasStream);
    CHECK(aliasStream.str().find("Reason") != std::string::npos);
}

void testFileLoadingAndNegativeCases() {
    ++gCasesRun;
    using namespace rkcc::alias;

    Analyzer analyzer;

    // Missing file, empty path, and directory path
    {
        const auto emptyRes = analyzer.analyzeFile("");
        CHECK(!emptyRes.ok() && !emptyRes.diagnostics().empty());

        const auto missingRes = analyzer.analyzeFile("nonexistent_rkcc_file_12345.cpp");
        CHECK(!missingRes.ok() && !missingRes.diagnostics().empty());

        const auto dirRes = analyzer.analyzeFile(std::filesystem::temp_directory_path());
        CHECK(!dirRes.ok() && !dirRes.diagnostics().empty());
    }

    // Syntax & semantic errors yield !ok(), empty TAC, diagnostics preserved
    {
        const auto synErr = analyzer.analyzeSource("int main() { int a = 1 return 0; }\n");
        CHECK(!synErr.ok());
        CHECK(synErr.tacLines().empty());
        CHECK(!synErr.diagnostics().empty());
        CHECK(synErr.queryAlias("p", "q").status == AliasQueryStatus::AnalysisUnavailable);

        const auto semErr = analyzer.analyzeSource("int main() { int a = 1; int x = *a; return 0; }\n");
        CHECK(!semErr.ok());
        CHECK(semErr.tacLines().empty());
        CHECK(!semErr.diagnostics().empty());
    }

    // Valid temporary file analysis with uncertain dereference
    const std::filesystem::path tmpFile =
        std::filesystem::temp_directory_path() / "rkcc_public_api_sample.cpp";
    {
        std::ofstream ofs(tmpFile, std::ios::binary);
        ofs << "int main() { int a = 1; int *p = &a; int *q; int x = *q; return 0; }\n";
    }
    {
        const AnalysisResult fileRes = analyzer.analyzeFile(tmpFile);
        CHECK(fileRes.ok());
        const auto pq = fileRes.queryAlias("p", "q");
        CHECK(pq.succeeded() && *pq.kind == AliasKind::MayAlias);
        CHECK(!fileRes.diagnostics().empty()); // PTA-008 warning on *q
        CHECK(!pq.diagnostics.empty());      // AA-008 warning on uninitialized q
        CHECK(fileRes.queryAlias("p", "missing").status == AliasQueryStatus::InvalidPointer);
    }
    std::error_code ec;
    std::filesystem::remove(tmpFile, ec);
}

} // namespace

int main() {
    testSourceStringAndLifetime();
    testFileLoadingAndNegativeCases();

    if (gFailures != 0) {
        std::cerr << "public_api_test FAILED (" << gFailures << " failures)\n";
        return 1;
    }
    std::cout << "public_api_test PASSED (" << gCasesRun << " cases)\n";
    return 0;
}
