#include "diagnostics/diagnostic_engine.h"
#include "ir/ir_builder.h"
#include "ir/ir_validator.h"

#include <iostream>
#include <utility>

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

rkcc::alias::SourceRange span(std::size_t line) {
    return rkcc::alias::SourceRange{
        {"val.cpp", 0, line, 1},
        {"val.cpp", 0, line, 8}
    };
}

rkcc::alias::IRProgram makeBaselineValidProgram() {
    using namespace rkcc::alias;
    IRBuilder b("main", SemanticType::makeInt());
    b.setSymbols({
        IRSymbolInfo{1, "a", SemanticType::makeInt(), 1, span(1), true},
        IRSymbolInfo{2, "p", SemanticType::makeIntPointer(), 1, span(2), true}
    });
    b.setCurrentScope(1);
    b.recordScopeEnter(1, span(1));
    b.recordVariableDeclared(1, 1, span(1));
    b.recordVariableDeclared(2, 1, span(2));
    b.emitAssign(IROperand::makeSymbol(1, SemanticType::makeInt()), 10, span(1));
    b.emitAddressOf(
        IROperand::makeSymbol(2, SemanticType::makeIntPointer()),
        IRSymbolRef{1, SemanticType::makeInt()},
        span(2));
    const IROperand t1 = b.createTemporary(SemanticType::makeInt(), span(3));
    b.emitLoad(t1, IROperand::makeSymbol(2, SemanticType::makeIntPointer()), span(3));
    b.emitReturn(t1, span(4));
    b.recordScopeExit(1, span(5));
    IRProgram p;
    p.functions.push_back(std::move(b).build());
    return p;
}

bool expectInvalid(const rkcc::alias::IRProgram& prog) {
    rkcc::alias::DiagnosticEngine diag;
    rkcc::alias::IRValidator val(diag);
    const bool ok = val.validate(prog);
    return !ok && diag.hasErrors();
}

} // namespace

int main() {
    using namespace rkcc::alias;

    // IR-V001, V021: Valid IR (including reading an uninitialized source variable)
    {
        ++gCasesRun;
        DiagnosticEngine diag;
        IRValidator val(diag);
        const IRProgram valid = makeBaselineValidProgram();
        CHECK(val.validate(valid));
        CHECK(!diag.hasErrors());

        ++gCasesRun;
        IRBuilder b("main", SemanticType::makeInt());
        b.setSymbols({IRSymbolInfo{1, "uninit", SemanticType::makeInt(), 1, span(1), false}});
        b.setCurrentScope(1);
        b.recordScopeEnter(1, span(1));
        b.emitReturn(IROperand::makeSymbol(1, SemanticType::makeInt()), span(2));
        b.recordScopeExit(1, span(3));
        IRProgram uninitRead;
        uninitRead.functions.push_back(std::move(b).build());
        CHECK(val.validate(uninitRead));
    }

    // IR-V002..V005: Invalid SymbolId, TempId, duplicate InstructionId, invalid operand kind
    {
        ++gCasesRun; // Unknown SymbolId
        IRProgram p = makeBaselineValidProgram();
        p.functions[0].instructions[0] = IRInstruction{
            1, 1, span(1),
            IRAssignPayload{IROperand::makeSymbol(99, SemanticType::makeInt()), IRIntConstant{5}}};
        CHECK(expectInvalid(p));

        ++gCasesRun; // Invalid TempId
        p = makeBaselineValidProgram();
        p.functions[0].instructions[3] = IRInstruction{
            4, 1, span(4),
            IRReturnPayload{IROperand::makeTemporary(99, SemanticType::makeInt())}};
        CHECK(expectInvalid(p));

        ++gCasesRun; // Duplicate InstructionId
        p = makeBaselineValidProgram();
        p.functions[0].instructions[1].id = 1;
        CHECK(expectInvalid(p));

        ++gCasesRun; // Assign to constant destination
        p = makeBaselineValidProgram();
        p.functions[0].instructions[0] = IRInstruction{
            1, 1, span(1),
            IRAssignPayload{IROperand::makeConstant(1), IRIntConstant{5}}};
        CHECK(expectInvalid(p));
    }

    // IR-V006..V016: Type mismatches on Assign, Copy, AddressOf, Load, Store, BinaryOp, UnaryOp, Return
    {
        ++gCasesRun; // Assign int constant to pointer
        IRProgram p = makeBaselineValidProgram();
        p.functions[0].instructions[0] = IRInstruction{
            1, 1, span(1),
            IRAssignPayload{IROperand::makeSymbol(2, SemanticType::makeIntPointer()), IRIntConstant{5}}};
        CHECK(expectInvalid(p));

        ++gCasesRun; // Copy int to pointer
        p = makeBaselineValidProgram();
        p.functions[0].instructions.push_back(IRInstruction{
            5, 1, span(4),
            IRCopyPayload{
                IROperand::makeSymbol(2, SemanticType::makeIntPointer()),
                IROperand::makeSymbol(1, SemanticType::makeInt())}});
        CHECK(expectInvalid(p));

        ++gCasesRun; // AddressOf targeting pointer instead of int
        p = makeBaselineValidProgram();
        p.functions[0].instructions[1] = IRInstruction{
            2, 1, span(2),
            IRAddressOfPayload{
                IROperand::makeSymbol(2, SemanticType::makeIntPointer()),
                IRSymbolRef{2, SemanticType::makeIntPointer()}}};
        CHECK(expectInvalid(p));

        ++gCasesRun; // AddressOf destination is int instead of int*
        p = makeBaselineValidProgram();
        p.functions[0].instructions[1] = IRInstruction{
            2, 1, span(2),
            IRAddressOfPayload{
                IROperand::makeSymbol(1, SemanticType::makeInt()),
                IRSymbolRef{1, SemanticType::makeInt()}}};
        CHECK(expectInvalid(p));

        ++gCasesRun; // Load from int instead of int*
        p = makeBaselineValidProgram();
        p.functions[0].instructions[2] = IRInstruction{
            3, 1, span(3),
            IRLoadPayload{
                IROperand::makeTemporary(1, SemanticType::makeInt()),
                IROperand::makeSymbol(1, SemanticType::makeInt())}};
        CHECK(expectInvalid(p));

        ++gCasesRun; // Store through int instead of int*
        p = makeBaselineValidProgram();
        p.functions[0].instructions.push_back(IRInstruction{
            5, 1, span(4),
            IRStorePayload{
                IROperand::makeSymbol(1, SemanticType::makeInt()),
                IROperand::makeConstant(7)}});
        CHECK(expectInvalid(p));

        ++gCasesRun; // BinaryOp with pointer operand
        p = makeBaselineValidProgram();
        p.functions[0].temporaries.push_back(IRTempInfo{2, SemanticType::makeInt(), span(4)});
        p.functions[0].instructions.push_back(IRInstruction{
            5, 1, span(4),
            IRBinaryOpPayload{
                IROperand::makeTemporary(2, SemanticType::makeInt()),
                IRBinaryOperator::Add,
                IROperand::makeSymbol(2, SemanticType::makeIntPointer()),
                IROperand::makeConstant(1)}});
        CHECK(expectInvalid(p));

        ++gCasesRun; // Return pointer instead of int
        p = makeBaselineValidProgram();
        p.functions[0].instructions[3] = IRInstruction{
            4, 1, span(4),
            IRReturnPayload{IROperand::makeSymbol(2, SemanticType::makeIntPointer())}};
        CHECK(expectInvalid(p));
    }

    // IR-V017..V022: Undefined temp use, temp redefinition, missing symbol metadata, bad scope events
    {
        ++gCasesRun; // Temp used before definition
        IRProgram p = makeBaselineValidProgram();
        p.functions[0].instructions.insert(
            p.functions[0].instructions.begin() + 2,
            IRInstruction{
                99, 1, span(2),
                IRReturnPayload{IROperand::makeTemporary(1, SemanticType::makeInt())}});
        CHECK(expectInvalid(p));

        ++gCasesRun; // Temp redefined twice
        p = makeBaselineValidProgram();
        p.functions[0].instructions.push_back(IRInstruction{
            5, 1, span(4),
            IRLoadPayload{
                IROperand::makeTemporary(1, SemanticType::makeInt()),
                IROperand::makeSymbol(2, SemanticType::makeIntPointer())}});
        CHECK(expectInvalid(p));

        ++gCasesRun; // Missing symbol metadata
        p = makeBaselineValidProgram();
        p.functions[0].symbols.pop_back();
        CHECK(expectInvalid(p));

        ++gCasesRun; // Mismatched scope exit
        p = makeBaselineValidProgram();
        p.functions[0].scopeEvents.pop_back();
        CHECK(expectInvalid(p));
    }

    if (gFailures != 0) {
        std::cerr << "ir_validator_test: " << gFailures << " failure(s)\n";
        return 1;
    }
    std::cout << "ir_validator_test: all checks passed (" << gCasesRun << " cases)\n";
    return 0;
}
