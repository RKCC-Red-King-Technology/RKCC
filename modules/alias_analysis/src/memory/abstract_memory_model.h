#pragma once

#include "memory/abstract_object.h"

#include <cstddef>
#include <string>
#include <unordered_map>
#include <vector>

namespace rkcc::alias {

// Value-owned deterministic registry of abstract storage objects and their
// symbol-to-memory-location mappings for an analyzed function or program.
class AbstractMemoryModel {
public:
    AbstractMemoryModel() = default;

    MemoryLocationId registerObject(SymbolId symbolId,
                                    std::string name,
                                    SemanticType type,
                                    ScopeId scopeId,
                                    std::string functionName,
                                    SourceRange declarationRange,
                                    ObjectKind kind,
                                    bool isSummary = false,
                                    bool hasInitializer = false);

    MemoryLocationId ensureUnknownObject(std::string functionName = {});

    bool addExplicitObject(AbstractObject object);

    bool isValidLocation(MemoryLocationId id) const noexcept;
    const AbstractObject* findObject(MemoryLocationId id) const noexcept;
    MemoryLocationId findLocationBySymbol(SymbolId symbolId) const noexcept;
    const AbstractObject* findObjectBySymbol(SymbolId symbolId) const noexcept;
    MemoryLocationId unknownLocationId() const noexcept { return unknownLocationId_; }

    const std::vector<AbstractObject>& objects() const noexcept { return objects_; }
    std::vector<AbstractObject>& mutableObjects() noexcept { return objects_; }
    std::size_t size() const noexcept { return objects_.size(); }
    bool empty() const noexcept { return objects_.empty(); }

    void rebuildIndexMaps();

private:
    MemoryLocationId nextLocationId_ = 1;
    MemoryLocationId unknownLocationId_ = kInvalidMemoryLocationId;
    std::vector<AbstractObject> objects_;
    std::unordered_map<MemoryLocationId, std::size_t> indexByLocationId_;
    std::unordered_map<SymbolId, MemoryLocationId> locationBySymbolId_;
};

} // namespace rkcc::alias
