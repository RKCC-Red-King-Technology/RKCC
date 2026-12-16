#pragma once

#include "ir/ir_program.h"

#include <cstdint>
#include <string>

namespace rkcc::alias {

/**
 * @brief Constructs typed IR instructions, TempIds, InstructionIds, and scope events
 *        for a single IRFunction in deterministic insertion order.
 */
class IRBuilder {
public:
    IRBuilder(std::string functionName, SemanticType returnType);

    void setSymbols(std::vector<IRSymbolInfo> symbols);
    void setCurrentScope(ScopeId scopeId) noexcept { currentScopeId_ = scopeId; }
    ScopeId currentScope() const noexcept { return currentScopeId_; }

    IROperand createTemporary(SemanticType type, SourceRange range);

    void recordScopeEnter(ScopeId scopeId, SourceRange range);
    void recordScopeExit(ScopeId scopeId, SourceRange range);
    void recordVariableDeclared(SymbolId symbolId, ScopeId scopeId, SourceRange range);

    InstructionId emitAssign(IROperand destination, std::int32_t value, SourceRange range);
    InstructionId emitAddressOf(IROperand destination, IRSymbolRef object, SourceRange range);
    InstructionId emitCopy(IROperand destination, IROperand source, SourceRange range);
    InstructionId emitLoad(IROperand destination, IROperand pointer, SourceRange range);
    InstructionId emitStore(IROperand pointer, IROperand value, SourceRange range);
    InstructionId emitBinaryOp(IROperand destination,
                               IRBinaryOperator op,
                               IROperand lhs,
                               IROperand rhs,
                               SourceRange range);
    InstructionId emitUnaryOp(IROperand destination,
                              IRUnaryOperator op,
                              IROperand operand,
                              SourceRange range);
    InstructionId emitReturn(IROperand value, SourceRange range);

    IRFunction build() &&;

private:
    InstructionId appendInstruction(IRInstructionPayload payload, SourceRange range);

    IRFunction function_;
    ScopeId currentScopeId_ = kInvalidScopeId;
    TempId nextTempId_ = 1;
    InstructionId nextInstructionId_ = 1;
};

} // namespace rkcc::alias
