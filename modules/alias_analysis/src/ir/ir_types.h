#pragma once

#include "semantic/symbol.h"
#include "semantic/type.h"
#include "source/source_location.h"

#include <cstddef>
#include <cstdint>
#include <string>

namespace rkcc::alias {

using TempId = std::uint32_t;
using InstructionId = std::uint32_t;
using ProgramPoint = std::size_t;

inline constexpr TempId kInvalidTempId = 0;
inline constexpr InstructionId kInvalidInstructionId = 0;

enum class IRBinaryOperator {
    Add,
    Sub,
    Mul,
    Div,
    Mod
};

enum class IRUnaryOperator {
    Plus,
    Minus
};

enum class IRScopeEventKind {
    ScopeEnter,
    ScopeExit,
    VariableDeclared
};

/**
 * @brief Self-contained copy of resolved symbol metadata stored in IRFunction.
 */
struct IRSymbolInfo {
    SymbolId id = kInvalidSymbolId;
    std::string name;
    SemanticType type = SemanticType::makeError();
    ScopeId scopeId = kInvalidScopeId;
    SourceRange declarationRange;
    bool hasInitializer = false;
};

/**
 * @brief Metadata for a compiler-allocated IR temporary variable.
 */
struct IRTempInfo {
    TempId id = kInvalidTempId;
    SemanticType type = SemanticType::makeError();
    SourceRange range;
};

/**
 * @brief Ordered lexical scope / declaration lifetime boundary positioned between instructions.
 */
struct IRScopeEvent {
    IRScopeEventKind kind = IRScopeEventKind::ScopeEnter;
    ScopeId scopeId = kInvalidScopeId;
    SymbolId symbolId = kInvalidSymbolId;
    ProgramPoint instructionIndex = 0;
    SourceRange range;
};

std::string toString(IRBinaryOperator op);
std::string toString(IRUnaryOperator op);
std::string toString(IRScopeEventKind kind);

} // namespace rkcc::alias
