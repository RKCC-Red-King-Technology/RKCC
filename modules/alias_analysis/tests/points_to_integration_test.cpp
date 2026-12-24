#include "cfg/cfg_builder.h"
#include "cfg/cfg_printer.h"
#include "diagnostics/diagnostic_engine.h"
#include "ir/ir_generator.h"
#include "lexer/lexer.h"
#include "parser/parser.h"
#include "points_to/points_to_analysis.h"
#include "points_to/points_to_printer.h"
#include "semantic/semantic_analyzer.h"
#include "source/source_manager.h"
#include "tac/tac_formatter.h"

#include <filesystem>
#include <fstream>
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

struct PipelineRun {
    rkcc::alias::SourceManager sm;
    rkcc::alias::DiagnosticEngine diag;
    rkcc::alias::IRGenerationResult ir;
    rkcc::alias::TACFormattingResult tac;
    rkcc::alias::CFGBuildResult cfg;
    rkcc::alias::PointsToAnalysisResult pta;
};

PipelineRun runSource(const std::string& code, const std::string& file = "pta.cpp") {
    using namespace rkcc::alias;
    PipelineRun out;
    const SourceBuffer& buf = out.sm.loadFromString(code, file);
    Lexer lexer(buf, out.diag);
    const auto tokens = lexer.tokenize();
    Parser parser(tokens, out.diag);
    const auto parsed = parser.parse();
    SemanticAnalyzer sem(out.diag);
    const auto semantic = sem.analyze(parsed);
    IRGenerator irGen(out.diag);
    out.ir = irGen.generate(parsed, semantic);
    TACFormatter tacFmt(out.diag);
    out.tac = tacFmt.format(out.ir);
    CFGBuilder cfgBuilder(out.diag);
    out.cfg = cfgBuilder.build(out.ir);
    PointsToAnalysis ptaEngine(out.diag);
    if (out.ir.success()) {
        out.pta = ptaEngine.analyze(*out.ir.program, out.cfg);
    }
    return out;
}

rkcc::alias::MemoryLocationId findLocByNameAndScope(
    const rkcc::alias::AbstractMemoryModel& model,
    const std::string& name,
    rkcc::alias::ScopeId scopeId) {
    for (const auto& obj : model.objects()) {
        if (obj.name == name && obj.scopeId == scopeId) {
            return obj.id;
        }
    }
    return rkcc::alias::kInvalidMemoryLocationId;
}

rkcc::alias::SymbolId findSymByNameAndScope(const rkcc::alias::IRFunction& fn,
                                            const std::string& name,
                                            rkcc::alias::ScopeId scopeId) {
    for (const auto& sym : fn.symbols) {
        if (sym.name == name && sym.scopeId == scopeId) {
            return sym.id;
        }
    }
    return rkcc::alias::kInvalidSymbolId;
}

void testRepresentativeEndToEndProgram() {
    ++gCasesRun;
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

    const PipelineRun run = runSource(code, "rep.cpp");
    CHECK(run.ir.success());
    CHECK(run.tac.success());
    CHECK(run.cfg.success());
    CHECK(run.pta.success());
    CHECK(!run.diag.hasErrors());

    const std::string expectedTac =
        "a = 10\n"
        "b = 20\n"
        "p = &a\n"
        "q = p\n"
        "r = &b\n"
        "*p = 50\n"
        "t1 = *q\n"
        "t2 = *r\n"
        "t3 = t1 + t2\n"
        "c = t3\n"
        "return 0";
    CHECK(run.tac.formatText() == expectedTac);

    const FunctionPointsToResult* mainPta = run.pta.mainFunction();
    const IRFunction* mainIr = run.ir.program->mainFunction();
    CHECK(mainPta != nullptr && mainIr != nullptr);
    CHECK(mainIr->instructions.size() == 11);
    CHECK(mainPta->snapshots.size() == 11);

    const SymbolId symA = findSymByNameAndScope(*mainIr, "a", 1);
    const SymbolId symB = findSymByNameAndScope(*mainIr, "b", 1);
    const SymbolId symP = findSymByNameAndScope(*mainIr, "p", 1);
    const SymbolId symQ = findSymByNameAndScope(*mainIr, "q", 1);
    const SymbolId symR = findSymByNameAndScope(*mainIr, "r", 1);
    const MemoryLocationId locA = run.pta.findMemoryLocation(symA);
    const MemoryLocationId locB = run.pta.findMemoryLocation(symB);
    CHECK(locA != kInvalidMemoryLocationId && locB != kInvalidMemoryLocationId && locA != locB);

    const auto& last = mainPta->lastReachableState;
    CHECK(last.findPointerState(PointerId::fromSymbol(symP))->locations == PointsToSet::singleton(locA));
    CHECK(last.findPointerState(PointerId::fromSymbol(symQ))->locations == PointsToSet::singleton(locA));
    CHECK(last.findPointerState(PointerId::fromSymbol(symR))->locations == PointsToSet::singleton(locB));

    const std::string report = formatPointsToResult(run.pta, run.ir.program.get(), &run.tac, true);
    CHECK(report.find("Abstract Memory Model: main") != std::string::npos);
    std::cout << "--- Representative Points-to Report ---\n" << report << '\n';
}

void testPointerReassignmentChainsAndUninitialized() {
    ++gCasesRun;
    using namespace rkcc::alias;

    // A & B: Pointer reassignment & copy independence
    {
        const PipelineRun r = runSource(
            "int main() {\n"
            "    int a = 10; int b = 20;\n"
            "    int *p = &a; int *q = p;\n"
            "    p = &b;\n"
            "    return 0;\n"
            "}\n");
        CHECK(r.pta.success());
        const IRFunction* fn = r.ir.program->mainFunction();
        const auto locA = r.pta.findMemoryLocation(findSymByNameAndScope(*fn, "a", 1));
        const auto locB = r.pta.findMemoryLocation(findSymByNameAndScope(*fn, "b", 1));
        const auto& last = r.pta.mainFunction()->lastReachableState;
        CHECK(last.findPointerState(PointerId::fromSymbol(findSymByNameAndScope(*fn, "p", 1)))->locations ==
              PointsToSet::singleton(locB));
        CHECK(last.findPointerState(PointerId::fromSymbol(findSymByNameAndScope(*fn, "q", 1)))->locations ==
              PointsToSet::singleton(locA));
    }

    // C: Pointer copy chain
    {
        const PipelineRun r = runSource(
            "int main() {\n"
            "    int a = 10;\n"
            "    int *p = &a; int *q = p; int *r = q;\n"
            "    return 0;\n"
            "}\n");
        CHECK(r.pta.success());
        const IRFunction* fn = r.ir.program->mainFunction();
        const auto locA = r.pta.findMemoryLocation(findSymByNameAndScope(*fn, "a", 1));
        const auto& last = r.pta.mainFunction()->lastReachableState;
        CHECK(last.findPointerState(PointerId::fromSymbol(findSymByNameAndScope(*fn, "r", 1)))->locations ==
              PointsToSet::singleton(locA));
    }

    // D & E: Uninitialized pointer and assignment after declaration
    {
        const PipelineRun r = runSource(
            "int main() {\n"
            "    int a = 10;\n"
            "    int *p;\n"
            "    p = &a;\n"
            "    return 0;\n"
            "}\n");
        CHECK(r.pta.success());
        const IRFunction* fn = r.ir.program->mainFunction();
        const SymbolId symP = findSymByNameAndScope(*fn, "p", 1);
        const InstructionId assignAddr = fn->instructions[1].id;
        CHECK(r.pta.findPointerStateBefore(assignAddr, symP)->mayBeUninitialized);
        CHECK(r.pta.findPointerStateAfter(assignAddr, symP)->isDefinitelyKnownSingleton());
    }
}

void testShadowingExpiredTargetsAndUnreachableCode() {
    ++gCasesRun;
    using namespace rkcc::alias;

    // G: Shadowed variables across nested scopes
    {
        const PipelineRun r = runSource(
            "int main() {\n"
            "    int a = 10;\n"
            "    int *p = &a;\n"
            "    {\n"
            "        int a = 20;\n"
            "        int *q = &a;\n"
            "        *q = 30;\n"
            "    }\n"
            "    return 0;\n"
            "}\n");
        CHECK(r.pta.success());
        const FunctionPointsToResult* mainPta = r.pta.mainFunction();
        const IRFunction* fn = r.ir.program->mainFunction();
        const MemoryLocationId outerA = findLocByNameAndScope(mainPta->memoryModel, "a", 1);
        const MemoryLocationId innerA = findLocByNameAndScope(mainPta->memoryModel, "a", 2);
        CHECK(outerA != innerA && innerA != kInvalidMemoryLocationId);
        // Inside nested block right after q = &a (instruction index 3), both p and q are active
        const InstructionId qAddrId = fn->instructions[3].id;
        const SymbolId symQ = findSymByNameAndScope(*fn, "q", 2);
        CHECK(r.pta.findPointerStateAfter(qAddrId, symQ)->locations == PointsToSet::singleton(innerA));
        // At return 0, q has exited scope while p remains live on outer a
        CHECK(!mainPta->lastReachableState.isDeclared(PointerId::fromSymbol(symQ)));
        CHECK(mainPta->lastReachableState.hasExpiredLocation(innerA));
        CHECK(mainPta->lastReachableState.isLocationLive(outerA));
    }

    // H: Unreachable pointer reassignment
    {
        const PipelineRun r = runSource(
            "int main() {\n"
            "    int a = 10; int b = 20; int *p = &a;\n"
            "    return 0;\n"
            "    p = &b;\n"
            "}\n");
        CHECK(r.pta.success());
        const IRFunction* fn = r.ir.program->mainFunction();
        const auto locA = r.pta.findMemoryLocation(findSymByNameAndScope(*fn, "a", 1));
        const SymbolId symP = findSymByNameAndScope(*fn, "p", 1);
        CHECK(r.pta.mainFunction()->lastReachableState.findPointerState(PointerId::fromSymbol(symP))->locations ==
              PointsToSet::singleton(locA));
        CHECK(!r.pta.mainFunction()->snapshots.back().reachable);
    }

    // I: Expired local object (outer pointer retains target identity but marked expired)
    {
        const PipelineRun r = runSource(
            "int main() {\n"
            "    int *p;\n"
            "    {\n"
            "        int a = 10;\n"
            "        p = &a;\n"
            "    }\n"
            "    return 0;\n"
            "}\n");
        CHECK(r.pta.success());
        const IRFunction* fn = r.ir.program->mainFunction();
        const SymbolId symP = findSymByNameAndScope(*fn, "p", 1);
        const PointerState* finalP =
            r.pta.mainFunction()->lastReachableState.findPointerState(PointerId::fromSymbol(symP));
        CHECK(finalP != nullptr);
        CHECK(finalP->mayPointToExpired);
        CHECK(!finalP->isDefinitelyKnownSingleton());
        const std::string report = formatPointsToResult(r.pta, r.ir.program.get(), &r.tac, false);
        CHECK(report.find("[expired]") != std::string::npos);
        std::cout << "--- Expired Target Report ---\n" << report << '\n';
    }
}

void testDeterminismAndFrontendFailures() {
    ++gCasesRun;
    using namespace rkcc::alias;

    const std::string code =
        "int main() { int a = 1; int b = 2; int *p = &a; int *q = p; p = &b; return 0; }\n";
    const PipelineRun r1 = runSource(code, "d.cpp");
    const PipelineRun r2 = runSource(code, "d.cpp");
    CHECK(formatPointsToResult(r1.pta, r1.ir.program.get(), &r1.tac, true) ==
          formatPointsToResult(r2.pta, r2.ir.program.get(), &r2.tac, true));

    const PipelineRun semFail = runSource("int main() { int* p = 5; return 0; }\n", "err.cpp");
    CHECK(!semFail.ir.success());
    CHECK(!semFail.cfg.success());
    CHECK(!semFail.pta.success());

    // Source file input end-to-end check
    const std::filesystem::path tmpFile =
        std::filesystem::temp_directory_path() / "rkcc_pta_file_test.cpp";
    {
        std::ofstream ofs(tmpFile, std::ios::binary);
        ofs << "int main() { int a = 7; int *p = &a; return 0; }\n";
    }
    {
        SourceManager sm;
        DiagnosticEngine diag;
        const SourceBuffer* buf = sm.loadFromFile(tmpFile.string(), diag);
        CHECK(buf != nullptr);
        if (buf != nullptr) {
            Lexer lexer(*buf, diag);
            const auto tokens = lexer.tokenize();
            Parser parser(tokens, diag);
            const auto parsed = parser.parse();
            SemanticAnalyzer sem(diag);
            const auto semantic = sem.analyze(parsed);
            IRGenerator irGen(diag);
            const auto ir = irGen.generate(parsed, semantic);
            CFGBuilder cfgBuilder(diag);
            const auto cfg = cfgBuilder.build(ir);
            PointsToAnalysis ptaEngine(diag);
            const auto pta = ptaEngine.analyze(*ir.program, cfg);
            CHECK(pta.success());
            CHECK(!diag.hasErrors());
        }
    }
    std::error_code ec;
    std::filesystem::remove(tmpFile, ec);
}

} // namespace

int main() {
    testRepresentativeEndToEndProgram();
    testPointerReassignmentChainsAndUninitialized();
    testShadowingExpiredTargetsAndUnreachableCode();
    testDeterminismAndFrontendFailures();

    if (gFailures != 0) {
        std::cerr << "points_to_integration_test FAILED (" << gFailures << " failures)\n";
        return 1;
    }
    std::cout << "points_to_integration_test PASSED (" << gCasesRun << " cases)\n";
    return 0;
}
