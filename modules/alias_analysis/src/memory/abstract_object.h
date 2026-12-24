#pragma once

#include "memory/memory_location.h"
#include "semantic/symbol.h"
#include "semantic/type.h"
#include "source/source_location.h"

#include <string>

namespace rkcc::alias {

// Represents an abstract storage object corresponding to a declared source variable
// or conservative sentinel target (such as Unknown).
struct AbstractObject {
    MemoryLocationId id = kInvalidMemoryLocationId;
    SymbolId symbolId = kInvalidSymbolId;
    std::string name;
    SemanticType type = SemanticType::makeError();
    ScopeId scopeId = kInvalidScopeId;
    std::string functionName;
    SourceRange declarationRange;
    ObjectKind kind = ObjectKind::StackScalar;
    bool isSummary = false;
    bool hasInitializer = false;

    bool isValid() const noexcept {
        return id != kInvalidMemoryLocationId;
    }

    bool isSentinel() const noexcept {
        return kind == ObjectKind::Unknown || kind == ObjectKind::Null;
    }

    bool isPointerStorage() const noexcept {
        return kind == ObjectKind::StackPointer;
    }
};

} // namespace rkcc::alias
