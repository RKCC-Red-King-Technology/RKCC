#pragma once

#include "ir/ir_instruction.h"

#include <string>
#include <vector>

namespace rkcc::alias {

/**
 * @brief Self-contained IR representation of a single function.
 */
struct IRFunction {
    std::string name;
    SemanticType returnType = SemanticType::makeInt();
    std::vector<IRSymbolInfo> symbols;
    std::vector<IRTempInfo> temporaries;
    std::vector<IRInstruction> instructions;
    std::vector<IRScopeEvent> scopeEvents;

    const IRSymbolInfo* findSymbol(SymbolId id) const noexcept;
    const IRTempInfo* findTemporary(TempId id) const noexcept;
};

/**
 * @brief Top-level structured IR container for an analyzed translation unit.
 */
struct IRProgram {
    std::vector<IRFunction> functions;

    const IRFunction* mainFunction() const noexcept;
};

} // namespace rkcc::alias
