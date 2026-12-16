#include "tac/tac_formatter.h"

#include "diagnostics/diagnostic_engine.h"
#include "ir/ir_validator.h"

#include <algorithm>
#include <cstdint>
#include <utility>

namespace rkcc::alias {
namespace {

std::string formatSignedInt32(std::int32_t value) {
    if (value == 0) {
        return "0";
    }
    const bool negative = value < 0;
    // Unsigned negation avoids signed overflow UB when value == INT32_MIN.
    std::uint32_t mag = negative
        ? (0u - static_cast<std::uint32_t>(value))
        : static_cast<std::uint32_t>(value);

    std::string digits;
    digits.reserve(12);
    while (mag > 0) {
        digits.push_back(static_cast<char>('0' + (mag % 10u)));
        mag /= 10u;
    }
    if (negative) {
        digits.push_back('-');
    }
    std::reverse(digits.begin(), digits.end());
    return digits;
}

const char* binaryOperatorSymbol(IRBinaryOperator op, bool& valid) noexcept {
    valid = true;
    switch (op) {
        case IRBinaryOperator::Add:
            return "+";
        case IRBinaryOperator::Sub:
            return "-";
        case IRBinaryOperator::Mul:
            return "*";
        case IRBinaryOperator::Div:
            return "/";
        case IRBinaryOperator::Mod:
            return "%";
    }
    valid = false;
    return "";
}

const char* unaryOperatorSymbol(IRUnaryOperator op, bool& valid) noexcept {
    valid = true;
    switch (op) {
        case IRUnaryOperator::Plus:
            return "+";
        case IRUnaryOperator::Minus:
            return "-";
    }
    valid = false;
    return "";
}

} // namespace

TACFormatter::TACFormatter(DiagnosticEngine& diagnostics) noexcept
    : diagnostics_(diagnostics) {}

TACFormattingResult TACFormatter::format(const IRGenerationResult& irResult) const {
    if (!irResult.success()) {
        if (!diagnostics_.hasErrors()) {
            diagnostics_.reportError("TAC-001", CompilerPhase::IR,
                                     "cannot format TAC from failed IRGenerationResult",
                                     SourceRange{});
        }
        return TACFormattingResult{};
    }
    return format(*irResult.program);
}

TACFormattingResult TACFormatter::format(const IRProgram& program) const {
    IRValidator validator(diagnostics_);
    if (!validator.validate(program)) {
        return TACFormattingResult{};
    }

    TACFormattingResult result;
    for (const auto& fn : program.functions) {
        TACNamingTable naming;
        if (!TACNamingResolver::build(fn, diagnostics_, naming)) {
            return TACFormattingResult{};
        }

        for (std::size_t idx = 0; idx < fn.instructions.size(); ++idx) {
            const IRInstruction& inst = fn.instructions[idx];
            std::string lineText;
            if (!formatInstruction(inst, naming, lineText)) {
                return TACFormattingResult{};
            }
            const std::size_t outIdx = result.lines.size();
            result.lines.push_back(TACLine{
                inst.id,
                idx,
                inst.scopeId,
                fn.name,
                std::move(lineText),
                inst.range
            });
            result.instructionToLineIndex.emplace(inst.id, outIdx);
        }
    }

    result.ok = true;
    return result;
}

bool TACFormatter::formatSymbolId(SymbolId id,
                                  const TACNamingTable& naming,
                                  const SourceRange& range,
                                  std::string& outText) const {
    const std::string* name = naming.findSymbolName(id);
    if (name == nullptr) {
        diagnostics_.reportError("TAC-002", CompilerPhase::IR,
                                 "missing TAC display name for SymbolId", range);
        return false;
    }
    outText = *name;
    return true;
}

bool TACFormatter::formatOperand(const IROperand& op,
                                 const TACNamingTable& naming,
                                 std::string& outText) const {
    if (const auto* sym = op.asSymbol()) {
        return formatSymbolId(sym->id, naming, SourceRange{}, outText);
    }
    if (const auto* tmp = op.asTemporary()) {
        const std::string* name = naming.findTempName(tmp->id);
        if (name == nullptr) {
            diagnostics_.reportError("TAC-003", CompilerPhase::IR,
                                     "missing TAC display name for TempId", SourceRange{});
            return false;
        }
        outText = *name;
        return true;
    }
    if (const auto* c = op.asConstant()) {
        outText = formatSignedInt32(c->value);
        return true;
    }
    diagnostics_.reportError("TAC-005", CompilerPhase::IR,
                             "unsupported IR operand kind during TAC formatting",
                             SourceRange{});
    return false;
}

bool TACFormatter::formatInstruction(const IRInstruction& inst,
                                     const TACNamingTable& naming,
                                     std::string& outText) const {
    switch (inst.opcode()) {
        case IROpcode::Assign: {
            const auto* p = inst.asAssign();
            std::string dst;
            if (p == nullptr || !formatOperand(p->destination, naming, dst)) {
                return false;
            }
            outText = dst + " = " + formatSignedInt32(p->value.value);
            return true;
        }
        case IROpcode::AddressOf: {
            const auto* p = inst.asAddressOf();
            std::string dst;
            std::string obj;
            if (p == nullptr ||
                !formatOperand(p->destination, naming, dst) ||
                !formatSymbolId(p->object.id, naming, inst.range, obj)) {
                return false;
            }
            outText = dst + " = &" + obj;
            return true;
        }
        case IROpcode::Copy: {
            const auto* p = inst.asCopy();
            std::string dst;
            std::string src;
            if (p == nullptr ||
                !formatOperand(p->destination, naming, dst) ||
                !formatOperand(p->source, naming, src)) {
                return false;
            }
            outText = dst + " = " + src;
            return true;
        }
        case IROpcode::Load: {
            const auto* p = inst.asLoad();
            std::string dst;
            std::string ptr;
            if (p == nullptr ||
                !formatOperand(p->destination, naming, dst) ||
                !formatOperand(p->pointer, naming, ptr)) {
                return false;
            }
            outText = dst + " = *" + ptr;
            return true;
        }
        case IROpcode::Store: {
            const auto* p = inst.asStore();
            std::string ptr;
            std::string val;
            if (p == nullptr ||
                !formatOperand(p->pointer, naming, ptr) ||
                !formatOperand(p->value, naming, val)) {
                return false;
            }
            outText = "*" + ptr + " = " + val;
            return true;
        }
        case IROpcode::BinaryOp: {
            const auto* p = inst.asBinaryOp();
            bool opOk = false;
            const char* opSym = (p != nullptr) ? binaryOperatorSymbol(p->op, opOk) : "";
            if (!opOk) {
                diagnostics_.reportError("TAC-005", CompilerPhase::IR,
                                         "invalid binary operator during TAC formatting",
                                         inst.range);
                return false;
            }
            std::string dst;
            std::string lhs;
            std::string rhs;
            if (!formatOperand(p->destination, naming, dst) ||
                !formatOperand(p->lhs, naming, lhs) ||
                !formatOperand(p->rhs, naming, rhs)) {
                return false;
            }
            outText = dst + " = " + lhs + ' ' + opSym + ' ' + rhs;
            return true;
        }
        case IROpcode::UnaryOp: {
            const auto* p = inst.asUnaryOp();
            bool opOk = false;
            const char* opSym = (p != nullptr) ? unaryOperatorSymbol(p->op, opOk) : "";
            if (!opOk) {
                diagnostics_.reportError("TAC-005", CompilerPhase::IR,
                                         "invalid unary operator during TAC formatting",
                                         inst.range);
                return false;
            }
            std::string dst;
            std::string operand;
            if (!formatOperand(p->destination, naming, dst) ||
                !formatOperand(p->operand, naming, operand)) {
                return false;
            }
            if (p->op == IRUnaryOperator::Minus && p->operand.isConstant() &&
                p->operand.asConstant()->value < 0) {
                outText = dst + " = -(" + operand + ')';
            } else {
                outText = dst + " = " + opSym + operand;
            }
            return true;
        }
        case IROpcode::Return: {
            const auto* p = inst.asReturn();
            std::string val;
            if (p == nullptr || !formatOperand(p->value, naming, val)) {
                return false;
            }
            outText = "return " + val;
            return true;
        }
    }

    diagnostics_.reportError("TAC-004", CompilerPhase::IR,
                             "unsupported IR instruction opcode during TAC formatting",
                             inst.range);
    return false;
}

} // namespace rkcc::alias
