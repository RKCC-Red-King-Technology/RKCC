#include "ir/ir_program.h"

namespace rkcc::alias {

std::string toString(IRBinaryOperator op) {
    switch (op) {
        case IRBinaryOperator::Add:
            return "Add";
        case IRBinaryOperator::Sub:
            return "Sub";
        case IRBinaryOperator::Mul:
            return "Mul";
        case IRBinaryOperator::Div:
            return "Div";
        case IRBinaryOperator::Mod:
            return "Mod";
    }
    return "Unknown";
}

std::string toString(IRUnaryOperator op) {
    switch (op) {
        case IRUnaryOperator::Plus:
            return "Plus";
        case IRUnaryOperator::Minus:
            return "Minus";
    }
    return "Unknown";
}

std::string toString(IRScopeEventKind kind) {
    switch (kind) {
        case IRScopeEventKind::ScopeEnter:
            return "ScopeEnter";
        case IRScopeEventKind::ScopeExit:
            return "ScopeExit";
        case IRScopeEventKind::VariableDeclared:
            return "VariableDeclared";
    }
    return "Unknown";
}

std::string toString(IROperandKind kind) {
    switch (kind) {
        case IROperandKind::Symbol:
            return "Symbol";
        case IROperandKind::Temporary:
            return "Temporary";
        case IROperandKind::IntegerConstant:
            return "IntegerConstant";
    }
    return "Unknown";
}

std::string toString(IROpcode opcode) {
    switch (opcode) {
        case IROpcode::Assign:
            return "Assign";
        case IROpcode::AddressOf:
            return "AddressOf";
        case IROpcode::Copy:
            return "Copy";
        case IROpcode::Load:
            return "Load";
        case IROpcode::Store:
            return "Store";
        case IROpcode::BinaryOp:
            return "BinaryOp";
        case IROpcode::UnaryOp:
            return "UnaryOp";
        case IROpcode::Return:
            return "Return";
    }
    return "Unknown";
}

const IRSymbolInfo* IRFunction::findSymbol(SymbolId id) const noexcept {
    if (id == kInvalidSymbolId || id > symbols.size()) {
        return nullptr;
    }
    const IRSymbolInfo& candidate = symbols[id - 1];
    if (candidate.id == id) {
        return &candidate;
    }
    for (const auto& sym : symbols) {
        if (sym.id == id) {
            return &sym;
        }
    }
    return nullptr;
}

const IRTempInfo* IRFunction::findTemporary(TempId id) const noexcept {
    if (id == kInvalidTempId || id > temporaries.size()) {
        return nullptr;
    }
    const IRTempInfo& candidate = temporaries[id - 1];
    if (candidate.id == id) {
        return &candidate;
    }
    for (const auto& tmp : temporaries) {
        if (tmp.id == id) {
            return &tmp;
        }
    }
    return nullptr;
}

const IRFunction* IRProgram::mainFunction() const noexcept {
    if (functions.empty()) {
        return nullptr;
    }
    return &functions[0];
}

} // namespace rkcc::alias
