#include "ir/ir_validator.h"

#include "diagnostics/diagnostic_engine.h"

#include <unordered_set>
#include <vector>

namespace rkcc::alias {

IRValidator::IRValidator(DiagnosticEngine& diagnostics) noexcept
    : diagnostics_(diagnostics) {}

void IRValidator::reportIrError(const std::string& code,
                                const std::string& message,
                                const SourceRange& range) {
    diagnostics_.reportError(code, CompilerPhase::IR, message, range);
}

bool IRValidator::validate(const IRProgram& program) {
    if (program.functions.empty()) {
        reportIrError("IR-008", "IRProgram contains no functions", SourceRange{});
        return false;
    }

    bool allValid = true;
    for (const auto& fn : program.functions) {
        if (!validateFunction(fn)) {
            allValid = false;
        }
    }
    return allValid;
}

bool IRValidator::validateFunction(const IRFunction& fn) {
    bool valid = true;

    if (fn.name.empty()) {
        reportIrError("IR-008", "IRFunction has empty name", SourceRange{});
        valid = false;
    }
    if (!fn.returnType.isInt()) {
        reportIrError("IR-006", "IRFunction return type must be 'int' in Tier 1", SourceRange{});
        valid = false;
    }

    std::unordered_set<SymbolId> seenSymbols;
    for (const auto& sym : fn.symbols) {
        if (sym.id == kInvalidSymbolId || !seenSymbols.insert(sym.id).second) {
            reportIrError("IR-005", "invalid or duplicate SymbolId in IRFunction metadata",
                          sym.declarationRange);
            valid = false;
        }
        if (sym.name.empty() || !sym.type.isValid() || sym.scopeId == kInvalidScopeId) {
            reportIrError("IR-009", "incomplete IRSymbolInfo metadata", sym.declarationRange);
            valid = false;
        }
    }

    std::unordered_set<TempId> seenTemps;
    TempId maxTempId = 0;
    for (const auto& tmp : fn.temporaries) {
        if (tmp.id == kInvalidTempId || !seenTemps.insert(tmp.id).second) {
            reportIrError("IR-007", "invalid or duplicate TempId in IRFunction metadata", tmp.range);
            valid = false;
        }
        if (!tmp.type.isValid()) {
            reportIrError("IR-006", "IRTempInfo has invalid semantic type", tmp.range);
            valid = false;
        }
        if (tmp.id > maxTempId) {
            maxTempId = tmp.id;
        }
    }

    std::unordered_set<InstructionId> seenInstIds;
    std::vector<bool> definedTemps(static_cast<std::size_t>(maxTempId) + 1, false);

    for (const auto& inst : fn.instructions) {
        if (inst.id == kInvalidInstructionId || !seenInstIds.insert(inst.id).second) {
            reportIrError("IR-008", "invalid or duplicate InstructionId", inst.range);
            valid = false;
        }
        if (inst.scopeId == kInvalidScopeId) {
            reportIrError("IR-009", "instruction has invalid ScopeId", inst.range);
            valid = false;
        }
        if (!validateInstruction(fn, inst, definedTemps)) {
            valid = false;
        }
    }

    std::vector<ScopeId> scopeBalance;
    ProgramPoint prevIndex = 0;
    for (const auto& ev : fn.scopeEvents) {
        if (ev.instructionIndex > fn.instructions.size() || ev.instructionIndex < prevIndex) {
            reportIrError("IR-009", "scope event program point out of order or out of bounds", ev.range);
            valid = false;
        }
        prevIndex = ev.instructionIndex;

        if (ev.scopeId == kInvalidScopeId) {
            reportIrError("IR-009", "scope event has invalid ScopeId", ev.range);
            valid = false;
        }

        switch (ev.kind) {
            case IRScopeEventKind::ScopeEnter:
                scopeBalance.push_back(ev.scopeId);
                break;
            case IRScopeEventKind::ScopeExit:
                if (scopeBalance.empty() || scopeBalance.back() != ev.scopeId) {
                    reportIrError("IR-009", "mismatched ScopeExit event", ev.range);
                    valid = false;
                } else {
                    scopeBalance.pop_back();
                }
                break;
            case IRScopeEventKind::VariableDeclared:
                if (fn.findSymbol(ev.symbolId) == nullptr) {
                    reportIrError("IR-009", "VariableDeclared event references missing SymbolId",
                                  ev.range);
                    valid = false;
                }
                break;
        }
    }
    if (!scopeBalance.empty()) {
        reportIrError("IR-009", "unclosed ScopeEnter event in IRFunction", SourceRange{});
        valid = false;
    }

    return valid;
}

bool IRValidator::checkReadableOperand(const IRFunction& fn,
                                       const IROperand& op,
                                       SemanticType expectedType,
                                       const std::vector<bool>& definedTemps,
                                       const SourceRange& range) {
    if (!op.isValid()) {
        reportIrError("IR-005", "invalid IR source operand", range);
        return false;
    }

    if (const auto* symRef = op.asSymbol()) {
        const IRSymbolInfo* sym = fn.findSymbol(symRef->id);
        if (sym == nullptr) {
            reportIrError("IR-005", "operand references unknown SymbolId", range);
            return false;
        }
        if (sym->type != symRef->type) {
            reportIrError("IR-006", "symbol operand type disagrees with symbol metadata", range);
            return false;
        }
    } else if (const auto* tmpRef = op.asTemporary()) {
        const IRTempInfo* tmp = fn.findTemporary(tmpRef->id);
        if (tmp == nullptr) {
            reportIrError("IR-007", "operand references unknown TempId", range);
            return false;
        }
        if (tmp->type != tmpRef->type) {
            reportIrError("IR-006", "temporary operand type disagrees with temporary metadata", range);
            return false;
        }
        if (tmpRef->id >= definedTemps.size() || !definedTemps[tmpRef->id]) {
            reportIrError("IR-007", "temporary operand used before definition", range);
            return false;
        }
    }

    if (expectedType.isValid() && op.type() != expectedType) {
        reportIrError("IR-006", "incompatible IR source operand type", range);
        return false;
    }
    return true;
}

bool IRValidator::checkDestinationOperand(const IRFunction& fn,
                                          const IROperand& op,
                                          SemanticType expectedType,
                                          std::vector<bool>& definedTemps,
                                          const SourceRange& range) {
    if (!op.isValid() || !op.isAddressableStorage()) {
        reportIrError("IR-005", "destination operand must be a Symbol or Temporary", range);
        return false;
    }

    if (const auto* symRef = op.asSymbol()) {
        const IRSymbolInfo* sym = fn.findSymbol(symRef->id);
        if (sym == nullptr) {
            reportIrError("IR-005", "destination references unknown SymbolId", range);
            return false;
        }
        if (sym->type != symRef->type) {
            reportIrError("IR-006", "destination symbol type disagrees with symbol metadata", range);
            return false;
        }
    } else if (const auto* tmpRef = op.asTemporary()) {
        const IRTempInfo* tmp = fn.findTemporary(tmpRef->id);
        if (tmp == nullptr) {
            reportIrError("IR-007", "destination references unknown TempId", range);
            return false;
        }
        if (tmp->type != tmpRef->type) {
            reportIrError("IR-006", "destination temporary type disagrees with temporary metadata",
                          range);
            return false;
        }
        if (tmpRef->id >= definedTemps.size() || definedTemps[tmpRef->id]) {
            reportIrError("IR-007", "temporary destination cannot be redefined", range);
            return false;
        }
        definedTemps[tmpRef->id] = true;
    }

    if (expectedType.isValid() && op.type() != expectedType) {
        reportIrError("IR-006", "incompatible IR destination operand type", range);
        return false;
    }
    return true;
}

bool IRValidator::validateInstruction(const IRFunction& fn,
                                      const IRInstruction& inst,
                                      std::vector<bool>& definedTemps) {
    const SemanticType intT = SemanticType::makeInt();
    const SemanticType ptrT = SemanticType::makeIntPointer();

    switch (inst.opcode()) {
        case IROpcode::Assign: {
            const auto* p = inst.asAssign();
            return p != nullptr &&
                   checkDestinationOperand(fn, p->destination, intT, definedTemps, inst.range);
        }
        case IROpcode::AddressOf: {
            const auto* p = inst.asAddressOf();
            if (p == nullptr) {
                return false;
            }
            const IRSymbolInfo* targetSym = fn.findSymbol(p->object.id);
            if (p->object.id == kInvalidSymbolId || targetSym == nullptr) {
                reportIrError("IR-005", "AddressOf references unknown target SymbolId", inst.range);
                return false;
            }
            if (!p->object.type.isInt() || !targetSym->type.isInt()) {
                reportIrError("IR-006", "AddressOf target must have type 'int' in Tier 1",
                              inst.range);
                return false;
            }
            return checkDestinationOperand(fn, p->destination, ptrT, definedTemps, inst.range);
        }
        case IROpcode::Copy: {
            const auto* p = inst.asCopy();
            if (p == nullptr) {
                return false;
            }
            if (!p->source.isAddressableStorage()) {
                reportIrError("IR-005", "Copy source must be a Symbol or Temporary", inst.range);
                return false;
            }
            if (!checkReadableOperand(fn, p->source, SemanticType::makeError(), definedTemps, inst.range)) {
                return false;
            }
            return checkDestinationOperand(
                fn, p->destination, p->source.type(), definedTemps, inst.range);
        }
        case IROpcode::Load: {
            const auto* p = inst.asLoad();
            if (p == nullptr) {
                return false;
            }
            if (!p->pointer.isAddressableStorage()) {
                reportIrError("IR-005", "Load pointer operand must be a Symbol or Temporary",
                              inst.range);
                return false;
            }
            if (!checkReadableOperand(fn, p->pointer, ptrT, definedTemps, inst.range)) {
                return false;
            }
            return checkDestinationOperand(fn, p->destination, intT, definedTemps, inst.range);
        }
        case IROpcode::Store: {
            const auto* p = inst.asStore();
            if (p == nullptr) {
                return false;
            }
            if (!p->pointer.isAddressableStorage()) {
                reportIrError("IR-005", "Store pointer operand must be a Symbol or Temporary",
                              inst.range);
                return false;
            }
            const bool ptrOk = checkReadableOperand(fn, p->pointer, ptrT, definedTemps, inst.range);
            const bool valOk = checkReadableOperand(fn, p->value, intT, definedTemps, inst.range);
            return ptrOk && valOk;
        }
        case IROpcode::BinaryOp: {
            const auto* p = inst.asBinaryOp();
            if (p == nullptr) {
                return false;
            }
            const bool lhsOk = checkReadableOperand(fn, p->lhs, intT, definedTemps, inst.range);
            const bool rhsOk = checkReadableOperand(fn, p->rhs, intT, definedTemps, inst.range);
            const bool dstOk =
                checkDestinationOperand(fn, p->destination, intT, definedTemps, inst.range);
            return lhsOk && rhsOk && dstOk;
        }
        case IROpcode::UnaryOp: {
            const auto* p = inst.asUnaryOp();
            if (p == nullptr) {
                return false;
            }
            const bool opOk = checkReadableOperand(fn, p->operand, intT, definedTemps, inst.range);
            const bool dstOk =
                checkDestinationOperand(fn, p->destination, intT, definedTemps, inst.range);
            return opOk && dstOk;
        }
        case IROpcode::Return: {
            const auto* p = inst.asReturn();
            return p != nullptr &&
                   checkReadableOperand(fn, p->value, fn.returnType, definedTemps, inst.range);
        }
    }
    return false;
}

} // namespace rkcc::alias
