#include "semantic/symbol_table.h"

#include <utility>

namespace rkcc::alias {

ScopeId SymbolTable::enterScope() {
    const ScopeId id = nextScopeId_++;
    scopeStack_.push_back(ScopeFrame{id, {}});
    return id;
}

bool SymbolTable::exitScope() noexcept {
    if (scopeStack_.empty()) {
        return false;
    }
    scopeStack_.pop_back();
    return true;
}

SymbolId SymbolTable::declare(std::string name,
                              SemanticType type,
                              SourceRange declarationRange,
                              bool hasInitializer) {
    if (scopeStack_.empty()) {
        return kInvalidSymbolId;
    }

    ScopeFrame& current = scopeStack_.back();
    if (current.bindings.find(name) != current.bindings.end()) {
        return kInvalidSymbolId;
    }

    const SymbolId id = nextSymbolId_++;
    auto sym = std::make_unique<Symbol>(Symbol{
        id,
        name,
        type,
        current.id,
        std::move(declarationRange),
        hasInitializer
    });
    current.bindings.emplace(std::move(name), id);
    symbols_.push_back(std::move(sym));
    return id;
}

const Symbol* SymbolTable::lookupCurrentScope(std::string_view name) const noexcept {
    if (scopeStack_.empty()) {
        return nullptr;
    }
    const auto& bindings = scopeStack_.back().bindings;
    const auto it = bindings.find(std::string(name));
    if (it == bindings.end()) {
        return nullptr;
    }
    return findById(it->second);
}

const Symbol* SymbolTable::lookup(std::string_view name) const noexcept {
    const std::string key(name);
    for (auto it = scopeStack_.rbegin(); it != scopeStack_.rend(); ++it) {
        const auto found = it->bindings.find(key);
        if (found != it->bindings.end()) {
            return findById(found->second);
        }
    }
    return nullptr;
}

const Symbol* SymbolTable::findById(SymbolId id) const noexcept {
    if (id == kInvalidSymbolId || id > symbols_.size()) {
        return nullptr;
    }
    return symbols_[id - 1].get();
}

ScopeId SymbolTable::currentScopeId() const noexcept {
    if (scopeStack_.empty()) {
        return kInvalidScopeId;
    }
    return scopeStack_.back().id;
}

void SymbolTable::clear() noexcept {
    symbols_.clear();
    scopeStack_.clear();
    nextSymbolId_ = 1;
    nextScopeId_ = 1;
}

} // namespace rkcc::alias
