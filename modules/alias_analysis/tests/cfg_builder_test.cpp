#include "cfg/cfg_builder.h"
#include "diagnostics/diagnostic_engine.h"
#include "ir/ir_builder.h"
#include "ir/ir_generator.h"
#include "ir/ir_program.h"

#include <iostream>
#include <memory>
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

rkcc::alias::IRFunction makeEmptyMainFunction() {
    using namespace rkcc::alias;
    IRFunction fn;
    fn.name = "main";
    fn.returnType = SemanticType::makeInt();
    return fn;
}

rkcc::alias::IRProgram makeSingleStraightLineProgram() {
    using namespace rkcc::alias;
    IRProgram prog;
    IRBuilder builder("main", SemanticType::makeInt());

    const SymbolId symA = 1;
    builder.setSymbols({IRSymbolInfo{symA, "a", SemanticType::makeInt(), 1, SourceRange{}}});
    builder.setCurrentScope(1);
    const IROperand dstA = IROperand::makeSymbol(symA, SemanticType::makeInt());
    builder.emitAssign(dstA, 42, SourceRange{});
    builder.emitReturn(dstA, SourceRange{});

    prog.functions.push_back(std::move(builder).build());
    return prog;
}

void testBuildStraightLineCfg() {
    ++gCasesRun;
    using namespace rkcc::alias;

    const IRProgram prog = makeSingleStraightLineProgram();
    DiagnosticEngine diag;
    CFGBuilder builder(diag);
    const CFGBuildResult res = builder.build(prog);

    CHECK(res.success());
    CHECK(!diag.hasErrors());
    const ControlFlowGraph* cfg = res.mainGraph();
    CHECK(cfg != nullptr);
    CHECK(cfg->blockCount() == 3);
    CHECK(cfg->normalBlockCount() == 1);
    CHECK(cfg->edgeCount() == 2);
    CHECK(cfg->reachableBlockCount() == 3);
    CHECK(cfg->unreachableBlockCount() == 0);

    const BasicBlock* entry = cfg->entryBlock();
    const BasicBlock* exit = cfg->exitBlock();
    CHECK(entry != nullptr && entry->successors.size() == 1);
    CHECK(exit != nullptr && exit->predecessors.size() == 1);

    const BasicBlockId normalId = entry->successors.front();
    const BasicBlock* normal = cfg->findBlock(normalId);
    CHECK(normal != nullptr);
    CHECK(normal->kind == BasicBlockKind::Normal);
    CHECK(normal->instructionCount() == 2);
    CHECK(normal->instructionIds[0] == 1);
    CHECK(normal->instructionIds[1] == 2);
    CHECK(cfg->findBlockForInstruction(1) == normalId);
    CHECK(cfg->findBlockForInstruction(2) == normalId);
    CHECK(cfg->findBlockForProgramPoint(0) == normalId);
    CHECK(cfg->findBlockForProgramPoint(1) == normalId);
}

void testBuildEmptyInstructionFunction() {
    ++gCasesRun;
    using namespace rkcc::alias;

    IRProgram prog;
    prog.functions.push_back(makeEmptyMainFunction());

    DiagnosticEngine diag;
    CFGBuilder builder(diag);
    const CFGBuildResult res = builder.build(prog);

    CHECK(res.success());
    const ControlFlowGraph* cfg = res.mainGraph();
    CHECK(cfg != nullptr);
    CHECK(cfg->blockCount() == 2);
    CHECK(cfg->normalBlockCount() == 0);
    CHECK(cfg->edgeCount() == 1);
    CHECK(cfg->edges()[0].kind == CFGEdgeKind::EntryTransfer);
    CHECK(cfg->edges()[0].from == cfg->entryBlockId());
    CHECK(cfg->edges()[0].to == cfg->exitBlockId());
    CHECK(cfg->reachableBlockCount() == 2);
}

void testBuildPostReturnUnreachableBlocks() {
    ++gCasesRun;
    using namespace rkcc::alias;

    IRProgram prog;
    IRBuilder builder("main", SemanticType::makeInt());

    const SymbolId symA = 1;
    builder.setSymbols({IRSymbolInfo{symA, "a", SemanticType::makeInt(), 1, SourceRange{}}});
    builder.setCurrentScope(1);
    const IROperand dstA = IROperand::makeSymbol(symA, SemanticType::makeInt());
    builder.emitAssign(dstA, 10, SourceRange{});
    builder.emitReturn(dstA, SourceRange{});
    builder.emitAssign(dstA, 20, SourceRange{});
    builder.emitAssign(dstA, 30, SourceRange{});
    prog.functions.push_back(std::move(builder).build());

    DiagnosticEngine diag;
    CFGBuilder builderCfg(diag);
    const CFGBuildResult res = builderCfg.build(prog);

    CHECK(res.success());
    const ControlFlowGraph* cfg = res.mainGraph();
    CHECK(cfg != nullptr);
    CHECK(cfg->normalBlockCount() == 2);
    CHECK(cfg->blockCount() == 4);
    CHECK(cfg->reachableBlockCount() == 3);
    CHECK(cfg->unreachableBlockCount() == 1);

    const BasicBlockId b1 = cfg->findBlockForProgramPoint(0);
    const BasicBlockId b2 = cfg->findBlockForProgramPoint(2);
    CHECK(b1 != kInvalidBasicBlockId);
    CHECK(b2 != kInvalidBasicBlockId);
    CHECK(b1 != b2);
    CHECK(cfg->isReachable(b1));
    CHECK(!cfg->isReachable(b2));
    CHECK(cfg->predecessors(b2).empty());

    const BasicBlock* block1 = cfg->findBlock(b1);
    const BasicBlock* block2 = cfg->findBlock(b2);
    CHECK(block1 != nullptr && block1->instructionCount() == 2);
    CHECK(block2 != nullptr && block2->instructionCount() == 2);
    CHECK(cfg->successors(b1).size() == 1);
    CHECK(cfg->successors(b1).front() == cfg->exitBlockId());
}

void testBuildMultipleConsecutiveReturns() {
    ++gCasesRun;
    using namespace rkcc::alias;

    IRProgram prog;
    IRBuilder builder("main", SemanticType::makeInt());
    builder.setCurrentScope(1);
    builder.emitReturn(IROperand::makeConstant(1), SourceRange{});
    builder.emitReturn(IROperand::makeConstant(2), SourceRange{});
    prog.functions.push_back(std::move(builder).build());

    DiagnosticEngine diag;
    CFGBuilder cfgBuilder(diag);
    const CFGBuildResult res = cfgBuilder.build(prog);

    CHECK(res.success());
    const ControlFlowGraph* cfg = res.mainGraph();
    CHECK(cfg != nullptr);
    CHECK(cfg->normalBlockCount() == 2);
    CHECK(cfg->unreachableBlockCount() == 1);

    const BasicBlockId firstReturnBlock = cfg->findBlockForProgramPoint(0);
    const BasicBlockId secondReturnBlock = cfg->findBlockForProgramPoint(1);
    CHECK(cfg->isReachable(firstReturnBlock));
    CHECK(!cfg->isReachable(secondReturnBlock));
    CHECK(cfg->findBlock(secondReturnBlock)->successors.size() == 1);
    CHECK(cfg->findBlock(secondReturnBlock)->successors.front() == cfg->exitBlockId());
}

void testRejectFailedOrInvalidIr() {
    ++gCasesRun;
    using namespace rkcc::alias;

    {
        IRGenerationResult failedIr;
        failedIr.ok = false;
        DiagnosticEngine diag;
        CFGBuilder cfgBuilder(diag);
        const CFGBuildResult res = cfgBuilder.build(failedIr);
        CHECK(!res.success());
        CHECK(diag.hasErrors());
        CHECK(diag.diagnostics().back().code == "CFG-001");
        CHECK(diag.diagnostics().back().phase == CompilerPhase::CFG);
    }

    {
        IRProgram invalidProg;
        IRFunction badFn;
        badFn.name = ""; // invalid per IRValidator
        invalidProg.functions.push_back(std::move(badFn));

        DiagnosticEngine diag;
        CFGBuilder cfgBuilder(diag);
        const CFGBuildResult res = cfgBuilder.build(invalidProg);
        CHECK(!res.success());
        CHECK(diag.hasErrors());
        bool sawCfg002 = false;
        for (const Diagnostic& d : diag.diagnostics()) {
            if (d.code == "CFG-002" && d.phase == CompilerPhase::CFG) {
                sawCfg002 = true;
            }
        }
        CHECK(sawCfg002);
    }
}

} // namespace

int main() {
    testBuildStraightLineCfg();
    testBuildEmptyInstructionFunction();
    testBuildPostReturnUnreachableBlocks();
    testBuildMultipleConsecutiveReturns();
    testRejectFailedOrInvalidIr();

    if (gFailures != 0) {
        std::cerr << "cfg_builder_test FAILED (" << gFailures << " failures)\n";
        return 1;
    }
    std::cout << "cfg_builder_test PASSED (" << gCasesRun << " cases)\n";
    return 0;
}
