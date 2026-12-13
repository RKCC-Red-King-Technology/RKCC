#pragma once

#include "ir/ir_operand.h"

#include <string>
#include <variant>

namespace rkcc::alias {

enum class IROpcode {
    Assign,
    AddressOf,
    Copy,
    Load,
    Store,
    BinaryOp,
    UnaryOp,
    Return
};

struct IRAssignPayload {
    IROperand destination;
    IRIntConstant value;
};

struct IRAddressOfPayload {
    IROperand destination;
    IRSymbolRef object;
};

struct IRCopyPayload {
    IROperand destination;
    IROperand source;
};

struct IRLoadPayload {
    IROperand destination;
    IROperand pointer;
};

struct IRStorePayload {
    IROperand pointer;
    IROperand value;
};

struct IRBinaryOpPayload {
    IROperand destination;
    IRBinaryOperator op = IRBinaryOperator::Add;
    IROperand lhs;
    IROperand rhs;
};

struct IRUnaryOpPayload {
    IROperand destination;
    IRUnaryOperator op = IRUnaryOperator::Plus;
    IROperand operand;
};

struct IRReturnPayload {
    IROperand value;
};

using IRInstructionPayload = std::variant<
    IRAssignPayload,
    IRAddressOfPayload,
    IRCopyPayload,
    IRLoadPayload,
    IRStorePayload,
    IRBinaryOpPayload,
    IRUnaryOpPayload,
    IRReturnPayload>;

/**
 * @brief Typed structured IR instruction with stable InstructionId and source span.
 */
struct IRInstruction {
    InstructionId id = kInvalidInstructionId;
    ScopeId scopeId = kInvalidScopeId;
    SourceRange range;
    IRInstructionPayload payload;

    IROpcode opcode() const noexcept {
        if (std::holds_alternative<IRAssignPayload>(payload)) {
            return IROpcode::Assign;
        }
        if (std::holds_alternative<IRAddressOfPayload>(payload)) {
            return IROpcode::AddressOf;
        }
        if (std::holds_alternative<IRCopyPayload>(payload)) {
            return IROpcode::Copy;
        }
        if (std::holds_alternative<IRLoadPayload>(payload)) {
            return IROpcode::Load;
        }
        if (std::holds_alternative<IRStorePayload>(payload)) {
            return IROpcode::Store;
        }
        if (std::holds_alternative<IRBinaryOpPayload>(payload)) {
            return IROpcode::BinaryOp;
        }
        if (std::holds_alternative<IRUnaryOpPayload>(payload)) {
            return IROpcode::UnaryOp;
        }
        return IROpcode::Return;
    }

    const IRAssignPayload* asAssign() const noexcept { return std::get_if<IRAssignPayload>(&payload); }
    const IRAddressOfPayload* asAddressOf() const noexcept { return std::get_if<IRAddressOfPayload>(&payload); }
    const IRCopyPayload* asCopy() const noexcept { return std::get_if<IRCopyPayload>(&payload); }
    const IRLoadPayload* asLoad() const noexcept { return std::get_if<IRLoadPayload>(&payload); }
    const IRStorePayload* asStore() const noexcept { return std::get_if<IRStorePayload>(&payload); }
    const IRBinaryOpPayload* asBinaryOp() const noexcept { return std::get_if<IRBinaryOpPayload>(&payload); }
    const IRUnaryOpPayload* asUnaryOp() const noexcept { return std::get_if<IRUnaryOpPayload>(&payload); }
    const IRReturnPayload* asReturn() const noexcept { return std::get_if<IRReturnPayload>(&payload); }
};

std::string toString(IROpcode opcode);

} // namespace rkcc::alias
