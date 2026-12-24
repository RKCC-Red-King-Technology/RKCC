#include "cfg/cfg_builder.h"
#include "cfg/cfg_validator.h"
#include "diagnostics/diagnostic_engine.h"
#include "ir/ir_builder.h"
#include "ir/ir_program.h"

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
    rkcc::alias::IRFunction fn;
    rkcc::alias::ControlFlowGraph cfg;
};

Fixture makeValidFixture() {
    using namespace rkcc::alias;
    IRBuilder builder("main", SemanticType::makeInt());
    builder.setSymbols({IRSymbolInfo{1, "x", SemanticType::makeInt(), 1, SourceRange{}}});
    builder.setCurrentScope(1);
    const IROperand dstX = IROperand::makeSymbol(1, SemanticType::makeInt());
    builder.emitAssign(dstX, 7, SourceRange{});
    builder.emitReturn(dstX, SourceRange{});

    IRFunction fn = std::move(builder).build();
    IRProgram prog;
    prog.functions.push_back(fn);

    DiagnosticEngine diag;
    CFGBuilder cfgBuilder(diag);
    CFGBuildResult built = cfgBuilder.build(prog);
    CHECK(built.success());

    return Fixture{std::move(fn), std::move(built.graphs.front())};
}

bool hasCode(const rkcc::alias::DiagnosticEngine& diag, const std::string& code) {
    for (const auto& d : diag.diagnostics()) {
        if (d.code == code && d.phase == rkcc::alias::CompilerPhase::CFG) {
            return true;
        }
    }
    return false;
}

void testValidCfgPasses() {
    ++gCasesRun;
    using namespace rkcc::alias;
    Fixture fx = makeValidFixture();
    DiagnosticEngine diag;
    CFGValidator validator(diag);
    CHECK(validator.validate(fx.cfg));
    CHECK(validator.validate(fx.cfg, fx.fn));
    CHECK(!diag.hasErrors());
}

void testFunctionNameAndBlockStructureErrors() {
    ++gCasesRun;
    using namespace rkcc::alias;

    {
        Fixture fx = makeValidFixture();
        fx.cfg.setFunctionName("other");
        DiagnosticEngine diag;
        CFGValidator validator(diag);
        CHECK(!validator.validate(fx.cfg, fx.fn));
        CHECK(hasCode(diag, "CFG-003"));
    }

    {
        ControlFlowGraph empty("main");
        DiagnosticEngine diag;
        CFGValidator validator(diag);
        CHECK(!validator.validate(empty));
        CHECK(hasCode(diag, "CFG-004"));
    }

    {
        Fixture fx = makeValidFixture();
        fx.cfg.addBlock(BasicBlockKind::Entry); // second entry
        DiagnosticEngine diag;
        CFGValidator validator(diag);
        CHECK(!validator.validate(fx.cfg));
        CHECK(hasCode(diag, "CFG-004"));
    }

    {
        Fixture fx = makeValidFixture();
        fx.cfg.findBlock(fx.cfg.entryBlockId())->instructionIds.push_back(1);
        fx.cfg.findBlock(fx.cfg.entryBlockId())->programPoints.push_back(0);
        fx.cfg.rebuildIndexMaps();
        DiagnosticEngine diag;
        CFGValidator validator(diag);
        CHECK(!validator.validate(fx.cfg));
        CHECK(hasCode(diag, "CFG-005"));
    }
}

void testEdgeAndAdjacencyInvariantErrors() {
    ++gCasesRun;
    using namespace rkcc::alias;

    {
        Fixture fx = makeValidFixture();
        fx.cfg.mutableEdges().push_back(CFGEdge{2, 99, CFGEdgeKind::Fallthrough});
        DiagnosticEngine diag;
        CFGValidator validator(diag);
        CHECK(!validator.validate(fx.cfg));
        CHECK(hasCode(diag, "CFG-006"));
    }

    {
        Fixture fx = makeValidFixture();
        fx.cfg.mutableEdges().push_back(fx.cfg.edges().front()); // duplicate edge
        DiagnosticEngine diag;
        CFGValidator validator(diag);
        CHECK(!validator.validate(fx.cfg));
        CHECK(hasCode(diag, "CFG-006"));
    }

    {
        Fixture fx = makeValidFixture();
        const BasicBlockId normalId = fx.cfg.findBlockForProgramPoint(0);
        fx.cfg.addEdge(normalId, fx.cfg.entryBlockId(), CFGEdgeKind::Fallthrough);
        DiagnosticEngine diag;
        CFGValidator validator(diag);
        CHECK(!validator.validate(fx.cfg));
        CHECK(hasCode(diag, "CFG-006"));
    }

    {
        Fixture fx = makeValidFixture();
        const BasicBlockId normalId = fx.cfg.findBlockForProgramPoint(0);
        fx.cfg.findBlock(normalId)->successors.clear();
        DiagnosticEngine diag;
        CFGValidator validator(diag);
        CHECK(!validator.validate(fx.cfg));
        CHECK(hasCode(diag, "CFG-007"));
    }
}

void testInstructionCoverageTerminatorAndReachabilityErrors() {
    ++gCasesRun;
    using namespace rkcc::alias;

    {
        Fixture fx = makeValidFixture();
        const BasicBlockId normalId = fx.cfg.findBlockForProgramPoint(0);
        BasicBlock* normal = fx.cfg.findBlock(normalId);
        normal->instructionIds.pop_back();
        normal->programPoints.pop_back();
        fx.cfg.rebuildIndexMaps();
        DiagnosticEngine diag;
        CFGValidator validator(diag);
        CHECK(!validator.validate(fx.cfg, fx.fn));
        CHECK(hasCode(diag, "CFG-008"));
    }

    {
        Fixture fx = makeValidFixture();
        const BasicBlockId normalId = fx.cfg.findBlockForProgramPoint(0);
        BasicBlock* normal = fx.cfg.findBlock(normalId);
        std::swap(normal->instructionIds[0], normal->instructionIds[1]);
        std::swap(normal->programPoints[0], normal->programPoints[1]);
        fx.cfg.rebuildIndexMaps();
        DiagnosticEngine diag;
        CFGValidator validator(diag);
        CHECK(!validator.validate(fx.cfg, fx.fn));
        CHECK(hasCode(diag, "CFG-009"));
    }

    {
        Fixture fx = makeValidFixture();
        const BasicBlockId normalId = fx.cfg.findBlockForProgramPoint(0);
        for (CFGEdge& edge : fx.cfg.mutableEdges()) {
            if (edge.from == normalId) {
                edge.kind = CFGEdgeKind::Fallthrough;
            }
        }
        DiagnosticEngine diag;
        CFGValidator validator(diag);
        CHECK(!validator.validate(fx.cfg, fx.fn));
        CHECK(hasCode(diag, "CFG-009"));
    }

    {
        Fixture fx = makeValidFixture();
        fx.cfg.findBlock(fx.cfg.exitBlockId())->reachable = false;
        DiagnosticEngine diag;
        CFGValidator validator(diag);
        CHECK(!validator.validate(fx.cfg, fx.fn));
        CHECK(hasCode(diag, "CFG-010"));
    }
}

} // namespace

int main() {
    testValidCfgPasses();
    testFunctionNameAndBlockStructureErrors();
    testEdgeAndAdjacencyInvariantErrors();
    testInstructionCoverageTerminatorAndReachabilityErrors();

    if (gFailures != 0) {
        std::cerr << "cfg_validator_test FAILED (" << gFailures << " failures)\n";
        return 1;
    }
    std::cout << "cfg_validator_test PASSED (" << gCasesRun << " cases)\n";
    return 0;
}
