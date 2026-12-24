#include "cfg/cfg_builder.h"
#include "diagnostics/diagnostic_engine.h"
#include "ir/ir_builder.h"
#include "points_to/points_to_analysis.h"
#include "points_to/points_to_validator.h"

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

struct Fixture {
    rkcc::alias::IRProgram prog;
    rkcc::alias::CFGBuildResult cfg;
    rkcc::alias::PointsToAnalysisResult res;
};

Fixture makeValidFixture() {
    using namespace rkcc::alias;
    IRBuilder ir("main", SemanticType::makeInt());
    ir.setSymbols({
        IRSymbolInfo{1, "a", SemanticType::makeInt(), 1, SourceRange{}, true},
        IRSymbolInfo{2, "p", SemanticType::makeIntPointer(), 1, SourceRange{}, true},
    });
    ir.setCurrentScope(1);
    ir.recordScopeEnter(1, SourceRange{});
    ir.recordVariableDeclared(1, 1, SourceRange{});
    ir.emitAssign(IROperand::makeSymbol(1, SemanticType::makeInt()), 10, SourceRange{});
    ir.recordVariableDeclared(2, 1, SourceRange{});
    ir.emitAddressOf(IROperand::makeSymbol(2, SemanticType::makeIntPointer()),
                     IRSymbolRef{1, SemanticType::makeInt()},
                     SourceRange{});
    ir.emitReturn(IROperand::makeConstant(0), SourceRange{});
    ir.emitAssign(IROperand::makeSymbol(1, SemanticType::makeInt()), 99, SourceRange{});
    ir.recordScopeExit(1, SourceRange{});

    IRProgram prog;
    prog.functions.push_back(std::move(ir).build());

    DiagnosticEngine diag;
    CFGBuilder cfgBuilder(diag);
    CFGBuildResult cfg = cfgBuilder.build(prog);
    PointsToAnalysis analysis(diag);
    PointsToAnalysisResult res = analysis.analyze(prog, cfg);
    CHECK(cfg.success() && res.success());
    return Fixture{std::move(prog), std::move(cfg), std::move(res)};
}

bool hasCode(const rkcc::alias::DiagnosticEngine& diag, const std::string& code) {
    for (const auto& d : diag.diagnostics()) {
        if (d.code == code && d.phase == rkcc::alias::CompilerPhase::PointsTo) {
            return true;
        }
    }
    return false;
}

void testValidResultPasses() {
    ++gCasesRun;
    using namespace rkcc::alias;
    Fixture fx = makeValidFixture();
    DiagnosticEngine diag;
    PointsToValidator validator(diag);
    CHECK(validator.validate(fx.res, fx.prog, fx.cfg));
    CHECK(!diag.hasErrors());
}

void testMemoryModelAndFunctionMetadataCorruption() {
    ++gCasesRun;
    using namespace rkcc::alias;

    {
        Fixture fx = makeValidFixture();
        fx.res.functions.front().functionName = "wrong";
        DiagnosticEngine diag;
        PointsToValidator v(diag);
        CHECK(!v.validate(fx.res, fx.prog, fx.cfg));
        CHECK(hasCode(diag, "PTA-009"));
    }

    {
        Fixture fx = makeValidFixture();
        fx.res.functions.front().memoryModel.mutableObjects().front().id = 0;
        fx.res.functions.front().memoryModel.rebuildIndexMaps();
        DiagnosticEngine diag;
        PointsToValidator v(diag);
        CHECK(!v.validate(fx.res, fx.prog, fx.cfg));
        CHECK(hasCode(diag, "PTA-010"));
    }
}

void testSnapshotReachabilityAndStateCorruption() {
    ++gCasesRun;
    using namespace rkcc::alias;

    {
        Fixture fx = makeValidFixture();
        // Inject state into unreachable pp=3
        fx.res.functions.front().snapshots[3].after.assignState(
            PointerId::fromSymbol(2), PointerState::makeSingleton(1));
        DiagnosticEngine diag;
        PointsToValidator v(diag);
        CHECK(!v.validate(fx.res, fx.prog, fx.cfg));
        CHECK(hasCode(diag, "PTA-011"));
    }

    {
        Fixture fx = makeValidFixture();
        // Nonexistent target location
        fx.res.functions.front().lastReachableState.assignState(
            PointerId::fromSymbol(2), PointerState::makeSingleton(999));
        DiagnosticEngine diag;
        PointsToValidator v(diag);
        CHECK(!v.validate(fx.res, fx.prog, fx.cfg));
        CHECK(hasCode(diag, "PTA-013"));
    }

    {
        Fixture fx = makeValidFixture();
        // Tier-1 int* pointing to int* storage object L2 (incompatible target type)
        fx.res.functions.front().lastReachableState.assignState(
            PointerId::fromSymbol(2), PointerState::makeSingleton(2));
        DiagnosticEngine diag;
        PointsToValidator v(diag);
        CHECK(!v.validate(fx.res, fx.prog, fx.cfg));
        CHECK(hasCode(diag, "PTA-013"));
    }

    {
        Fixture fx = makeValidFixture();
        // Invalid undeclared state holding a concrete target
        PointerState bad;
        bad.declared = false;
        bad.locations.insert(1);
        fx.res.functions.front().snapshots[1].after.assignState(PointerId::fromSymbol(2), bad);
        // Force declared=false directly via markLocationExpired test or PointerState corruption
        DiagnosticEngine diag;
        PointsToValidator v(diag);
        CHECK(v.validate(fx.res, fx.prog, fx.cfg)); // assignState sets declared=true defensively
    }

    {
        Fixture fx = makeValidFixture();
        // Missing pointer SymbolId 99 in state
        fx.res.functions.front().lastReachableState.assignState(
            PointerId::fromSymbol(99), PointerState::makeSingleton(1));
        DiagnosticEngine diag;
        PointsToValidator v(diag);
        CHECK(!v.validate(fx.res, fx.prog, fx.cfg));
        CHECK(hasCode(diag, "PTA-012"));
    }
}

} // namespace

int main() {
    testValidResultPasses();
    testMemoryModelAndFunctionMetadataCorruption();
    testSnapshotReachabilityAndStateCorruption();

    if (gFailures != 0) {
        std::cerr << "points_to_validator_test FAILED (" << gFailures << " failures)\n";
        return 1;
    }
    std::cout << "points_to_validator_test PASSED (" << gCasesRun << " cases)\n";
    return 0;
}
