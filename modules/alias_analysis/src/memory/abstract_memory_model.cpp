#include "memory/abstract_memory_model.h"

#include <utility>

namespace rkcc::alias {

MemoryLocationId AbstractMemoryModel::registerObject(SymbolId symbolId,
                                                     std::string name,
                                                     SemanticType type,
                                                     ScopeId scopeId,
                                                     std::string functionName,
                                                     SourceRange declarationRange,
                                                     ObjectKind kind,
                                                     bool isSummary,
                                                     bool hasInitializer) {
    if (symbolId != kInvalidSymbolId) {
        const MemoryLocationId existing = findLocationBySymbol(symbolId);
        if (existing != kInvalidMemoryLocationId) {
            return existing;
        }
    }

    AbstractObject obj;
    obj.id = nextLocationId_++;
    obj.symbolId = symbolId;
    obj.name = std::move(name);
    obj.type = type;
    obj.scopeId = scopeId;
    obj.functionName = std::move(functionName);
    obj.declarationRange = std::move(declarationRange);
    obj.kind = kind;
    obj.isSummary = isSummary;
    obj.hasInitializer = hasInitializer;

    const MemoryLocationId assigned = obj.id;
    indexByLocationId_[assigned] = objects_.size();
    if (assigned != kInvalidMemoryLocationId && obj.symbolId != kInvalidSymbolId) {
        locationBySymbolId_[obj.symbolId] = assigned;
    }
    if (obj.kind == ObjectKind::Unknown && unknownLocationId_ == kInvalidMemoryLocationId) {
        unknownLocationId_ = assigned;
    }
    objects_.push_back(std::move(obj));
    return assigned;
}

MemoryLocationId AbstractMemoryModel::ensureUnknownObject(std::string functionName) {
    if (unknownLocationId_ != kInvalidMemoryLocationId) {
        return unknownLocationId_;
    }
    return registerObject(kInvalidSymbolId,
                          "<unknown>",
                          SemanticType::makeError(),
                          kInvalidScopeId,
                          std::move(functionName),
                          SourceRange{},
                          ObjectKind::Unknown,
                          true,
                          false);
}

bool AbstractMemoryModel::addExplicitObject(AbstractObject object) {
    if (object.id == kInvalidMemoryLocationId) {
        return false;
    }
    if (indexByLocationId_.find(object.id) != indexByLocationId_.end()) {
        return false;
    }
    if (object.symbolId != kInvalidSymbolId &&
        locationBySymbolId_.find(object.symbolId) != locationBySymbolId_.end()) {
        return false;
    }

    if (object.id >= nextLocationId_) {
        nextLocationId_ = object.id + 1;
    }
    const MemoryLocationId id = object.id;
    indexByLocationId_[id] = objects_.size();
    if (object.symbolId != kInvalidSymbolId) {
        locationBySymbolId_[object.symbolId] = id;
    }
    if (object.kind == ObjectKind::Unknown && unknownLocationId_ == kInvalidMemoryLocationId) {
        unknownLocationId_ = id;
    }
    objects_.push_back(std::move(object));
    return true;
}

bool AbstractMemoryModel::isValidLocation(MemoryLocationId id) const noexcept {
    return findObject(id) != nullptr;
}

const AbstractObject* AbstractMemoryModel::findObject(MemoryLocationId id) const noexcept {
    const auto it = indexByLocationId_.find(id);
    if (it == indexByLocationId_.end() || it->second >= objects_.size()) {
        return nullptr;
    }
    return &objects_[it->second];
}

MemoryLocationId AbstractMemoryModel::findLocationBySymbol(SymbolId symbolId) const noexcept {
    if (symbolId == kInvalidSymbolId) {
        return kInvalidMemoryLocationId;
    }
    const auto it = locationBySymbolId_.find(symbolId);
    if (it == locationBySymbolId_.end()) {
        return kInvalidMemoryLocationId;
    }
    return it->second;
}

const AbstractObject* AbstractMemoryModel::findObjectBySymbol(SymbolId symbolId) const noexcept {
    return findObject(findLocationBySymbol(symbolId));
}

void AbstractMemoryModel::rebuildIndexMaps() {
    indexByLocationId_.clear();
    locationBySymbolId_.clear();
    unknownLocationId_ = kInvalidMemoryLocationId;

    MemoryLocationId maxId = 0;
    for (std::size_t i = 0; i < objects_.size(); ++i) {
        const AbstractObject& obj = objects_[i];
        if (obj.id != kInvalidMemoryLocationId) {
            indexByLocationId_.emplace(obj.id, i);
            if (obj.id > maxId) {
                maxId = obj.id;
            }
        }
        if (obj.symbolId != kInvalidSymbolId) {
            locationBySymbolId_.emplace(obj.symbolId, obj.id);
        }
        if (obj.kind == ObjectKind::Unknown && unknownLocationId_ == kInvalidMemoryLocationId) {
            unknownLocationId_ = obj.id;
        }
    }
    nextLocationId_ = maxId + 1;
}

} // namespace rkcc::alias
