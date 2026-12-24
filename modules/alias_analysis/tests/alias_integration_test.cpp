#include "alias/alias_engine.h"
#include "alias/alias_printer.h"
#include "alias/alias_validator.h"
#include "cfg/cfg_builder.h"
#include "diagnostics/diagnostic_engine.h"
#include "ir/ir_generator.h"
#include "lexer/lexer.h"
#include "parser/parser.h"
#include "points_to/points_to_analysis.h"
#include "semantic/semantic_analyzer.h"
#include "source/source_manager.h"
#include "tac/tac_formatter.h"

#include <iostream>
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

struct EndToEndRun {
    rkcc::alias::SourceManager sm;
    rkcc::alias::DiagnosticEngine diag;
    rkcc::alias::TACFormattingResult tac;
    rkcc::alias::CFGBuildResult cfg;
    rkcc::alias::PointsToAnalysisResult pta;
    rkcc::alias::AliasReport report;
};

EndToEndRun executeAll(const std::string& code) {
    using namespace rkcc::alias;
    EndToEndRun run;
    const SourceBuffer& buf = run.sm.loadFromString(code, "e2e.cpp");
    Lexer lexer(buf, run.diag);
    const auto tokens = lexer.tokenize();
    Parser parser(tokens, run.diag);
    const auto parsed = parser.parse();
    SemanticAnalyzer sem(run.diag);
    const auto semantic = sem.analyze(parsed);
    IRGenerator irGen(run.diag);
    const auto ir = irGen.generate(parsed, semantic);
    TACFormatter tacFmt(run.diag);
    run.tac = tacFmt.format(ir);
    CFGBuilder cfgBuilder(run.diag);
    run.cfg = cfgBuilder.build(ir);
    PointsToAnalysis ptaEngine(run.diag);
    if (ir.success()) {
        run.pta = ptaEngine.analyze(*ir.program, run.cfg);
    }
    AliasAnalysis aliasEngine(run.diag);
    run.report = aliasEngine.buildPairwiseReport(run.pta);
    return run;
}

void testRepresentativeProgramEndToEnd() {
    ++gCasesRun;
    using namespace rkcc::alias;

    const EndToEndRun run = executeAll(
        "int main() {\n"
        "    int a = 10;\n"
        "    int b = 20;\n"
        "    int *p = &a;\n"
        "    int *q = p;\n"
        "    int *r = &b;\n"
        "    *p = 50;\n"
        "    int c = *q + *r;\n"
        "    return 0;\n"
        "}\n");

    CHECK(run.tac.success() && run.cfg.success() && run.pta.success());
    CHECK(!run.diag.hasErrors());
    CHECK(run.report.available);
    CHECK(run.report.pairs.size() == 3); // (p,q), (p,r), (q,r)

    AliasAnalysis engine;
    CHECK(*engine.queryByName(run.pta, "p", "q").kind == AliasKind::MustAlias);
    CHECK(*engine.queryByName(run.pta, "p", "r").kind == AliasKind::NoAlias);
    CHECK(*engine.queryByName(run.pta, "q", "r").kind == AliasKind::NoAlias);

    DiagnosticEngine valDiag;
    AliasValidator validator(valDiag);
    CHECK(validator.validatePairwiseReport(run.report, run.pta));

    const std::string printed = formatAliasReport(run.report, run.pta, true);
    CHECK(printed.find("p, q : MustAlias") != std::string::npos);
    CHECK(printed.find("p, r : NoAlias") != std::string::npos);
    CHECK(printed.find("q, r : NoAlias") != std::string::npos);
    std::cout << "--- Alias Integration Report ---\n" << printed << '\n';
}

void testChainsUninitializedStoresAndLifetimes() {
    ++gCasesRun;
    using namespace rkcc::alias;

    // Copy chain + integer store
    {
        const EndToEndRun run = executeAll(
            "int main() {\n"
            "    int a = 10;\n"
            "    int *p = &a;\n"
            "    int *q = p;\n"
            "    int *r = q;\n"
            "    *p = 100;\n"
            "    return 0;\n"
            "}\n");
        CHECK(run.report.pairs.size() == 3);
        for (const auto& pair : run.report.pairs) {
            CHECK(pair.result.succeeded() && *pair.result.kind == AliasKind::MustAlias);
        }
    }

    // Uninitialized pointer -> conservative MayAlias
    {
        const EndToEndRun run = executeAll(
            "int main() {\n"
            "    int a = 10;\n"
            "    int *p;\n"
            "    int *q = &a;\n"
            "    return 0;\n"
            "}\n");
        CHECK(run.pta.success());
        CHECK(run.report.pairs.size() == 1);
        CHECK(*run.report.pairs[0].result.kind == AliasKind::MayAlias);
        CHECK(run.report.pairs[0].result.reason == AliasDecisionReason::UninitializedPointer);
    }

    // Shadowed memory objects across nested scopes
    {
        const EndToEndRun run = executeAll(
            "int main() {\n"
            "    int a = 10;\n"
            "    int *p = &a;\n"
            "    {\n"
            "        int a = 20;\n"
            "        int *q = &a;\n"
            "    }\n"
            "    return 0;\n"
            "}\n");
        CHECK(run.pta.success());
        const auto& fn = *run.pta.mainFunction();
        const InstructionId insideAddr = fn.snapshots[3].instructionId; // q = &a
        AliasAnalysis engine;
        const auto pq = engine.queryByName(
            run.pta, "p", "q", "main", ProgramPointSelection::AfterInstruction, insideAddr);
        CHECK(pq.succeeded() && *pq.kind == AliasKind::NoAlias);
        CHECK(engine.queryByName(run.pta, "p", "q").status == AliasQueryStatus::InactivePointer);
    }

    // Expired local object -> MayAlias with ExpiredTarget reason
    {
        const EndToEndRun run = executeAll(
            "int main() {\n"
            "    int a = 10;\n"
            "    int *q = &a;\n"
            "    int *p;\n"
            "    {\n"
            "        int b = 20;\n"
            "        p = &b;\n"
            "    }\n"
            "    return 0;\n"
            "}\n");
        CHECK(run.pta.success());
        AliasAnalysis engine;
        const auto pq = engine.queryByName(run.pta, "p", "q");
        CHECK(pq.succeeded() && *pq.kind == AliasKind::MayAlias);
        CHECK(pq.reason == AliasDecisionReason::ExpiredTarget);
    }
}

} // namespace

int main() {
    testRepresentativeProgramEndToEnd();
    testChainsUninitializedStoresAndLifetimes();

    if (gFailures != 0) {
        std::cerr << "alias_integration_test FAILED (" << gFailures << " failures)\n";
        return 1;
    }
    std::cout << "alias_integration_test PASSED (" << gCasesRun << " cases)\n";
    return 0;
}
