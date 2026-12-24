#pragma once

#include "ast/ast.h"
#include "semantic/symbol_table.h"
#include "semantic/type.h"

#include <cstdint>
#include <optional>
#include <string>
#include <unordered_map>
#include <vector>

namespace rkcc::alias {

struct ExpressionMetadata {
    SemanticType type = SemanticType::makeError();
    ValueCategory valueCategory = ValueCategory::Error;
    SymbolId resolvedSymbolId = kInvalidSymbolId;
};

struct IdentifierResolution {
    std::string name;
    SymbolId symbolId = kInvalidSymbolId;
    SemanticType type = SemanticType::makeError();
    SourceRange range;
};

/**
 * @brief Holds validated semantic metadata produced from an AST.
 *
 * The analyzed ProgramNode must outlive side-table lookups keyed by AST pointers,
 * whereas SymbolTable and IdentifierResolution records own their data by value.
 */
struct SemanticResult {
    bool ok = false;
    SymbolTable symbolTable;
    std::unordered_map<const VariableDeclarationNode*, SymbolId> declarationSymbols;
    std::unordered_map<const IdentifierExpressionNode*, SymbolId> identifierSymbols;
    std::unordered_map<const ExpressionNode*, ExpressionMetadata> expressionMetadata;
    std::unordered_map<const IntegerLiteralExpressionNode*, std::int32_t> literalValues;
    std::vector<IdentifierResolution> resolutions;

    bool success() const noexcept { return ok; }

    SymbolId symbolForDeclaration(const VariableDeclarationNode* node) const noexcept {
        if (node == nullptr) {
            return kInvalidSymbolId;
        }
        const auto it = declarationSymbols.find(node);
        return (it != declarationSymbols.end()) ? it->second : kInvalidSymbolId;
    }

    SymbolId symbolForIdentifier(const IdentifierExpressionNode* node) const noexcept {
        if (node == nullptr) {
            return kInvalidSymbolId;
        }
        const auto it = identifierSymbols.find(node);
        return (it != identifierSymbols.end()) ? it->second : kInvalidSymbolId;
    }

    const ExpressionMetadata* metadataFor(const ExpressionNode* node) const noexcept {
        if (node == nullptr) {
            return nullptr;
        }
        const auto it = expressionMetadata.find(node);
        return (it != expressionMetadata.end()) ? &it->second : nullptr;
    }

    std::optional<std::int32_t> integerValueFor(const IntegerLiteralExpressionNode* node) const noexcept {
        if (node == nullptr) {
            return std::nullopt;
        }
        const auto it = literalValues.find(node);
        if (it == literalValues.end()) {
            return std::nullopt;
        }
        return it->second;
    }
};

} // namespace rkcc::alias
