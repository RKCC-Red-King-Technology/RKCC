#pragma once

#include "semantic/type.h"
#include "source/source_location.h"

#include <cstdint>
#include <string>

namespace rkcc::alias {

using SymbolId = std::uint32_t;
using ScopeId = std::uint32_t;

inline constexpr SymbolId kInvalidSymbolId = 0;
inline constexpr ScopeId kInvalidScopeId = 0;

/**
 * @brief Persistent metadata for a declared variable symbol.
 *
 * Symbols are allocated monotonically and survive lexical scope exits so
 * downstream IR generation can reference every resolved declaration by SymbolId.
 */
struct Symbol {
    SymbolId id = kInvalidSymbolId;
    std::string name;
    SemanticType type;
    ScopeId scopeId = kInvalidScopeId;
    SourceRange declarationRange;
    bool hasInitializer = false;
};

} // namespace rkcc::alias
