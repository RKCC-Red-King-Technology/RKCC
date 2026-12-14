#include "tac/tac_naming.h"

#include "diagnostics/diagnostic_engine.h"

#include <algorithm>
#include <cstddef>
#include <unordered_set>
#include <vector>

namespace rkcc::alias {

const std::string* TACNamingTable::findSymbolName(SymbolId id) const noexcept {
    const auto it = symbolNames.find(id);
    return (it != symbolNames.end()) ? &it->second : nullptr;
}

const std::string* TACNamingTable::findTempName(TempId id) const noexcept {
    const auto it = tempNames.find(id);
    return (it != tempNames.end()) ? &it->second : nullptr;
}

bool TACNamingResolver::build(const IRFunction& function,
                              DiagnosticEngine& diagnostics,
                              TACNamingTable& outTable) {
    outTable.symbolNames.clear();
    outTable.tempNames.clear();

    // Sort copies by ID so naming is completely deterministic regardless of input order.
    std::vector<const IRSymbolInfo*> sortedSymbols;
    sortedSymbols.reserve(function.symbols.size());
    for (const auto& sym : function.symbols) {
        if (sym.id == kInvalidSymbolId || sym.name.empty()) {
            diagnostics.reportError("TAC-002", CompilerPhase::IR,
                                    "missing or invalid symbol metadata during TAC naming",
                                    sym.declarationRange);
            return false;
        }
        sortedSymbols.push_back(&sym);
    }
    std::sort(sortedSymbols.begin(), sortedSymbols.end(),
              [](const IRSymbolInfo* a, const IRSymbolInfo* b) { return a->id < b->id; });

    std::unordered_map<std::string, std::size_t> nameCounts;
    for (const IRSymbolInfo* sym : sortedSymbols) {
        ++nameCounts[sym->name];
    }

    std::unordered_set<std::string> usedNames;
    std::vector<const IRSymbolInfo*> deferredShadowed;

    // Pass 1: Reserve all unambiguous source names and the first declaration of shadowed names.
    std::unordered_set<std::string> claimedBaseForShadowed;
    for (const IRSymbolInfo* sym : sortedSymbols) {
        if (nameCounts[sym->name] == 1) {
            if (!usedNames.insert(sym->name).second) {
                diagnostics.reportError("TAC-002", CompilerPhase::IR,
                                        "duplicate symbol metadata for '" + sym->name + "'",
                                        sym->declarationRange);
                return false;
            }
            outTable.symbolNames.emplace(sym->id, sym->name);
        } else if (claimedBaseForShadowed.insert(sym->name).second &&
                   usedNames.find(sym->name) == usedNames.end()) {
            usedNames.insert(sym->name);
            outTable.symbolNames.emplace(sym->id, sym->name);
        } else {
            deferredShadowed.push_back(sym);
        }
    }

    // Pass 2: Disambiguate shadowed declarations without colliding with existing identifiers.
    for (const IRSymbolInfo* sym : deferredShadowed) {
        const std::string baseCandidate = sym->name + "_s" + std::to_string(sym->scopeId);
        std::string chosen = baseCandidate;
        std::size_t suffix = 1;
        while (usedNames.find(chosen) != usedNames.end()) {
            chosen = baseCandidate + "_" + std::to_string(suffix++);
        }
        usedNames.insert(chosen);
        outTable.symbolNames.emplace(sym->id, std::move(chosen));
    }

    // Pass 3: Assign collision-free temporary display names in deterministic TempId order.
    std::vector<const IRTempInfo*> sortedTemps;
    sortedTemps.reserve(function.temporaries.size());
    for (const auto& tmp : function.temporaries) {
        if (tmp.id == kInvalidTempId) {
            diagnostics.reportError("TAC-003", CompilerPhase::IR,
                                    "invalid TempId during TAC naming",
                                    tmp.range);
            return false;
        }
        sortedTemps.push_back(&tmp);
    }
    std::sort(sortedTemps.begin(), sortedTemps.end(),
              [](const IRTempInfo* a, const IRTempInfo* b) { return a->id < b->id; });

    for (const IRTempInfo* tmp : sortedTemps) {
        const std::string primary = "t" + std::to_string(tmp->id);
        std::string chosen = primary;
        if (usedNames.find(chosen) != usedNames.end()) {
            const std::string underscored = "_t" + std::to_string(tmp->id);
            chosen = underscored;
            std::size_t suffix = 1;
            while (usedNames.find(chosen) != usedNames.end()) {
                chosen = underscored + "_" + std::to_string(suffix++);
            }
        }
        usedNames.insert(chosen);
        outTable.tempNames.emplace(tmp->id, std::move(chosen));
    }

    return true;
}

} // namespace rkcc::alias
