#include "ir/ir_printer.h"

#include <ostream>
#include <sstream>

namespace rkcc::alias {
namespace {

std::string formatOperandDebug(const IROperand& op) {
    if (const auto* s = op.asSymbol()) {
        return "SymbolId(" + std::to_string(s->id) + ", " + toString(s->type) + ")";
    }
    if (const auto* t = op.asTemporary()) {
        return "TempId(" + std::to_string(t->id) + ", " + toString(t->type) + ")";
    }
    if (const auto* c = op.asConstant()) {
        return "IntConstant(" + std::to_string(c->value) + ")";
    }
    return "<invalid-operand>";
}

void printInstructionDebug(const IRInstruction& inst, std::ostream& os) {
    os << "  Instruction " << inst.id
       << " [Scope=" << inst.scopeId
       << ", Loc=" << inst.range.begin.line << ':' << inst.range.begin.column << "]: "
       << toString(inst.opcode()) << '(';

    switch (inst.opcode()) {
        case IROpcode::Assign: {
            const auto* p = inst.asAssign();
            os << formatOperandDebug(p->destination)
               << ", IntConstant(" << p->value.value << ')';
            break;
        }
        case IROpcode::AddressOf: {
            const auto* p = inst.asAddressOf();
            os << formatOperandDebug(p->destination)
               << ", SymbolId(" << p->object.id << ", " << toString(p->object.type) << ')';
            break;
        }
        case IROpcode::Copy: {
            const auto* p = inst.asCopy();
            os << formatOperandDebug(p->destination)
               << ", " << formatOperandDebug(p->source);
            break;
        }
        case IROpcode::Load: {
            const auto* p = inst.asLoad();
            os << formatOperandDebug(p->destination)
               << ", " << formatOperandDebug(p->pointer);
            break;
        }
        case IROpcode::Store: {
            const auto* p = inst.asStore();
            os << formatOperandDebug(p->pointer)
               << ", " << formatOperandDebug(p->value);
            break;
        }
        case IROpcode::BinaryOp: {
            const auto* p = inst.asBinaryOp();
            os << formatOperandDebug(p->destination)
               << ", " << toString(p->op)
               << ", " << formatOperandDebug(p->lhs)
               << ", " << formatOperandDebug(p->rhs);
            break;
        }
        case IROpcode::UnaryOp: {
            const auto* p = inst.asUnaryOp();
            os << formatOperandDebug(p->destination)
               << ", " << toString(p->op)
               << ", " << formatOperandDebug(p->operand);
            break;
        }
        case IROpcode::Return: {
            const auto* p = inst.asReturn();
            os << formatOperandDebug(p->value);
            break;
        }
    }
    os << ")\n";
}

} // namespace

void printIrProgram(const IRProgram& program, std::ostream& os) {
    os << "IRProgram\n";
    for (const auto& fn : program.functions) {
        os << "  Function: " << fn.name << " -> " << toString(fn.returnType) << '\n';
        os << "  Symbols:\n";
        for (const auto& sym : fn.symbols) {
            os << "    SymbolId(" << sym.id << ") name=" << sym.name
               << " type=" << toString(sym.type)
               << " scope=" << sym.scopeId << '\n';
        }
        os << "  Temporaries:\n";
        for (const auto& tmp : fn.temporaries) {
            os << "    TempId(" << tmp.id << ") type=" << toString(tmp.type) << '\n';
        }
        os << "  ScopeEvents:\n";
        for (const auto& ev : fn.scopeEvents) {
            os << "    @" << ev.instructionIndex << " " << toString(ev.kind)
               << " scope=" << ev.scopeId;
            if (ev.symbolId != kInvalidSymbolId) {
                os << " symbol=" << ev.symbolId;
            }
            os << '\n';
        }
        os << "  Instructions:\n";
        for (const auto& inst : fn.instructions) {
            printInstructionDebug(inst, os);
        }
    }
}

std::string formatIrProgram(const IRProgram& program) {
    std::ostringstream oss;
    printIrProgram(program, oss);
    return oss.str();
}

} // namespace rkcc::alias
