#include "memory/memory_model_builder.h"

#include <algorithm>
#include <unordered_set>
#include <vector>

namespace rkcc::alias {

MemoryModelBuilder::MemoryModelBuilder(DiagnosticEngine& diagnostics) noexcept
    : diagnostics_(diagnostics) {}

bool MemoryModelBuilder::buildForFunction(const IRFunction& function,
                                          AbstractMemoryModel& outModel) {
    outModel = AbstractMemoryModel{};

    if (function.name.empty()) {
        diagnostics_.reportError("MEM-001",
                                 CompilerPhase::PointsTo,
                                 "Cannot build abstract memory model for unnamed IR function",
                                 SourceRange{});
        return false;
    }

    // Sort symbols deterministically by SymbolId so allocation order never
    // depends on accidental container ordering.
    std::vector<const IRSymbolInfo*> sortedSymbols;
    sortedSymbols.reserve(function.symbols.size());
    std::unordered_set<SymbolId> seenSymbols;

    for (const IRSymbolInfo& sym : function.symbols) {
        if (sym.id == kInvalidSymbolId) {
            diagnostics_.reportError("MEM-002",
                                     CompilerPhase::PointsTo,
                                     "IR symbol '" + sym.name + "' has invalid SymbolId",
                                     sym.declarationRange);
            return false;
        }
        if (!seenSymbols.insert(sym.id).second) {
            diagnostics_.reportError("MEM-003",
                                     CompilerPhase::PointsTo,
                                     "Duplicate IRSymbolInfo entry for SymbolId " +
                                         std::to_string(sym.id),
                                     sym.declarationRange);
            return false;
        }
        if (!sym.type.isValid()) {
            diagnostics_.reportError("MEM-004",
                                     CompilerPhase::PointsTo,
                                     "IR symbol '" + sym.name + "' has invalid semantic type",
                                     sym.declarationRange);
            return false;
        }
        if (sym.scopeId == kInvalidScopeId) {
            diagnostics_.reportError("MEM-004",
                                     CompilerPhase::PointsTo,
                                     "IR symbol '" + sym.name + "' has invalid ScopeId",
                                     sym.declarationRange);
            return false;
        }
        sortedSymbols.push_back(&sym);
    }

    std::sort(sortedSymbols.begin(),
              sortedSymbols.end(),
              [](const IRSymbolInfo* lhs, const IRSymbolInfo* rhs) {
                  return lhs->id < rhs->id;
              });

    for (const IRSymbolInfo* sym : sortedSymbols) {
        const ObjectKind kind =
            sym->type.isPointer() ? ObjectKind::StackPointer : ObjectKind::StackScalar;
        outModel.registerObject(sym->id,
                                sym->name,
                                sym->type,
                                sym->scopeId,
                                function.name,
                                sym->declarationRange,
                                kind,
                                false,
                                sym->hasInitializer);
    }

    return true;
}

} // namespace rkcc::alias
