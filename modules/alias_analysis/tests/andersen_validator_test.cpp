#include "andersen/andersen_analysis.h"
#include "andersen/andersen_validator.h"
#include "cfg/cfg_builder.h"
#include "diagnostics/diagnostic_engine.h"
#include "ir/ir_generator.h"
#include "lexer/lexer.h"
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

struct AndersenFixture {
    rkcc::alias::SourceManager sm;
    rkcc::alias::DiagnosticEngine diag;
    rkcc::alias::IRGenerationResult ir;
    rkcc::alias::CFGBuildResult cfg;
    rkcc::alias::AndersenAnalysisResult andersen;
};

AndersenFixture makeFixture(const std::string& code) {
    using namespace rkcc::alias;
    AndersenFixture fx;
    const SourceBuffer& buf = fx.sm.loadFromString(code, "val.cpp");
    Lexer lex(buf, fx.diag);
    const auto toks = lex.tokenize();
    Parser parse(toks, fx.diag);
    const auto ast = parse.parse();
    SemanticAnalyzer sem(fx.diag);
    const auto s = sem.analyze(ast);
    IRGenerator irGen(fx.diag);
    fx.ir = irGen.generate(ast, s);
    CFGBuilder cfgB(fx.diag);
    fx.cfg = cfgB.build(fx.ir);
    AndersenAnalysis engine(fx.diag);
    if (fx.ir.success()) {
        fx.andersen = engine.analyze(*fx.ir.program, fx.cfg);
    }
    return fx;
}

bool hasAndCode(const rkcc::alias::DiagnosticEngine& diag, const std::string& code) {
    for (const auto& d : diag.diagnostics()) {
        if (d.code == code) {
            return true;
        }
    }
    return false;
}

void testValidAndCorruptedAndersenResults() {
    ++gCasesRun;
    using namespace rkcc::alias;

    const AndersenFixture validFx = makeFixture(
        "int main() {\n"
        "    int a = 10; int b = 20;\n"
        "    int *p = &a; int *q = p;\n"
        "    p = &b;\n"
        "    return 0;\n"
        "}\n");
    CHECK(validFx.andersen.success());

    {
        DiagnosticEngine diag;
        AndersenValidator validator(diag);
        CHECK(validator.validate(validFx.andersen, *validFx.ir.program, validFx.cfg));
        CHECK(!diag.hasErrors());
    }

    // Corrupt: missing AddressOf fact
    {
        AndersenAnalysisResult corrupted = validFx.andersen;
        auto& states = corrupted.functions.front().functionWideState;
        const PointerId ptrP = PointerId::fromSymbol(3);
        PointerState stripped = *states.findPointerState(ptrP);
        stripped.locations.clear();
        states.assignState(ptrP, stripped);

        DiagnosticEngine diag;
        AndersenValidator v(diag);
        CHECK(!v.validate(corrupted, *validFx.ir.program, validFx.cfg));
        CHECK(hasAndCode(diag, "AND-010"));
    }

    // Corrupt: Copy inclusion invariant broken (q missing b while p has {a,b})
    {
        AndersenAnalysisResult corrupted = validFx.andersen;
        auto& states = corrupted.functions.front().functionWideState;
        const PointerId ptrQ = PointerId::fromSymbol(4);
        PointerState partial = *states.findPointerState(ptrQ);
        const MemoryLocationId locB = corrupted.functions.front().memoryModel.findLocationBySymbol(2);
        partial = PointerState::makeSingleton(corrupted.functions.front().memoryModel.findLocationBySymbol(1));
        CHECK(locB != kInvalidMemoryLocationId);
        states.assignState(ptrQ, partial);

        DiagnosticEngine diag;
        AndersenValidator v(diag);
        CHECK(!v.validate(corrupted, *validFx.ir.program, validFx.cfg));
        CHECK(hasAndCode(diag, "AND-010"));
    }

    // Corrupt: constraint from unreachable block
    {
        AndersenFixture deadFx = makeFixture(
            "int main() { int a = 1; int b = 2; int *p = &a; return 0; p = &b; }\n");
        CHECK(deadFx.andersen.success());
        AndersenAnalysisResult corrupted = deadFx.andersen;
        corrupted.functions.front().constraints.push_back(
            InclusionConstraint::makeAddressOf(PointerId::fromSymbol(3), 1, "main", 5, 4));
        DiagnosticEngine diag;
        AndersenValidator v(diag);
        CHECK(!v.validate(corrupted, *deadFx.ir.program, deadFx.cfg));
        CHECK(hasAndCode(diag, "AND-009"));
    }

    // Corrupt: nonexistent target location
    {
        AndersenAnalysisResult corrupted = validFx.andersen;
        corrupted.functions.front().functionWideState.assignState(
            PointerId::fromSymbol(3), PointerState::makeSingleton(999));
        DiagnosticEngine diag;
        AndersenValidator v(diag);
        CHECK(!v.validate(corrupted, *validFx.ir.program, validFx.cfg));
        CHECK(hasAndCode(diag, "AND-008"));
    }
}

} // namespace

int main() {
    testValidAndCorruptedAndersenResults();

    if (gFailures != 0) {
        std::cerr << "andersen_validator_test FAILED (" << gFailures << " failures)\n";
        return 1;
    }
    std::cout << "andersen_validator_test PASSED (" << gCasesRun << " cases)\n";
    return 0;
}
