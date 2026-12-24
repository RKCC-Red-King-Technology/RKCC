#include "alias/alias_engine.h"
#include "andersen/andersen_analysis.h"
#include "cfg/cfg_builder.h"
#include "diagnostics/diagnostic_engine.h"
#include "ir/ir_generator.h"
#include "lexer/lexer.h"
#include "parser/parser.h"
#include "points_to/points_to_analysis.h"
#include "semantic/semantic_analyzer.h"
#include "source/source_manager.h"
#include "steensgaard/steensgaard_analysis.h"
#include "steensgaard/steensgaard_printer.h"
#include "tac/tac_formatter.h"

#include <iostream>
#include <set>
#include <string>
#include <vector>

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

using namespace rkcc::alias;

struct FullComparisonPipeline {
    SourceManager sm;
    DiagnosticEngine diag;
    IRGenerationResult ir;
    CFGBuildResult cfg;
    PointsToAnalysisResult seq;
    AndersenAnalysisResult andersen;
    SteensgaardAnalysisResult steensgaard;
    std::string tac;

    SymbolId sym(const std::string& name, ScopeId scope = 1) const {
        const auto* fn = ir.success() ? ir.program->mainFunction() : nullptr;
        if (fn == nullptr) {
            return kInvalidSymbolId;
        }
        for (const auto& s : fn->symbols) {
            if (s.name == name && s.scopeId == scope) {
                return s.id;
            }
        }
        return kInvalidSymbolId;
    }

    AliasKind aliasSteens(const std::string& lhs, const std::string& rhs) const {
        AliasAnalysis engine;
        const auto res = engine.querySteensgaardByName(steensgaard, lhs, rhs, "main");
        CHECK(res.succeeded());
        return *res.kind;
    }

    AliasKind aliasAndersen(const std::string& lhs, const std::string& rhs) const {
        AliasAnalysis engine;
        const auto res = engine.queryAndersenByName(andersen, lhs, rhs, "main");
        CHECK(res.succeeded());
        return *res.kind;
    }

    AliasKind aliasSeq(const std::string& lhs, const std::string& rhs) const {
        AliasAnalysis engine;
        const auto res = engine.queryByName(seq, lhs, rhs, "main");
        CHECK(res.succeeded());
        return *res.kind;
    }

    std::set<std::string> targetNamesSteens(SymbolId symId) const {
        const auto* fn = steensgaard.mainFunction();
        const PointerState* st = fn != nullptr ? fn->findPointerState(symId) : nullptr;
        std::set<std::string> names;
        if (st == nullptr) {
            return names;
        }
        for (MemoryLocationId loc : st->locations.elements()) {
            const AbstractObject* obj = fn->memoryModel.findObject(loc);
            if (obj != nullptr) {
                names.insert(obj->name);
            }
        }
        return names;
    }
};

FullComparisonPipeline runAll(const std::string& code) {
    FullComparisonPipeline r;
    const SourceBuffer& buf = r.sm.loadFromString(code, "scenario.cpp");
    Lexer lexer(buf, r.diag);
    const auto tokens = lexer.tokenize();
    Parser parser(tokens, r.diag);
    const auto parsed = parser.parse();
    SemanticAnalyzer sema(r.diag);
    const auto sem = sema.analyze(parsed);
    IRGenerator irGen(r.diag);
    r.ir = irGen.generate(parsed, sem);
    if (!r.ir.success()) {
        return r;
    }
    TACFormatter tacFmt(r.diag);
    const auto tacRes = tacFmt.format(r.ir);
    if (tacRes.success()) {
        r.tac = tacRes.formatText();
    }
    CFGBuilder cfgBuilder(r.diag);
    r.cfg = cfgBuilder.build(r.ir);
    if (!r.cfg.success()) {
        return r;
    }
    PointsToAnalysis seqEngine(r.diag);
    r.seq = seqEngine.analyze(*r.ir.program, r.cfg);
    AndersenAnalysis andEngine(r.diag);
    r.andersen = andEngine.analyze(*r.ir.program, r.cfg);
    SteensgaardAnalysis stEngine(r.diag);
    r.steensgaard = stEngine.analyze(*r.ir.program, r.cfg);
    return r;
}

void assertPrecisionLattice(const FullComparisonPipeline& r) {
    const auto* fnAnd = r.andersen.mainFunction();
    const auto* fnSt = r.steensgaard.mainFunction();
    CHECK(fnAnd != nullptr && fnSt != nullptr);
    if (fnAnd == nullptr || fnSt == nullptr) {
        return;
    }

    // For every pointer symbol, Andersen(p) <= Steensgaard(p)
    for (const auto& [ptr, andState] : fnAnd->functionWideState.pointerStates()) {
        const PointerState* stState = fnSt->findPointerState(ptr);
        CHECK(stState != nullptr);
        if (stState != nullptr) {
            for (MemoryLocationId loc : andState.locations.elements()) {
                CHECK(stState->locations.contains(loc));
            }
        }
    }
}

void testT1ToT5CoreUnificationScenarios() {
    // T1: Single pointer address-of
    ++gCasesRun;
    {
        const auto r = runAll("int main() { int a = 1; int *p = &a; return 0; }\n");
        CHECK(r.steensgaard.success());
        CHECK(r.targetNamesSteens(r.sym("p")) == std::set<std::string>{"a"});
        CHECK(r.steensgaard.mainFunction()->findEquivalenceClassId(PointerId::fromSymbol(r.sym("p"))) == 1);
    }

    // T2: Pointer copy unification chain
    ++gCasesRun;
    {
        const auto r = runAll("int main() { int a = 1; int *p = &a; int *q = p; return 0; }\n");
        CHECK(r.steensgaard.success());
        CHECK(r.targetNamesSteens(r.sym("p")) == std::set<std::string>{"a"});
        CHECK(r.targetNamesSteens(r.sym("q")) == std::set<std::string>{"a"});
        CHECK(r.steensgaard.mainFunction()->equivalenceClasses.size() == 1);
        CHECK(r.aliasSteens("p", "q") == AliasKind::MustAlias);
        CHECK(r.aliasAndersen("p", "q") == AliasKind::MustAlias);
        CHECK(r.aliasSeq("p", "q") == AliasKind::MustAlias);
    }

    // T3: Reassignment collapse after copy
    ++gCasesRun;
    {
        const auto r = runAll(
            "int main() { int a = 1; int b = 2; int *p = &a; int *q = p; p = &b; return 0; }\n");
        CHECK(r.steensgaard.success());
        CHECK(r.targetNamesSteens(r.sym("p")) == (std::set<std::string>{"a", "b"}));
        CHECK(r.targetNamesSteens(r.sym("q")) == (std::set<std::string>{"a", "b"}));
        CHECK(r.aliasSeq("p", "q") == AliasKind::NoAlias);
        CHECK(r.aliasAndersen("p", "q") == AliasKind::MayAlias);
        CHECK(r.aliasSteens("p", "q") == AliasKind::MayAlias);
    }

    // T4: Classic 3-algorithm divergence (bidirectional collapse):
    // int *p = &a; int *q = &b; int *r = p; r = q;
    ++gCasesRun;
    {
        const auto r = runAll(
            "int main() {\n"
            "    int a = 1; int b = 2;\n"
            "    int *p = &a; int *q = &b;\n"
            "    int *r = p; r = q;\n"
            "    return 0;\n"
            "}\n");
        CHECK(r.steensgaard.success());
        // Steensgaard collapses {p, q, r} -> {a, b}
        CHECK(r.steensgaard.mainFunction()->equivalenceClasses.size() == 1);
        CHECK(r.targetNamesSteens(r.sym("p")) == (std::set<std::string>{"a", "b"}));
        CHECK(r.targetNamesSteens(r.sym("q")) == (std::set<std::string>{"a", "b"}));
        CHECK(r.targetNamesSteens(r.sym("r")) == (std::set<std::string>{"a", "b"}));
        CHECK(r.aliasSeq("p", "q") == AliasKind::NoAlias);
        CHECK(r.aliasAndersen("p", "q") == AliasKind::NoAlias);
        CHECK(r.aliasSteens("p", "q") == AliasKind::MayAlias); // Steensgaard loses direction!
        CHECK(r.aliasSeq("p", "r") == AliasKind::NoAlias);
        CHECK(r.aliasAndersen("p", "r") == AliasKind::MayAlias);
        CHECK(r.aliasSteens("p", "r") == AliasKind::MayAlias);
        CHECK(r.aliasSeq("q", "r") == AliasKind::MustAlias);
        CHECK(r.aliasAndersen("q", "r") == AliasKind::MayAlias);
        CHECK(r.aliasSteens("q", "r") == AliasKind::MayAlias);
        assertPrecisionLattice(r);
    }

    // T5: Cyclic pointer assignment
    ++gCasesRun;
    {
        const auto r = runAll("int main() { int a = 1; int *p = &a; int *q = p; p = q; return 0; }\n");
        CHECK(r.steensgaard.success());
        CHECK(r.targetNamesSteens(r.sym("p")) == std::set<std::string>{"a"});
        CHECK(r.targetNamesSteens(r.sym("q")) == std::set<std::string>{"a"});
        CHECK(r.aliasSteens("p", "q") == AliasKind::MustAlias);
    }
}

void testT6ToT10DisjointDereferenceAndUninitialized() {
    // T6: Separate equivalence classes remain disjoint
    ++gCasesRun;
    {
        const auto r = runAll(
            "int main() {\n"
            "    int a = 1; int b = 2;\n"
            "    int *p = &a; int *q = p;\n"
            "    int *r = &b; int *s = r;\n"
            "    return 0;\n"
            "}\n");
        CHECK(r.steensgaard.success());
        CHECK(r.steensgaard.mainFunction()->equivalenceClasses.size() == 2);
        CHECK(r.aliasSteens("p", "q") == AliasKind::MustAlias);
        CHECK(r.aliasSteens("r", "s") == AliasKind::MustAlias);
        CHECK(r.aliasSteens("p", "r") == AliasKind::NoAlias);
        CHECK(r.aliasSteens("q", "s") == AliasKind::NoAlias);
    }

    // T7: Dereference load & store do not alter pointer equivalence classes
    ++gCasesRun;
    {
        const auto r = runAll(
            "int main() {\n"
            "    int a = 10; int b = 20;\n"
            "    int *p = &a; int *q = &b;\n"
            "    *p = *q + 1;\n"
            "    return *p;\n"
            "}\n");
        CHECK(r.steensgaard.success());
        CHECK(r.steensgaard.mainFunction()->equivalenceClasses.size() == 2);
        CHECK(r.aliasSteens("p", "q") == AliasKind::NoAlias);
    }

    // T8: Uninitialized pointer -> MayAlias conservatively (not MustAlias/NoAlias)
    ++gCasesRun;
    {
        const auto r = runAll("int main() { int a = 1; int *p; int *q = &a; return 0; }\n");
        CHECK(r.steensgaard.success());
        CHECK(r.targetNamesSteens(r.sym("p")).empty());
        CHECK(!r.steensgaard.mainFunction()->hasDefiniteValidity(PointerId::fromSymbol(r.sym("p"))));
        CHECK(r.aliasSteens("p", "q") == AliasKind::MayAlias);
    }

    // T9: Shared concrete target collapses pointers
    // int *p = &a; int *q = &a; p = &b;
    // Andersen keeps q -> {a}, p -> {a, b}; Steensgaard merges p and q via Obj(a)!
    ++gCasesRun;
    {
        const auto r = runAll(
            "int main() { int a = 1; int b = 2; int *p = &a; int *q = &a; p = &b; return 0; }\n");
        CHECK(r.steensgaard.success());
        CHECK(r.steensgaard.mainFunction()->equivalenceClasses.size() == 1);
        CHECK(r.targetNamesSteens(r.sym("p")) == (std::set<std::string>{"a", "b"}));
        CHECK(r.targetNamesSteens(r.sym("q")) == (std::set<std::string>{"a", "b"}));
        CHECK(r.aliasSeq("p", "q") == AliasKind::NoAlias);
        CHECK(r.aliasAndersen("p", "q") == AliasKind::MayAlias);
        CHECK(r.aliasSteens("p", "q") == AliasKind::MayAlias);
        assertPrecisionLattice(r);
    }

    // T10: Copy of uninitialized pointer
    ++gCasesRun;
    {
        const auto r = runAll("int main() { int *p; int *q = p; return 0; }\n");
        CHECK(r.steensgaard.success());
        CHECK(r.steensgaard.mainFunction()->equivalenceClasses.size() == 1);
        CHECK(r.targetNamesSteens(r.sym("p")).empty());
        CHECK(r.targetNamesSteens(r.sym("q")).empty());
        CHECK(!r.steensgaard.mainFunction()->hasDefiniteValidity(PointerId::fromSymbol(r.sym("q"))));
        CHECK(r.aliasSteens("p", "q") == AliasKind::MayAlias);
    }
}

void testT11ToT15LifetimesScopeShadowingAndLattice() {
    // T11: Inner-scope address leakage makes pointer target invalid/expired at exit
    ++gCasesRun;
    {
        const auto r = runAll(
            "int main() {\n"
            "    int a = 1;\n"
            "    int *p = &a;\n"
            "    {\n"
            "        int b = 2;\n"
            "        p = &b;\n"
            "    }\n"
            "    return 0;\n"
            "}\n");
        CHECK(r.steensgaard.success());
        const auto symP = r.sym("p");
        CHECK(r.targetNamesSteens(symP) == (std::set<std::string>{"a", "b"}));
        CHECK(!r.steensgaard.mainFunction()->hasDefiniteValidity(PointerId::fromSymbol(symP)));
    }

    // T12: Nested scope variable shadowing preserves distinct SymbolIds
    ++gCasesRun;
    {
        const auto r = runAll(
            "int main() {\n"
            "    int x = 1;\n"
            "    int *p = &x;\n"
            "    {\n"
            "        int x = 2;\n"
            "        int *q = &x;\n"
            "    }\n"
            "    return 0;\n"
            "}\n");
        CHECK(r.steensgaard.success());
        const SymbolId pId = r.sym("p", 1);
        SymbolId qId = kInvalidSymbolId;
        for (const auto& s : r.ir.program->mainFunction()->symbols) {
            if (s.name == "q") {
                qId = s.id;
            }
        }
        CHECK(pId != kInvalidSymbolId && qId != kInvalidSymbolId);
        CHECK(r.steensgaard.mainFunction()->equivalenceClasses.size() == 2);
        CHECK(r.targetNamesSteens(pId) == std::set<std::string>{"x"});
        CHECK(r.targetNamesSteens(qId) == std::set<std::string>{"x"});
        CHECK(r.steensgaard.mainFunction()->findEquivalenceClassId(PointerId::fromSymbol(pId)) !=
              r.steensgaard.mainFunction()->findEquivalenceClassId(PointerId::fromSymbol(qId)));
        AliasAnalysis engine;
        const auto qr = engine.querySteensgaard(
            r.steensgaard, AliasQuery{"main", PointerId::fromSymbol(pId), PointerId::fromSymbol(qId)});
        // Inner-scope pointer q is inactive at function exit
        CHECK(qr.status == AliasQueryStatus::InactivePointer);
    }

    // T13: Post-return unreachable pointer instructions are excluded
    ++gCasesRun;
    {
        const auto r = runAll(
            "int main() {\n"
            "    int a = 1; int b = 2;\n"
            "    int *p = &a;\n"
            "    return 0;\n"
            "    int *q = &b;\n"
            "    p = q;\n"
            "}\n");
        CHECK(r.steensgaard.success());
        CHECK(r.targetNamesSteens(r.sym("p")) == std::set<std::string>{"a"});
        // q was declared after return; unreachable assignment is filtered and q is inactive at exit
        CHECK(r.targetNamesSteens(r.sym("q")).empty());
        AliasAnalysis engine;
        const auto pq = engine.querySteensgaardByName(r.steensgaard, "p", "q", "main");
        CHECK(pq.status == AliasQueryStatus::InactivePointer);

        const auto r2 = runAll(
            "int main() { int a = 1; int b = 2; int *p = &a; int *q = p; return 0; p = &b; }\n");
        CHECK(r2.steensgaard.success());
        CHECK(r2.targetNamesSteens(r2.sym("p")) == std::set<std::string>{"a"});
        CHECK(r2.aliasSteens("p", "q") == AliasKind::MustAlias);
    }

    // T14: Multi-step nested scope chain & printer sanity
    ++gCasesRun;
    {
        const auto r = runAll(
            "int main() {\n"
            "    int a = 1; int b = 2; int c = 3;\n"
            "    int *p = &a; int *q = &b; int *r = &c;\n"
            "    int *t1 = p;\n"
            "    int *t2 = q;\n"
            "    t1 = t2;\n"
            "    t2 = r;\n"
            "    return 0;\n"
            "}\n");
        CHECK(r.steensgaard.success());
        CHECK(r.steensgaard.mainFunction()->equivalenceClasses.size() == 1);
        CHECK(r.targetNamesSteens(r.sym("p")) == (std::set<std::string>{"a", "b", "c"}));
        const std::string printed = formatSteensgaardResult(r.steensgaard, true);
        CHECK(printed.find("Equivalence Classes") != std::string::npos);
        CHECK(printed.find("C1:") != std::string::npos);
    }

    // T15: Cross-algorithm precision lattice & symmetric query check
    ++gCasesRun;
    {
        const std::vector<std::string> corpus = {
            "int main() { int a = 1; int *p = &a; return 0; }\n",
            "int main() { int a = 1; int b = 2; int *p = &a; int *q = &b; int *r = p; r = q; return 0; }\n",
            "int main() { int a = 1; int b = 2; int *p = &a; int *q = &a; p = &b; return 0; }\n",
            "int main() { int a = 1; int b = 2; int c = 3; int *p = &a; int *q = p; q = &b; int *r = &c; r = q; return 0; }\n",
        };
        for (const auto& code : corpus) {
            const auto r = runAll(code);
            CHECK(r.seq.success() && r.andersen.success() && r.steensgaard.success());
            assertPrecisionLattice(r);

            AliasAnalysis engine;
            const auto stRep = engine.buildSteensgaardPairwiseReport(r.steensgaard, "main");
            const auto andRep = engine.buildAndersenPairwiseReport(r.andersen, "main");
            CHECK(stRep.pairs.size() == andRep.pairs.size());
            for (std::size_t i = 0; i < stRep.pairs.size(); ++i) {
                const auto stPair = stRep.pairs[i].result.kind;
                const auto andPair = andRep.pairs[i].result.kind;
                // Sound coarsening invariant: Steensgaard never says NoAlias when Andersen says alias
                if (stPair == AliasKind::NoAlias) {
                    CHECK(andPair == AliasKind::NoAlias);
                }
            }
        }
    }
}

} // namespace

int main() {
    testT1ToT5CoreUnificationScenarios();
    testT6ToT10DisjointDereferenceAndUninitialized();
    testT11ToT15LifetimesScopeShadowingAndLattice();

    if (gFailures != 0) {
        std::cerr << "steensgaard_integration_test FAILED (" << gFailures << " failures)\n";
        return 1;
    }
    std::cout << "steensgaard_integration_test PASSED (" << gCasesRun << " cases)\n";
    return 0;
}
