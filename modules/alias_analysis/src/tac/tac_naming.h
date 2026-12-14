#pragma once

#include "ir/ir_program.h"

#include <string>
#include <unordered_map>

namespace rkcc::alias {

class DiagnosticEngine;

/**
 * @brief Deterministic, collision-free display-name tables for an IRFunction.
 *
 * Naming is computed per-function without mutating IRSymbolInfo or IRTempInfo.
 */
struct TACNamingTable {
    std::unordered_map<SymbolId, std::string> symbolNames;
    std::unordered_map<TempId, std::string> tempNames;

    const std::string* findSymbolName(SymbolId id) const noexcept;
    const std::string* findTempName(TempId id) const noexcept;
};

/**
 * @brief Resolves unambiguous TAC names for source symbols (including shadowed names)
 *        and compiler temporaries.
 */
class TACNamingResolver {
public:
    static bool build(const IRFunction& function,
                      DiagnosticEngine& diagnostics,
                      TACNamingTable& outTable);
};

} // namespace rkcc::alias
