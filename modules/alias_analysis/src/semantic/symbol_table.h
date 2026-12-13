#pragma once

#include "semantic/symbol.h"

#include <cstddef>
#include <memory>
#include <string>
#include <string_view>
#include <unordered_map>
#include <vector>

namespace rkcc::alias {

/**
 * @brief Scoped Symbol Table with pointer-stable persistent Symbol storage.
 *
 * Active lexical scopes are managed on a stack for name resolution and shadowing,
 * while all declared Symbol records remain stored deterministically by SymbolId.
 */
class SymbolTable {
public:
    class ScopeGuard {
    public:
        explicit ScopeGuard(SymbolTable& table) noexcept
            : table_(table), scopeId_(table.enterScope()) {}

        ~ScopeGuard() {
            if (active_) {
                table_.exitScope();
            }
        }

        ScopeGuard(const ScopeGuard&) = delete;
        ScopeGuard& operator=(const ScopeGuard&) = delete;

        ScopeId scopeId() const noexcept { return scopeId_; }

        void release() noexcept { active_ = false; }

    private:
        SymbolTable& table_;
        ScopeId scopeId_;
        bool active_ = true;
    };

    ScopeId enterScope();
    bool exitScope() noexcept;

    /**
     * @brief Declares a symbol in the innermost active scope.
     *
     * Returns kInvalidSymbolId if no scope is active or if the name already
     * exists in the current scope (without allocating a duplicate SymbolId).
     */
    SymbolId declare(std::string name,
                     SemanticType type,
                     SourceRange declarationRange,
                     bool hasInitializer);

    const Symbol* lookupCurrentScope(std::string_view name) const noexcept;
    const Symbol* lookup(std::string_view name) const noexcept;
    const Symbol* findById(SymbolId id) const noexcept;

    ScopeId currentScopeId() const noexcept;
    std::size_t scopeDepth() const noexcept { return scopeStack_.size(); }
    std::size_t symbolCount() const noexcept { return symbols_.size(); }

    const std::vector<std::unique_ptr<Symbol>>& symbols() const noexcept { return symbols_; }

    void clear() noexcept;

private:
    struct ScopeFrame {
        ScopeId id = kInvalidScopeId;
        std::unordered_map<std::string, SymbolId> bindings;
    };

    std::vector<std::unique_ptr<Symbol>> symbols_;
    std::vector<ScopeFrame> scopeStack_;
    SymbolId nextSymbolId_ = 1;
    ScopeId nextScopeId_ = 1;
};

} // namespace rkcc::alias
