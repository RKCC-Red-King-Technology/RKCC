#include "andersen/constraint.h"
#include "andersen/constraint_builder.h"
#include "cfg/cfg_builder.h"
#include "diagnostics/diagnostic_engine.h"
#include "ir/ir_builder.h"
#include "memory/memory_model_builder.h"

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

void testConstraintExtractionReachabilityAndScalarIgnore() {
    ++gCasesRun;
    using namespace rkcc::alias;

    IRBuilder ir("main", SemanticType::makeInt());
    ir.setSymbols({
        IRSymbolInfo{1, "a", SemanticType::makeInt(), 1, SourceRange{}, true},
        IRSymbolInfo{2, "b", SemanticType::makeInt(), 1, SourceRange{}, true},
        IRSymbolInfo{3, "p", SemanticType::makeIntPointer(), 1, SourceRange{}, true},
        IRSymbolInfo{4, "q", SemanticType::makeIntPointer(), 1, SourceRange{}, false},
        IRSymbolInfo{5, "r", SemanticType::makeIntPointer(), 1, SourceRange{}, true},
    });
    ir.setCurrentScope(1);
    ir.recordScopeEnter(1, SourceRange{});
    ir.recordVariableDeclared(1, 1, SourceRange{});
    ir.emitAssign(IROperand::makeSymbol(1, SemanticType::makeInt()), 10, SourceRange{});
    ir.recordVariableDeclared(2, 1, SourceRange{});
    ir.emitAssign(IROperand::makeSymbol(2, SemanticType::makeInt()), 20, SourceRange{});
    ir.recordVariableDeclared(3, 1, SourceRange{});
    ir.emitAddressOf(IROperand::makeSymbol(3, SemanticType::makeIntPointer()),
                     IRSymbolRef{1, SemanticType::makeInt()},
                     SourceRange{});
    ir.recordVariableDeclared(4, 1, SourceRange{}); // uninitialized r? wait symbol 4 = q (no init)
    ir.recordVariableDeclared(5, 1, SourceRange{});
    ir.emitCopy(IROperand::makeSymbol(5, SemanticType::makeIntPointer()),
                IROperand::makeSymbol(3, SemanticType::makeIntPointer()),
                SourceRange{});
    // Scalar store and load must not generate constraints
    const IROperand t1 = ir.createTemporary(SemanticType::makeInt(), SourceRange{});
    ir.emitStore(IROperand::makeSymbol(3, SemanticType::makeIntPointer()),
                 IROperand::makeConstant(50),
                 SourceRange{});
    ir.emitLoad(t1, IROperand::makeSymbol(5, SemanticType::makeIntPointer()), SourceRange{});
    ir.emitReturn(IROperand::makeConstant(0), SourceRange{});
    // Unreachable post-return AddressOf must NOT produce a constraint
    ir.emitAddressOf(IROperand::makeSymbol(3, SemanticType::makeIntPointer()),
                     IRSymbolRef{2, SemanticType::makeInt()},
                     SourceRange{});
    ir.recordScopeExit(1, SourceRange{});

    IRProgram prog;
    prog.functions.push_back(std::move(ir).build());

    DiagnosticEngine diag;
    CFGBuilder cfgBuilder(diag);
    const CFGBuildResult cfgRes = cfgBuilder.build(prog);
    CHECK(cfgRes.success());

    AbstractMemoryModel mem;
    MemoryModelBuilder memBuilder(diag);
    CHECK(memBuilder.buildForFunction(prog.functions.front(), mem));

    ExtractedConstraints extracted;
    ConstraintBuilder cBuilder(diag);
    CHECK(cBuilder.buildForFunction(prog.functions.front(), *cfgRes.mainGraph(), mem, extracted));
    CHECK(!diag.hasErrors());
    // All 3 declared pointer symbols (p, q, r) registered even though q has no constraints
    CHECK(extracted.pointerNodes.size() == 3);
    CHECK(extracted.addressOfCount == 1);
    CHECK(extracted.copyCount == 1);
    CHECK(extracted.constraints.size() == 2);

    const InclusionConstraint& c0 = extracted.constraints[0];
    CHECK(c0.kind == ConstraintKind::AddressOf);
    CHECK(c0.destination == PointerId::fromSymbol(3));
    CHECK(c0.targetLocation == mem.findLocationBySymbol(1));

    const InclusionConstraint& c1 = extracted.constraints[1];
    CHECK(c1.kind == ConstraintKind::Copy);
    CHECK(c1.sourcePointer == PointerId::fromSymbol(3));
    CHECK(c1.destination == PointerId::fromSymbol(5));
}

void testInvalidTargetsAndUnsupportedOperations() {
    ++gCasesRun;
    using namespace rkcc::alias;

    // AddressOf targeting nonexistent SymbolId fails cleanly with AND-003
    IRBuilder ir("main", SemanticType::makeInt());
    ir.setSymbols({IRSymbolInfo{3, "p", SemanticType::makeIntPointer(), 1, SourceRange{}, true}});
    ir.setCurrentScope(1);
    ir.emitAddressOf(IROperand::makeSymbol(3, SemanticType::makeIntPointer()),
                     IRSymbolRef{99, SemanticType::makeInt()},
                     SourceRange{});
    ir.emitReturn(IROperand::makeConstant(0), SourceRange{});

    IRFunction fn = std::move(ir).build();
    ControlFlowGraph cfg("main");
    const BasicBlockId bE = cfg.addBlock(BasicBlockKind::Entry);
    const BasicBlockId bN = cfg.addBlock(BasicBlockKind::Normal);
    const BasicBlockId bX = cfg.addBlock(BasicBlockKind::Exit);
    BasicBlock* norm = cfg.findBlock(bN);
    norm->instructionIds = {fn.instructions[0].id, fn.instructions[1].id};
    norm->programPoints = {0, 1};
    norm->reachable = true;
    cfg.findBlock(bE)->reachable = true;
    cfg.findBlock(bX)->reachable = true;
    cfg.addEdge(bE, bN, CFGEdgeKind::EntryTransfer);
    cfg.addEdge(bN, bX, CFGEdgeKind::ReturnToExit);
    cfg.mapInstruction(fn.instructions[0].id, 0, bN);
    cfg.mapInstruction(fn.instructions[1].id, 1, bN);

    DiagnosticEngine diag;
    AbstractMemoryModel mem;
    MemoryModelBuilder memBuilder(diag);
    CHECK(memBuilder.buildForFunction(fn, mem));

    ExtractedConstraints extracted;
    ConstraintBuilder builder(diag);
    CHECK(!builder.buildForFunction(fn, cfg, mem, extracted));
    CHECK(diag.hasErrors());
    CHECK(diag.diagnostics().back().code == "AND-003");
}

} // namespace

int main() {
    testConstraintExtractionReachabilityAndScalarIgnore();
    testInvalidTargetsAndUnsupportedOperations();

    if (gFailures != 0) {
        std::cerr << "andersen_constraint_test FAILED (" << gFailures << " failures)\n";
        return 1;
    }
    std::cout << "andersen_constraint_test PASSED (" << gCasesRun << " cases)\n";
    return 0;
}
