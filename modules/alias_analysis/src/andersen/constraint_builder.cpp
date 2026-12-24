#include "andersen/constraint_builder.h"

#include <set>
#include <vector>

namespace rkcc::alias {

ConstraintBuilder::ConstraintBuilder(DiagnosticEngine& diagnostics) noexcept
    : diagnostics_(diagnostics) {}

bool ConstraintBuilder::buildForFunction(const IRFunction& function,
                                         const ControlFlowGraph& cfg,
                                         const AbstractMemoryModel& memoryModel,
                                         ExtractedConstraints& outConstraints) {
    outConstraints = ExtractedConstraints{};

    std::set<PointerId> uniqueNodes;
    for (const IRSymbolInfo& sym : function.symbols) {
        if (sym.type.isPointer()) {
            if (sym.id == kInvalidSymbolId) {
                reportError("AND-001",
                            "Pointer symbol '" + sym.name + "' has invalid SymbolId",
                            sym.declarationRange);
                return false;
            }
            uniqueNodes.insert(PointerId::fromSymbol(sym.id));
        }
    }
    for (const IRTempInfo& tmp : function.temporaries) {
        if (tmp.type.isPointer()) {
            if (tmp.id == kInvalidTempId) {
                reportError("AND-001",
                            "Pointer temporary has invalid TempId",
                            tmp.range);
                return false;
            }
            uniqueNodes.insert(PointerId::fromTemporary(tmp.id));
        }
    }

    // Iterate blocks/program points strictly along CFG reachable instructions
    // so unreachable post-return code never emits constraints.
    for (const BasicBlock& block : cfg.blocks()) {
        if (!block.reachable || block.kind != BasicBlockKind::Normal) {
            continue;
        }
        for (const ProgramPoint pt : block.programPoints) {
            if (pt >= function.instructions.size()) {
                reportError("AND-002",
                            "CFG references out-of-range IR program point " + std::to_string(pt),
                            block.range);
                return false;
            }
            const IRInstruction& inst = function.instructions[pt];
            switch (inst.opcode()) {
                case IROpcode::Assign: {
                    const auto* p = inst.asAssign();
                    if (p == nullptr || !p->destination.type().isInt()) {
                        reportError("AND-004",
                                    "Unsupported non-integer Assign target in constraint extraction",
                                    inst.range);
                        return false;
                    }
                    break;
                }

                case IROpcode::AddressOf: {
                    const auto* p = inst.asAddressOf();
                    const auto dst = p != nullptr ? PointerId::fromOperand(p->destination)
                                                  : std::nullopt;
                    if (p == nullptr || !dst.has_value() || !p->object.type.isInt()) {
                        reportError("AND-001",
                                    "Invalid AddressOf operands during constraint extraction",
                                    inst.range);
                        return false;
                    }
                    const MemoryLocationId locId =
                        memoryModel.findLocationBySymbol(p->object.id);
                    const AbstractObject* obj = memoryModel.findObject(locId);
                    if (locId == kInvalidMemoryLocationId || obj == nullptr ||
                        (!obj->isSentinel() && !obj->type.isInt())) {
                        reportError("AND-003",
                                    "AddressOf target SymbolId " + std::to_string(p->object.id) +
                                        " has missing or incompatible abstract object",
                                    inst.range);
                        return false;
                    }
                    uniqueNodes.insert(*dst);
                    outConstraints.constraints.push_back(
                        InclusionConstraint::makeAddressOf(*dst,
                                                           locId,
                                                           function.name,
                                                           inst.id,
                                                           pt,
                                                           inst.range));
                    ++outConstraints.addressOfCount;
                    break;
                }

                case IROpcode::Copy: {
                    const auto* p = inst.asCopy();
                    if (p == nullptr) {
                        reportError("AND-002", "Malformed Copy instruction", inst.range);
                        return false;
                    }
                    if (p->destination.type().isPointer() || p->source.type().isPointer()) {
                        const auto dst = PointerId::fromOperand(p->destination);
                        const auto src = PointerId::fromOperand(p->source);
                        if (!dst.has_value() || !src.has_value()) {
                            reportError("AND-001",
                                        "Invalid pointer Copy operand during constraint extraction",
                                        inst.range);
                            return false;
                        }
                        uniqueNodes.insert(*dst);
                        uniqueNodes.insert(*src);
                        outConstraints.constraints.push_back(
                            InclusionConstraint::makeCopy(*dst,
                                                          *src,
                                                          function.name,
                                                          inst.id,
                                                          pt,
                                                          inst.range));
                        ++outConstraints.copyCount;
                    }
                    break;
                }

                case IROpcode::Load: {
                    const auto* p = inst.asLoad();
                    const auto ptr = p != nullptr ? PointerId::fromOperand(p->pointer)
                                                  : std::nullopt;
                    if (p == nullptr || !p->destination.type().isInt() || !ptr.has_value()) {
                        reportError("AND-004",
                                    "Unsupported pointer-valued Load in Tier-1 Andersen extraction",
                                    inst.range);
                        return false;
                    }
                    uniqueNodes.insert(*ptr);
                    break;
                }

                case IROpcode::Store: {
                    const auto* p = inst.asStore();
                    const auto ptr = p != nullptr ? PointerId::fromOperand(p->pointer)
                                                  : std::nullopt;
                    if (p == nullptr || !p->value.type().isInt() || !ptr.has_value()) {
                        reportError("AND-004",
                                    "Unsupported pointer-valued Store in Tier-1 Andersen extraction",
                                    inst.range);
                        return false;
                    }
                    uniqueNodes.insert(*ptr);
                    break;
                }

                case IROpcode::BinaryOp: {
                    const auto* p = inst.asBinaryOp();
                    if (p == nullptr || !p->destination.type().isInt() ||
                        !p->lhs.type().isInt() || !p->rhs.type().isInt()) {
                        reportError("AND-004",
                                    "Unsupported non-integer BinaryOp in Andersen extraction",
                                    inst.range);
                        return false;
                    }
                    break;
                }

                case IROpcode::UnaryOp: {
                    const auto* p = inst.asUnaryOp();
                    if (p == nullptr || !p->destination.type().isInt() ||
                        !p->operand.type().isInt()) {
                        reportError("AND-004",
                                    "Unsupported non-integer UnaryOp in Andersen extraction",
                                    inst.range);
                        return false;
                    }
                    break;
                }

                case IROpcode::Return:
                    break;
            }
        }
    }

    outConstraints.pointerNodes.assign(uniqueNodes.begin(), uniqueNodes.end());
    return true;
}

void ConstraintBuilder::reportError(const std::string& code,
                                    const std::string& message,
                                    SourceRange range) {
    diagnostics_.reportError(code, CompilerPhase::PointsTo, message, range);
}

} // namespace rkcc::alias
