#include "ir/ir_builder.h"

#include <utility>

namespace rkcc::alias {

IRBuilder::IRBuilder(std::string functionName, SemanticType returnType) {
    function_.name = std::move(functionName);
    function_.returnType = returnType;
}

void IRBuilder::setSymbols(std::vector<IRSymbolInfo> symbols) {
    function_.symbols = std::move(symbols);
}

IROperand IRBuilder::createTemporary(SemanticType type, SourceRange range) {
    const TempId id = nextTempId_++;
    function_.temporaries.push_back(IRTempInfo{id, type, std::move(range)});
    return IROperand::makeTemporary(id, type);
}

void IRBuilder::recordScopeEnter(ScopeId scopeId, SourceRange range) {
    function_.scopeEvents.push_back(IRScopeEvent{
        IRScopeEventKind::ScopeEnter,
        scopeId,
        kInvalidSymbolId,
        function_.instructions.size(),
        std::move(range)
    });
}

void IRBuilder::recordScopeExit(ScopeId scopeId, SourceRange range) {
    function_.scopeEvents.push_back(IRScopeEvent{
        IRScopeEventKind::ScopeExit,
        scopeId,
        kInvalidSymbolId,
        function_.instructions.size(),
        std::move(range)
    });
}

void IRBuilder::recordVariableDeclared(SymbolId symbolId, ScopeId scopeId, SourceRange range) {
    function_.scopeEvents.push_back(IRScopeEvent{
        IRScopeEventKind::VariableDeclared,
        scopeId,
        symbolId,
        function_.instructions.size(),
        std::move(range)
    });
}

InstructionId IRBuilder::appendInstruction(IRInstructionPayload payload, SourceRange range) {
    const InstructionId id = nextInstructionId_++;
    function_.instructions.push_back(IRInstruction{
        id,
        currentScopeId_,
        std::move(range),
        std::move(payload)
    });
    return id;
}

InstructionId IRBuilder::emitAssign(IROperand destination, std::int32_t value, SourceRange range) {
    return appendInstruction(
        IRAssignPayload{std::move(destination), IRIntConstant{value}},
        std::move(range));
}

InstructionId IRBuilder::emitAddressOf(IROperand destination, IRSymbolRef object, SourceRange range) {
    return appendInstruction(
        IRAddressOfPayload{std::move(destination), std::move(object)},
        std::move(range));
}

InstructionId IRBuilder::emitCopy(IROperand destination, IROperand source, SourceRange range) {
    return appendInstruction(
        IRCopyPayload{std::move(destination), std::move(source)},
        std::move(range));
}

InstructionId IRBuilder::emitLoad(IROperand destination, IROperand pointer, SourceRange range) {
    return appendInstruction(
        IRLoadPayload{std::move(destination), std::move(pointer)},
        std::move(range));
}

InstructionId IRBuilder::emitStore(IROperand pointer, IROperand value, SourceRange range) {
    return appendInstruction(
        IRStorePayload{std::move(pointer), std::move(value)},
        std::move(range));
}

InstructionId IRBuilder::emitBinaryOp(IROperand destination,
                                      IRBinaryOperator op,
                                      IROperand lhs,
                                      IROperand rhs,
                                      SourceRange range) {
    return appendInstruction(
        IRBinaryOpPayload{std::move(destination), op, std::move(lhs), std::move(rhs)},
        std::move(range));
}

InstructionId IRBuilder::emitUnaryOp(IROperand destination,
                                     IRUnaryOperator op,
                                     IROperand operand,
                                     SourceRange range) {
    return appendInstruction(
        IRUnaryOpPayload{std::move(destination), op, std::move(operand)},
        std::move(range));
}

InstructionId IRBuilder::emitReturn(IROperand value, SourceRange range) {
    return appendInstruction(
        IRReturnPayload{std::move(value)},
        std::move(range));
}

IRFunction IRBuilder::build() && {
    return std::move(function_);
}

} // namespace rkcc::alias
