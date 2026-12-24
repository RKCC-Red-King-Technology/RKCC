#include "cfg/cfg_builder.h"
#include "diagnostics/diagnostic_engine.h"
#include "ir/ir_builder.h"
#include "points_to/points_to_analysis.h"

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

bool hasDiagCode(const rkcc::alias::DiagnosticEngine& diag, const std::string& code) {
    for (const auto& d : diag.diagnostics()) {
        if (d.code == code && d.phase == rkcc::alias::CompilerPhase::PointsTo) {
            return true;
        }
    }
    return false;
}

void testTransfersAndReachabilityDirectly() {
    ++gCasesRun;
    using namespace rkcc::alias;

    IRBuilder ir("main", SemanticType::makeInt());
    ir.setSymbols({
        IRSymbolInfo{1, "a", SemanticType::makeInt(), 1, SourceRange{}, true},
        IRSymbolInfo{2, "b", SemanticType::makeInt(), 1, SourceRange{}, true},
        IRSymbolInfo{3, "p", SemanticType::makeIntPointer(), 1, SourceRange{}, true},
        IRSymbolInfo{4, "q", SemanticType::makeIntPointer(), 1, SourceRange{}, true},
    });
    ir.setCurrentScope(1);
    ir.recordScopeEnter(1, SourceRange{});
    ir.recordVariableDeclared(1, 1, SourceRange{});
    ir.emitAssign(IROperand::makeSymbol(1, SemanticType::makeInt()), 10, SourceRange{});
    ir.recordVariableDeclared(2, 1, SourceRange{});
    ir.emitAssign(IROperand::makeSymbol(2, SemanticType::makeInt()), 20, SourceRange{});
    ir.recordVariableDeclared(3, 1, SourceRange{});
    const InstructionId idAddrA = ir.emitAddressOf(
        IROperand::makeSymbol(3, SemanticType::makeIntPointer()),
        IRSymbolRef{1, SemanticType::makeInt()},
        SourceRange{});
    ir.recordVariableDeclared(4, 1, SourceRange{});
    ir.emitCopy(IROperand::makeSymbol(4, SemanticType::makeIntPointer()),
                IROperand::makeSymbol(3, SemanticType::makeIntPointer()),
                SourceRange{});
    // Self-copy safety
    ir.emitCopy(IROperand::makeSymbol(4, SemanticType::makeIntPointer()),
                IROperand::makeSymbol(4, SemanticType::makeIntPointer()),
                SourceRange{});
    // Strong update p = &b
    const InstructionId idAddrB = ir.emitAddressOf(
        IROperand::makeSymbol(3, SemanticType::makeIntPointer()),
        IRSymbolRef{2, SemanticType::makeInt()},
        SourceRange{});
    // Load, UnaryOp, BinaryOp, Store must not alter pointer targets
    const IROperand t1 = ir.createTemporary(SemanticType::makeInt(), SourceRange{});
    const IROperand t2 = ir.createTemporary(SemanticType::makeInt(), SourceRange{});
    ir.emitLoad(t1, IROperand::makeSymbol(4, SemanticType::makeIntPointer()), SourceRange{});
    ir.emitUnaryOp(t2, IRUnaryOperator::Minus, t1, SourceRange{});
    ir.emitStore(IROperand::makeSymbol(3, SemanticType::makeIntPointer()), t2, SourceRange{});
    ir.emitReturn(IROperand::makeConstant(0), SourceRange{});
    // Unreachable post-return reassignment
    const InstructionId idDead = ir.emitAddressOf(
        IROperand::makeSymbol(4, SemanticType::makeIntPointer()),
        IRSymbolRef{2, SemanticType::makeInt()},
        SourceRange{});
    ir.recordScopeExit(1, SourceRange{});

    IRProgram prog;
    prog.functions.push_back(std::move(ir).build());

    DiagnosticEngine diag;
    CFGBuilder cfgBuilder(diag);
    const CFGBuildResult cfgRes = cfgBuilder.build(prog);
    CHECK(cfgRes.success());

    PointsToAnalysis engine(diag);
    const PointsToAnalysisResult res = engine.analyze(prog, cfgRes);
    CHECK(res.success());
    CHECK(!diag.hasErrors());

    const MemoryLocationId locA = res.findMemoryLocation(1);
    const MemoryLocationId locB = res.findMemoryLocation(2);
    CHECK(locA == 1 && locB == 2);

    CHECK(res.findPointerStateBefore(idAddrA, 3)->mayBeUninitialized);
    CHECK(res.findPointerStateAfter(idAddrA, 3)->locations == PointsToSet::singleton(locA));
    CHECK(res.findPointerStateBefore(idAddrB, 3)->locations == PointsToSet::singleton(locA));
    CHECK(res.findPointerStateAfter(idAddrB, 3)->locations == PointsToSet::singleton(locB));
    CHECK(res.findPointerStateAfter(idAddrB, 4)->locations == PointsToSet::singleton(locA));

    // Unreachable instruction snapshot exists with reachable=false and no active state
    const auto* deadSnap = res.mainFunction()->findSnapshot(idDead);
    CHECK(deadSnap != nullptr && !deadSnap->reachable);
    CHECK(res.findPointerStateAfter(idDead, 4) == nullptr);

    const PointsToState& last = res.mainFunction()->lastReachableState;
    CHECK(last.findPointerState(PointerId::fromSymbol(3))->locations == PointsToSet::singleton(locB));
    CHECK(last.findPointerState(PointerId::fromSymbol(4))->locations == PointsToSet::singleton(locA));
    CHECK(res.mainFunction()->exitState.empty());
    CHECK(res.mainFunction()->exitState.hasExpiredLocation(locA));
}

void testEmptyExecutablePathAndUncertainCopy() {
    ++gCasesRun;
    using namespace rkcc::alias;

    {
        IRBuilder ir("main", SemanticType::makeInt());
        ir.setSymbols({IRSymbolInfo{1, "p", SemanticType::makeIntPointer(), 1, SourceRange{}, false}});
        ir.recordScopeEnter(1, SourceRange{});
        ir.recordVariableDeclared(1, 1, SourceRange{});
        ir.recordScopeExit(1, SourceRange{});
        IRProgram prog;
        prog.functions.push_back(std::move(ir).build());

        DiagnosticEngine diag;
        CFGBuilder cfgBuilder(diag);
        const CFGBuildResult cfg = cfgBuilder.build(prog);
        CHECK(cfg.success());

        PointsToAnalysis engine(diag);
        const PointsToAnalysisResult res = engine.analyze(prog, cfg);
        CHECK(res.success());
        const FunctionPointsToResult* mainFn = res.mainFunction();
        CHECK(mainFn != nullptr);
        if (mainFn != nullptr) {
            CHECK(mainFn->snapshots.empty());
            const PointerState* pState =
                mainFn->lastReachableState.findPointerState(PointerId::fromSymbol(1));
            CHECK(pState != nullptr && pState->mayBeUninitialized);
            CHECK(mainFn->exitState.empty());
            CHECK(mainFn->exitState.hasExpiredLocation(res.findMemoryLocation(1)));
        }
    }

    {
        IRBuilder ir("main", SemanticType::makeInt());
        ir.setSymbols({
            IRSymbolInfo{1, "p", SemanticType::makeIntPointer(), 1, SourceRange{}, false},
            IRSymbolInfo{2, "q", SemanticType::makeIntPointer(), 1, SourceRange{}, true},
        });
        ir.setCurrentScope(1);
        ir.recordScopeEnter(1, SourceRange{});
        ir.recordVariableDeclared(1, 1, SourceRange{});
        ir.recordVariableDeclared(2, 1, SourceRange{});
        ir.emitCopy(IROperand::makeSymbol(2, SemanticType::makeIntPointer()),
                    IROperand::makeSymbol(1, SemanticType::makeIntPointer()),
                    SourceRange{});
        ir.emitLoad(ir.createTemporary(SemanticType::makeInt(), SourceRange{}),
                    IROperand::makeSymbol(2, SemanticType::makeIntPointer()),
                    SourceRange{});
        ir.emitReturn(IROperand::makeConstant(0), SourceRange{});
        ir.recordScopeExit(1, SourceRange{});

        IRProgram prog;
        prog.functions.push_back(std::move(ir).build());

        DiagnosticEngine diag;
        CFGBuilder cfgBuilder(diag);
        const CFGBuildResult cfg = cfgBuilder.build(prog);
        PointsToAnalysis engine(diag);
        const PointsToAnalysisResult res = engine.analyze(prog, cfg);
        CHECK(res.success());
        CHECK(!diag.hasErrors());
        CHECK(diag.warningCount() >= 2);
        CHECK(hasDiagCode(diag, "PTA-008"));
        CHECK(res.mainFunction()->lastReachableState.findPointerState(PointerId::fromSymbol(2))->mayBeUninitialized);
    }
}

void testInvalidAndUnsupportedControlFlowRejection() {
    ++gCasesRun;
    using namespace rkcc::alias;

    {
        IRProgram prog;
        CFGBuildResult failedCfg;
        failedCfg.ok = false;
        DiagnosticEngine diag;
        PointsToAnalysis engine(diag);
        const PointsToAnalysisResult res = engine.analyze(prog, failedCfg);
        CHECK(!res.success());
        CHECK(hasDiagCode(diag, "PTA-001"));
    }

    {
        IRBuilder ir("main", SemanticType::makeInt());
        ir.setCurrentScope(1);
        ir.emitReturn(IROperand::makeConstant(0), SourceRange{});
        IRProgram prog;
        prog.functions.push_back(std::move(ir).build());

        // Construct a branching CFG (Entry -> B2, Exit; Entry -> B2 & Exit is unsupported branch)
        ControlFlowGraph branchCfg("main");
        const BasicBlockId bEntry = branchCfg.addBlock(BasicBlockKind::Entry);
        const BasicBlockId bBody = branchCfg.addBlock(BasicBlockKind::Normal);
        const BasicBlockId bExit = branchCfg.addBlock(BasicBlockKind::Exit);
        BasicBlock* norm = branchCfg.findBlock(bBody);
        norm->instructionIds = {1};
        norm->programPoints = {0};
        branchCfg.mapInstruction(1, 0, bBody);
        branchCfg.addEdge(bEntry, bBody, CFGEdgeKind::EntryTransfer);
        branchCfg.addEdge(bEntry, bExit, CFGEdgeKind::Fallthrough);
        branchCfg.addEdge(bBody, bExit, CFGEdgeKind::ReturnToExit);
        for (BasicBlock& b : branchCfg.mutableBlocks()) {
            b.reachable = true;
        }

        CFGBuildResult cfgRes;
        cfgRes.graphs.push_back(std::move(branchCfg));
        cfgRes.ok = true;

        DiagnosticEngine diag;
        PointsToAnalysis engine(diag);
        const PointsToAnalysisResult res = engine.analyze(prog, cfgRes);
        CHECK(!res.success());
        CHECK(hasDiagCode(diag, "PTA-004"));
    }
}

} // namespace

int main() {
    testTransfersAndReachabilityDirectly();
    testEmptyExecutablePathAndUncertainCopy();
    testInvalidAndUnsupportedControlFlowRejection();

    if (gFailures != 0) {
        std::cerr << "points_to_analysis_test FAILED (" << gFailures << " failures)\n";
        return 1;
    }
    std::cout << "points_to_analysis_test PASSED (" << gCasesRun << " cases)\n";
    return 0;
}
