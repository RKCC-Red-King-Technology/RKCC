#include "ir/ir_builder.h"
#include "ir/ir_printer.h"

#include <iostream>
#include <string>
#include <utility>
#include <vector>

namespace {

int gFailures = 0;

void check(bool condition, const char* expr, int line) {
    if (!condition) {
        std::cerr << "FAIL line " << line << ": " << expr << '\n';
        ++gFailures;
    }
}

#define CHECK(cond) check((cond), #cond, __LINE__)

rkcc::alias::SourceRange span(std::size_t line) {
    return rkcc::alias::SourceRange{
        {"ir_model.cpp", 0, line, 1},
        {"ir_model.cpp", 0, line, 10}
    };
}

} // namespace

int main() {
    using namespace rkcc::alias;

    // IR-M001..M007: Operands & deterministic temporary allocation
    const IROperand c10 = IROperand::makeConstant(10);
    const IROperand symA = IROperand::makeSymbol(1, SemanticType::makeInt());
    const IROperand symP = IROperand::makeSymbol(2, SemanticType::makeIntPointer());
    CHECK(c10.isConstant() && c10.type().isInt() && c10.asConstant()->value == 10);
    CHECK(symA.isSymbol() && symA.type().isInt() && symA.asSymbol()->id == 1);
    CHECK(symP.isSymbol() && symP.type().isPointer() && symP.asSymbol()->id == 2);

    IRBuilder builder("main", SemanticType::makeInt());
    builder.setSymbols({
        IRSymbolInfo{1, "a", SemanticType::makeInt(), 1, span(2), true},
        IRSymbolInfo{2, "p", SemanticType::makeIntPointer(), 1, span(3), true}
    });
    builder.setCurrentScope(1);
    builder.recordScopeEnter(1, span(1));
    builder.recordVariableDeclared(1, 1, span(2));
    builder.recordVariableDeclared(2, 1, span(3));

    const IROperand t1 = builder.createTemporary(SemanticType::makeInt(), span(5));
    const IROperand t2 = builder.createTemporary(SemanticType::makeInt(), span(6));
    CHECK(t1.isTemporary() && t1.asTemporary()->id == 1 && t1.type().isInt());
    CHECK(t2.isTemporary() && t2.asTemporary()->id == 2);
    CHECK(t1 != symA); // TempId 1 distinct from SymbolId 1

    // IR-M008..M020: All 8 instruction opcodes, InstructionId uniqueness, scope events
    CHECK(builder.emitAssign(symA, 10, span(2)) == 1);
    CHECK(builder.emitAddressOf(symP, IRSymbolRef{1, SemanticType::makeInt()}, span(3)) == 2);
    CHECK(builder.emitCopy(symP, symP, span(4)) == 3);
    CHECK(builder.emitLoad(t1, symP, span(5)) == 4);
    CHECK(builder.emitStore(symP, IROperand::makeConstant(50), span(6)) == 5);
    CHECK(builder.emitUnaryOp(t2, IRUnaryOperator::Minus, t1, span(7)) == 6);
    const IROperand t3 = builder.createTemporary(SemanticType::makeInt(), span(8));
    CHECK(builder.emitBinaryOp(t3, IRBinaryOperator::Add, t1, t2, span(8)) == 7);
    CHECK(builder.emitReturn(t3, span(9)) == 8);
    builder.recordScopeExit(1, span(10));

    IRProgram program;
    program.functions.push_back(std::move(builder).build());
    const IRFunction* fn = program.mainFunction();
    CHECK(fn != nullptr && fn->name == "main" && fn->returnType.isInt());
    CHECK(fn->instructions.size() == 8);
    CHECK(fn->temporaries.size() == 3);
    CHECK(fn->scopeEvents.size() == 4);
    CHECK(fn->findSymbol(1)->name == "a");
    CHECK(fn->findTemporary(2)->id == 2);
    CHECK(fn->instructions[0].opcode() == IROpcode::Assign);
    CHECK(fn->instructions[1].opcode() == IROpcode::AddressOf);
    CHECK(fn->instructions[2].opcode() == IROpcode::Copy);
    CHECK(fn->instructions[3].opcode() == IROpcode::Load);
    CHECK(fn->instructions[4].opcode() == IROpcode::Store);
    CHECK(fn->instructions[5].opcode() == IROpcode::UnaryOp);
    CHECK(fn->instructions[6].opcode() == IROpcode::BinaryOp);
    CHECK(fn->instructions[7].opcode() == IROpcode::Return);

    // IR-M021..M022: Deterministic structural formatting & value ownership
    const std::string p1 = formatIrProgram(program);
    const std::string p2 = formatIrProgram(program);
    CHECK(p1 == p2);
    CHECK(p1.find("Opcode") == std::string::npos); // uses structured Instruction N: Opcode(...)
    CHECK(p1.find("AddressOf(SymbolId(2, int*), SymbolId(1, int))") != std::string::npos);

    if (gFailures != 0) {
        std::cerr << "ir_model_test: " << gFailures << " failure(s)\n";
        return 1;
    }
    std::cout << "ir_model_test: all checks passed (22 cases)\n";
    return 0;
}
