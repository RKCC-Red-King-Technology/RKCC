#pragma once

#include "ir/ir_types.h"

#include <cstdint>
#include <string>
#include <variant>

namespace rkcc::alias {

enum class IROperandKind {
    Symbol,
    Temporary,
    IntegerConstant
};

struct IRSymbolRef {
    SymbolId id = kInvalidSymbolId;
    SemanticType type = SemanticType::makeError();

    bool operator==(const IRSymbolRef& other) const noexcept {
        return id == other.id && type == other.type;
    }
    bool operator!=(const IRSymbolRef& other) const noexcept { return !(*this == other); }
};

struct IRTempRef {
    TempId id = kInvalidTempId;
    SemanticType type = SemanticType::makeError();

    bool operator==(const IRTempRef& other) const noexcept {
        return id == other.id && type == other.type;
    }
    bool operator!=(const IRTempRef& other) const noexcept { return !(*this == other); }
};

struct IRIntConstant {
    std::int32_t value = 0;

    bool operator==(const IRIntConstant& other) const noexcept { return value == other.value; }
    bool operator!=(const IRIntConstant& other) const noexcept { return !(*this == other); }
};

/**
 * @brief Typed IR operand backed by std::variant to prevent kind confusion.
 */
class IROperand {
public:
    using VariantType = std::variant<IRSymbolRef, IRTempRef, IRIntConstant>;

    IROperand() : data_(IRIntConstant{0}) {}
    explicit IROperand(IRSymbolRef sym) : data_(std::move(sym)) {}
    explicit IROperand(IRTempRef temp) : data_(std::move(temp)) {}
    explicit IROperand(IRIntConstant constant) : data_(constant) {}

    static IROperand makeSymbol(SymbolId id, SemanticType type) {
        return IROperand(IRSymbolRef{id, type});
    }

    static IROperand makeTemporary(TempId id, SemanticType type) {
        return IROperand(IRTempRef{id, type});
    }

    static IROperand makeConstant(std::int32_t value) {
        return IROperand(IRIntConstant{value});
    }

    IROperandKind kind() const noexcept {
        if (std::holds_alternative<IRSymbolRef>(data_)) {
            return IROperandKind::Symbol;
        }
        if (std::holds_alternative<IRTempRef>(data_)) {
            return IROperandKind::Temporary;
        }
        return IROperandKind::IntegerConstant;
    }

    bool isSymbol() const noexcept { return kind() == IROperandKind::Symbol; }
    bool isTemporary() const noexcept { return kind() == IROperandKind::Temporary; }
    bool isConstant() const noexcept { return kind() == IROperandKind::IntegerConstant; }
    bool isAddressableStorage() const noexcept { return isSymbol() || isTemporary(); }

    SemanticType type() const noexcept {
        if (const auto* s = std::get_if<IRSymbolRef>(&data_)) {
            return s->type;
        }
        if (const auto* t = std::get_if<IRTempRef>(&data_)) {
            return t->type;
        }
        return SemanticType::makeInt();
    }

    bool isValid() const noexcept {
        if (const auto* s = std::get_if<IRSymbolRef>(&data_)) {
            return s->id != kInvalidSymbolId && s->type.isValid();
        }
        if (const auto* t = std::get_if<IRTempRef>(&data_)) {
            return t->id != kInvalidTempId && t->type.isValid();
        }
        return true;
    }

    const IRSymbolRef* asSymbol() const noexcept { return std::get_if<IRSymbolRef>(&data_); }
    const IRTempRef* asTemporary() const noexcept { return std::get_if<IRTempRef>(&data_); }
    const IRIntConstant* asConstant() const noexcept { return std::get_if<IRIntConstant>(&data_); }

    bool operator==(const IROperand& other) const noexcept { return data_ == other.data_; }
    bool operator!=(const IROperand& other) const noexcept { return !(*this == other); }

private:
    VariantType data_;
};

std::string toString(IROperandKind kind);

} // namespace rkcc::alias
