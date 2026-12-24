#include "andersen/constraint_builder.h"
#include "cfg/cfg_builder.h"
#include "diagnostics/diagnostic_engine.h"
#include "ir/ir_generator.h"
#include "lexer/lexer.h"
#include "memory/memory_model_builder.h"
#include "parser/parser.h"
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

struct FrontendSetup {
    rkcc::alias::SourceManager sm;
    rkcc::alias::DiagnosticEngine diag;
    rkcc::alias::IRGenerationResult ir;
    rkcc::alias::CFGBuildResult cfg;
    rkcc::alias::AbstractMemoryModel model;
    rkcc::alias::ExtractedConstraints constraints;
    bool built = false;
};

FrontendSetup extractFromSource(const std::string& code) {
    FrontendSetup s;
    const rkcc::alias::SourceBuffer& buf = s.sm.loadFromString(code, "test.cpp");
    rkcc::alias::Lexer lexer(buf, s.diag);
    const auto tokens = lexer.tokenize();
    rkcc::alias::Parser parser(tokens, s.diag);
    const auto parsed = parser.parse();
    rkcc::alias::SemanticAnalyzer sema(s.diag);
    const auto semRes = sema.analyze(parsed);
    rkcc::alias::IRGenerator irGen(s.diag);
    s.ir = irGen.generate(parsed, semRes);
    if (!s.ir.success()) {
        return s;
    }
    rkcc::alias::CFGBuilder cfgBuilder(s.diag);
    s.cfg = cfgBuilder.build(s.ir);
    if (!s.cfg.success()) {
        return s;
    }
    const auto* mainFn = s.ir.program->mainFunction();
    const auto* mainCfg = s.cfg.findGraphForFunction("main");
    if (mainFn == nullptr || mainCfg == nullptr) {
        return s;
    }
    rkcc::alias::MemoryModelBuilder mmBuilder(s.diag);
    if (!mmBuilder.buildForFunction(*mainFn, s.model)) {
        return s;
    }
    rkcc::alias::ConstraintBuilder cb(s.diag);
    s.built = cb.buildForFunction(*mainFn, *mainCfg, s.model, s.constraints);
    return s;
}

void testReachablePointerConstraintsIgnoreLoadsAndStores() {
    ++gCasesRun;
    const auto s = extractFromSource(
        "int main() {\n"
        "    int a = 1;\n"
        "    int b = 2;\n"
        "    int *p = &a;\n"
        "    int *q = p;\n"
        "    *p = b;\n"
        "    int c = *q;\n"
        "    return c;\n"
        "}\n");
    CHECK(s.built);
    CHECK(!s.diag.hasErrors());
    CHECK(s.constraints.addressOfCount == 1);
    CHECK(s.constraints.copyCount == 1);
    CHECK(s.constraints.constraints.size() == 2);
    CHECK(s.constraints.pointerNodes.size() == 2);
    CHECK(s.constraints.constraints[0].kind == rkcc::alias::ConstraintKind::AddressOf);
    CHECK(s.constraints.constraints[1].kind == rkcc::alias::ConstraintKind::Copy);
}

void testPostReturnUnreachableConstraintsFiltered() {
    ++gCasesRun;
    const auto s = extractFromSource(
        "int main() {\n"
        "    int a = 1;\n"
        "    int b = 2;\n"
        "    int *p = &a;\n"
        "    return 0;\n"
        "    int *q = &b;\n"
        "    p = q;\n"
        "}\n");
    CHECK(s.built);
    CHECK(!s.diag.hasErrors());
    // Both p and q exist in pointerNodes as declarations, but post-return AddressOf/Copy
    // instructions are unreachable and must be excluded from extracted constraints.
    CHECK(s.constraints.addressOfCount == 1);
    CHECK(s.constraints.copyCount == 0);
    CHECK(s.constraints.constraints.size() == 1);
}

void testShadowedVariablesPreserveDistinctSymbols() {
    ++gCasesRun;
    const auto s = extractFromSource(
        "int main() {\n"
        "    int x = 1;\n"
        "    int *p = &x;\n"
        "    {\n"
        "        int x = 2;\n"
        "        int *q = &x;\n"
        "    }\n"
        "    return 0;\n"
        "}\n");
    CHECK(s.built);
    CHECK(!s.diag.hasErrors());
    CHECK(s.constraints.addressOfCount == 2);
    CHECK(s.constraints.copyCount == 0);
    CHECK(s.constraints.constraints[0].targetLocation !=
          s.constraints.constraints[1].targetLocation);
}

void testInvalidFunctionOrMalformedPointerErrors() {
    ++gCasesRun;
    rkcc::alias::DiagnosticEngine diag;
    rkcc::alias::IRFunction fn;
    fn.name = "bad";
    rkcc::alias::IRSymbolInfo badPtr;
    badPtr.id = rkcc::alias::kInvalidSymbolId;
    badPtr.name = "broken";
    badPtr.type = rkcc::alias::SemanticType::makeIntPointer();
    fn.symbols.push_back(badPtr);
    rkcc::alias::ControlFlowGraph emptyCfg;
    rkcc::alias::AbstractMemoryModel mm;
    rkcc::alias::ConstraintBuilder cb(diag);
    rkcc::alias::ExtractedConstraints out;
    CHECK(!cb.buildForFunction(fn, emptyCfg, mm, out));
    CHECK(diag.hasErrors());
}

} // namespace

int main() {
    testReachablePointerConstraintsIgnoreLoadsAndStores();
    testPostReturnUnreachableConstraintsFiltered();
    testShadowedVariablesPreserveDistinctSymbols();
    testInvalidFunctionOrMalformedPointerErrors();

    if (gFailures != 0) {
        std::cerr << "steensgaard_constraint_test FAILED (" << gFailures << " failures)\n";
        return 1;
    }
    std::cout << "steensgaard_constraint_test PASSED (" << gCasesRun << " cases)\n";
    return 0;
}
