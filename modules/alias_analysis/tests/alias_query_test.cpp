#include "alias/alias_engine.h"
#include "alias/alias_validator.h"
#include "cfg/cfg_builder.h"
#include "diagnostics/diagnostic_engine.h"
#include "ir/ir_generator.h"
#include "lexer/lexer.h"
#include "parser/parser.h"
#include "points_to/points_to_analysis.h"
#include "semantic/semantic_analyzer.h"
#include "source/source_manager.h"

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

struct CompiledPta {
    rkcc::alias::SourceManager sm;
    rkcc::alias::DiagnosticEngine diag;
    rkcc::alias::IRGenerationResult ir;
    rkcc::alias::CFGBuildResult cfg;
    rkcc::alias::PointsToAnalysisResult pta;
};

CompiledPta buildPta(const std::string& code) {
    using namespace rkcc::alias;
    CompiledPta out;
    const SourceBuffer& buf = out.sm.loadFromString(code, "qtest.cpp");
    Lexer lexer(buf, out.diag);
    const auto tokens = lexer.tokenize();
    Parser parser(tokens, out.diag);
    const auto parsed = parser.parse();
    SemanticAnalyzer sem(out.diag);
    const auto semantic = sem.analyze(parsed);
    IRGenerator irGen(out.diag);
    out.ir = irGen.generate(parsed, semantic);
    CFGBuilder cfgB(out.diag);
    out.cfg = cfgB.build(out.ir);
    PointsToAnalysis ptaEngine(out.diag);
    if (out.ir.success()) {
        out.pta = ptaEngine.analyze(*out.ir.program, out.cfg);
    }
    return out;
}

void testProgramPointQueriesAndSymmetry() {
    ++gCasesRun;
    using namespace rkcc::alias;

    const CompiledPta env = buildPta(
        "int main() {\n"
        "    int a = 10;\n"
        "    int b = 20;\n"
        "    int *p = &a;\n"
        "    int *q = p;\n"
        "    p = &b;\n"
        "    return 0;\n"
        "    p = &a;\n"
        "}\n");
    CHECK(env.pta.success());

    const IRFunction* fn = env.ir.program->mainFunction();
    CHECK(fn != nullptr);
    // Instructions: 0:a=10, 1:b=20, 2:p=&a, 3:q=p, 4:p=&b, 5:return 0, 6:p=&a (unreachable)
    const InstructionId idReassign = fn->instructions[4].id;
    const InstructionId idUnreach = fn->instructions[6].id;

    DiagnosticEngine diag;
    AliasAnalysis engine(diag);
    AliasValidator validator(diag);

    const auto beforeReassign = engine.queryByName(
        env.pta, "p", "q", "main", ProgramPointSelection::BeforeInstruction, idReassign);
    const auto afterReassign = engine.queryByName(
        env.pta, "p", "q", "main", ProgramPointSelection::AfterInstruction, idReassign);
    const auto afterReassignRev = engine.queryByName(
        env.pta, "q", "p", "main", ProgramPointSelection::AfterInstruction, idReassign);
    const auto lastState = engine.queryByName(env.pta, "p", "q");

    CHECK(beforeReassign.succeeded() && *beforeReassign.kind == AliasKind::MustAlias);
    CHECK(afterReassign.succeeded() && *afterReassign.kind == AliasKind::NoAlias);
    CHECK(afterReassignRev.succeeded() && *afterReassignRev.kind == AliasKind::NoAlias);
    CHECK(lastState.succeeded() && *lastState.kind == AliasKind::NoAlias);

    CHECK(validator.validateQueryResult(beforeReassign, &env.pta));
    CHECK(validator.validateQueryResult(afterReassign, &env.pta));
    CHECK(validator.validateQueryResult(lastState, &env.pta));

    // Querying unreachable program point must fail explicitly
    const auto unreachRes = engine.queryByName(
        env.pta, "p", "q", "main", ProgramPointSelection::AfterInstruction, idUnreach);
    CHECK(!unreachRes.succeeded());
    CHECK(unreachRes.status == AliasQueryStatus::UnreachableProgramPoint);
    CHECK(validator.validateQueryResult(unreachRes, &env.pta));
}

void testQueryErrorStatusesAndAmbiguity() {
    ++gCasesRun;
    using namespace rkcc::alias;

    const CompiledPta env = buildPta(
        "int main() {\n"
        "    int a = 10;\n"
        "    int *p = &a;\n"
        "    {\n"
        "        int *s = &a;\n"
        "    }\n"
        "    {\n"
        "        int *s = &a;\n"
        "    }\n"
        "    return 0;\n"
        "}\n");
    CHECK(env.pta.success());

    AliasAnalysis engine;
    const auto missingFn = engine.queryByName(env.pta, "p", "p", "helper");
    CHECK(!missingFn.succeeded() && missingFn.status == AliasQueryStatus::UnknownFunction);

    const auto unknownName = engine.queryByName(env.pta, "p", "missing");
    CHECK(!unknownName.succeeded() && unknownName.status == AliasQueryStatus::InvalidPointer);

    const auto scalarName = engine.queryByName(env.pta, "p", "a");
    CHECK(!scalarName.succeeded() && scalarName.status == AliasQueryStatus::InvalidPointer);

    const auto badInst = engine.queryByName(
        env.pta, "p", "p", "main", ProgramPointSelection::AfterInstruction, 9999);
    CHECK(!badInst.succeeded() && badInst.status == AliasQueryStatus::InvalidProgramPoint);

    // Two shadowed definitions of 's' inactive at return 0 -> AmbiguousSymbol
    const auto ambig = engine.queryByName(env.pta, "p", "s");
    CHECK(!ambig.succeeded() && ambig.status == AliasQueryStatus::AmbiguousSymbol);

    // Invalid ID query and scalar ID query
    AliasQuery badId;
    badId.lhs = PointerId{}; // invalid 0
    badId.rhs = PointerId::fromSymbol(2);
    CHECK(engine.query(env.pta, badId).status == AliasQueryStatus::InvalidPointer);

    AliasQuery scalarId;
    scalarId.lhs = PointerId::fromSymbol(1); // 'a' is int
    scalarId.rhs = PointerId::fromSymbol(2);
    CHECK(engine.query(env.pta, scalarId).status == AliasQueryStatus::InvalidPointer);

    // Failed PTA result
    PointsToAnalysisResult failed;
    failed.ok = false;
    CHECK(engine.queryByName(failed, "p", "p").status == AliasQueryStatus::AnalysisUnavailable);
}

void testAliasValidatorRejectsCorruptResults() {
    ++gCasesRun;
    using namespace rkcc::alias;

    const CompiledPta env = buildPta(
        "int main() { int a = 1; int *p = &a; int *q = p; return 0; }\n");
    CHECK(env.pta.success());

    AliasAnalysis engine;
    const auto valid = engine.queryByName(env.pta, "p", "q");
    CHECK(valid.succeeded());

    // Corrupt: failed status carrying AliasKind
    {
        InternalAliasQueryResult corrupt = valid;
        corrupt.status = AliasQueryStatus::InvalidPointer;
        DiagnosticEngine diag;
        AliasValidator validator(diag);
        CHECK(!validator.validateQueryResult(corrupt, &env.pta));
    }

    // Corrupt: duplicate pairs in pairwise report
    {
        AliasReport report = engine.buildPairwiseReport(env.pta);
        CHECK(report.pairs.size() == 1);
        report.pairs.push_back(report.pairs.front());
        DiagnosticEngine diag;
        AliasValidator validator(diag);
        CHECK(!validator.validatePairwiseReport(report, env.pta));
    }
}

} // namespace

int main() {
    testProgramPointQueriesAndSymmetry();
    testQueryErrorStatusesAndAmbiguity();
    testAliasValidatorRejectsCorruptResults();

    if (gFailures != 0) {
        std::cerr << "alias_query_test FAILED (" << gFailures << " failures)\n";
        return 1;
    }
    std::cout << "alias_query_test PASSED (" << gCasesRun << " cases)\n";
    return 0;
}
