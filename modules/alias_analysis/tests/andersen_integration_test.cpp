#include "alias/alias_engine.h"
#include "alias/alias_printer.h"
#include "andersen/andersen_analysis.h"
#include "andersen/andersen_printer.h"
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

struct AndersenPipelineRun {
    rkcc::alias::SourceManager sm;
    rkcc::alias::DiagnosticEngine diag;
    rkcc::alias::IRGenerationResult ir;
    rkcc::alias::CFGBuildResult cfg;
    rkcc::alias::AndersenAnalysisResult andersen;

    rkcc::alias::SymbolId sym(const std::string& name, rkcc::alias::ScopeId scope = 1) const {
        const auto* fn = ir.success() ? ir.program->mainFunction() : nullptr;
        if (fn == nullptr) {
            return rkcc::alias::kInvalidSymbolId;
        }
        for (const auto& s : fn->symbols) {
            if (s.name == name && s.scopeId == scope) {
                return s.id;
            }
        }
        return rkcc::alias::kInvalidSymbolId;
    }

    rkcc::alias::MemoryLocationId loc(const std::string& name, rkcc::alias::ScopeId scope = 1) const {
        const auto* fn = andersen.mainFunction();
        return fn != nullptr ? fn->memoryModel.findLocationBySymbol(sym(name, scope))
                             : rkcc::alias::kInvalidMemoryLocationId;
    }

    const rkcc::alias::PointerState* ptr(const std::string& name, rkcc::alias::ScopeId scope = 1) const {
        const auto* fn = andersen.mainFunction();
        return fn != nullptr ? fn->findPointerState(sym(name, scope)) : nullptr;
    }

    rkcc::alias::InternalAliasQueryResult alias(const std::string& a, const std::string& b) const {
        rkcc::alias::AliasAnalysis engine;
        return engine.queryAndersenByName(andersen, a, b);
    }
};

AndersenPipelineRun runAndersen(const std::string& code) {
    using namespace rkcc::alias;
    AndersenPipelineRun out;
    const SourceBuffer& buf = out.sm.loadFromString(code, "test.cpp");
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
    AndersenAnalysis engine(out.diag);
    if (out.ir.success()) {
        out.andersen = engine.analyze(*out.ir.program, out.cfg);
    }
    return out;
}

void testScenarios1To8() {
    ++gCasesRun;
    using namespace rkcc::alias;

    // Scenario 1: Basic AddressOf
    {
        const auto r = runAndersen("int main() { int a = 10; int *p = &a; return 0; }\n");
        CHECK(r.andersen.success());
        CHECK(r.ptr("p")->locations == PointsToSet::singleton(r.loc("a")));
    }

    // Scenario 2: Basic pointer copy
    {
        const auto r = runAndersen("int main() { int a = 10; int *p = &a; int *q = p; return 0; }\n");
        CHECK(r.andersen.success());
        CHECK(r.ptr("p")->locations == PointsToSet::singleton(r.loc("a")));
        CHECK(r.ptr("q")->locations == PointsToSet::singleton(r.loc("a")));
        const auto pq = r.alias("p", "q");
        CHECK(pq.succeeded() && *pq.kind == AliasKind::MustAlias);
    }

    // Scenario 3: Independent pointer targets -> NoAlias
    {
        const auto r = runAndersen("int main() { int a = 10; int b = 20; int *p = &a; int *q = &b; return 0; }\n");
        CHECK(r.andersen.success());
        CHECK(r.ptr("p")->locations == PointsToSet::singleton(r.loc("a")));
        CHECK(r.ptr("q")->locations == PointsToSet::singleton(r.loc("b")));
        CHECK(*r.alias("p", "q").kind == AliasKind::NoAlias);
    }

    // Scenario 4: Pointer reassignment -> {a, b}
    {
        const auto r = runAndersen("int main() { int a = 10; int b = 20; int *p = &a; p = &b; return 0; }\n");
        CHECK(r.andersen.success());
        PointsToSet ab;
        ab.insert(r.loc("a"));
        ab.insert(r.loc("b"));
        CHECK(r.ptr("p")->locations == ab);
    }

    // Scenario 5: Flow-insensitive copy propagation -> p:{a,b}, q:{a,b}, MayAlias
    {
        const auto r = runAndersen("int main() { int a = 10; int b = 20; int *p = &a; int *q = p; p = &b; return 0; }\n");
        CHECK(r.andersen.success());
        PointsToSet ab;
        ab.insert(r.loc("a"));
        ab.insert(r.loc("b"));
        CHECK(r.ptr("p")->locations == ab);
        CHECK(r.ptr("q")->locations == ab);
        CHECK(*r.alias("p", "q").kind == AliasKind::MayAlias);
    }

    // Scenario 6: Transitive pointer-copy chain p -> q -> r -> s
    {
        const auto r = runAndersen("int main() { int a = 10; int *p = &a; int *q = p; int *r = q; int *s = r; return 0; }\n");
        CHECK(r.andersen.success());
        const auto la = PointsToSet::singleton(r.loc("a"));
        CHECK(r.ptr("p")->locations == la && r.ptr("q")->locations == la &&
              r.ptr("r")->locations == la && r.ptr("s")->locations == la);
    }

    // Scenario 7: Cyclic pointer-copy constraints
    {
        const auto r = runAndersen(
            "int main() { int a = 10; int b = 20; int *p = &a; int *q = &b; p = q; q = p; return 0; }\n");
        CHECK(r.andersen.success());
        PointsToSet ab;
        ab.insert(r.loc("a"));
        ab.insert(r.loc("b"));
        CHECK(r.ptr("p")->locations == ab);
        CHECK(r.ptr("q")->locations == ab);
        CHECK(*r.alias("p", "q").kind == AliasKind::MayAlias);
    }

    // Scenario 8: Self-copy & duplicate constraints
    {
        const auto r = runAndersen(
            "int main() { int a = 10; int *p = &a; p = p; p = &a; p = &a; return 0; }\n");
        CHECK(r.andersen.success());
        CHECK(r.ptr("p")->locations == PointsToSet::singleton(r.loc("a")));
    }
}

void testScenarios9To15() {
    ++gCasesRun;
    using namespace rkcc::alias;

    // Scenario 9: Multiple incoming edges r = p; r = q; (sources p & q stay disjoint!)
    {
        const auto r = runAndersen(
            "int main() { int a = 10; int b = 20; int *p = &a; int *q = &b; int *r = p; r = q; return 0; }\n");
        CHECK(r.andersen.success());
        CHECK(r.ptr("p")->locations == PointsToSet::singleton(r.loc("a")));
        CHECK(r.ptr("q")->locations == PointsToSet::singleton(r.loc("b")));
        PointsToSet ab;
        ab.insert(r.loc("a"));
        ab.insert(r.loc("b"));
        CHECK(r.ptr("r")->locations == ab);
        CHECK(*r.alias("p", "q").kind == AliasKind::NoAlias);
        CHECK(*r.alias("p", "r").kind == AliasKind::MayAlias);
        CHECK(*r.alias("q", "r").kind == AliasKind::MayAlias);
    }

    // Scenario 10: Integer load & store do not modify pointer inclusion relationships
    {
        const auto r = runAndersen(
            "int main() { int a = 10; int *p = &a; int *q = p; *p = 50; int x = *q; return 0; }\n");
        CHECK(r.andersen.success());
        CHECK(r.ptr("p")->locations == PointsToSet::singleton(r.loc("a")));
        CHECK(r.ptr("q")->locations == PointsToSet::singleton(r.loc("a")));
        CHECK(*r.alias("p", "q").kind == AliasKind::MustAlias);
    }

    // Scenario 11: Uninitialized pointer
    {
        const auto r = runAndersen(
            "int main() { int a = 10; int *p; int *q = &a; return 0; }\n");
        CHECK(r.andersen.success());
        CHECK(r.ptr("p")->mayBeUninitialized);
        CHECK(*r.alias("p", "q").kind == AliasKind::MayAlias);
    }

    // Scenario 12: Uninitialized copy followed by initialization preserves uncertainty on q
    {
        const auto r = runAndersen(
            "int main() { int a = 10; int *p; int *q = p; p = &a; return 0; }\n");
        CHECK(r.andersen.success());
        CHECK(r.ptr("q")->mayBeUninitialized);
        CHECK(*r.alias("p", "q").kind == AliasKind::MayAlias);
    }

    // Scenario 13: Nested scopes and shadowing
    {
        const auto r = runAndersen(
            "int main() {\n"
            "    int a = 10; int *p = &a;\n"
            "    { int a = 20; int *q = &a; }\n"
            "    return 0;\n"
            "}\n");
        CHECK(r.andersen.success());
        const MemoryLocationId outerA = r.loc("a", 1);
        const MemoryLocationId innerA = r.loc("a", 2);
        CHECK(outerA != innerA && innerA != kInvalidMemoryLocationId);
        CHECK(r.ptr("p", 1)->locations == PointsToSet::singleton(outerA));
        CHECK(r.ptr("q", 2)->locations == PointsToSet::singleton(innerA));
        CHECK(r.alias("p", "q").status == AliasQueryStatus::InactivePointer);
    }

    // Scenario 14: Expired memory reference
    {
        const auto r = runAndersen(
            "int main() { int *p; { int a = 10; p = &a; } return 0; }\n");
        CHECK(r.andersen.success());
        CHECK(r.ptr("p")->mayPointToExpired);
        CHECK(!r.andersen.mainFunction()->hasDefiniteValidity(PointerId::fromSymbol(r.sym("p"))));
    }

    // Scenario 15: Unreachable post-return instructions excluded
    {
        const auto r = runAndersen(
            "int main() { int a = 10; int b = 20; int *p = &a; return 0; p = &b; }\n");
        CHECK(r.andersen.success());
        CHECK(r.ptr("p")->locations == PointsToSet::singleton(r.loc("a")));
    }

    // Check printing
    const auto rep = runAndersen("int main() { int a=10; int b=20; int *p=&a; int *q=p; p=&b; return 0; }\n");
    std::cout << "--- Andersen Printer Sample ---\n"
              << formatAndersenResult(rep.andersen, true) << '\n';
}

} // namespace

int main() {
    testScenarios1To8();
    testScenarios9To15();

    if (gFailures != 0) {
        std::cerr << "andersen_integration_test FAILED (" << gFailures << " failures)\n";
        return 1;
    }
    std::cout << "andersen_integration_test PASSED (" << gCasesRun << " cases)\n";
    return 0;
}
