#include "points_to/points_to_state.h"

namespace rkcc::alias {

void PointsToState::setDeclaredUninitialized(PointerId ptr) {
    if (!ptr.isValid()) {
        return;
    }
    pointerStates_[ptr] = PointerState::makeUninitialized();
}

void PointsToState::assignState(PointerId ptr, const PointerState& state) {
    if (!ptr.isValid()) {
        return;
    }
    PointerState copy = state;
    copy.declared = true;
    pointerStates_[ptr] = std::move(copy);
}

void PointsToState::deactivatePointer(PointerId ptr) {
    pointerStates_.erase(ptr);
}

void PointsToState::markLocationLive(MemoryLocationId loc) {
    if (loc == kInvalidMemoryLocationId) {
        return;
    }
    locationLiveness_[loc] = true;
}

void PointsToState::markLocationExpired(MemoryLocationId loc) {
    if (loc == kInvalidMemoryLocationId) {
        return;
    }
    locationLiveness_[loc] = false;
    for (auto& [ptr, state] : pointerStates_) {
        (void)ptr;
        if (state.locations.contains(loc)) {
            state.mayPointToExpired = true;
        }
    }
}

bool PointsToState::isDeclared(PointerId ptr) const noexcept {
    const auto it = pointerStates_.find(ptr);
    return it != pointerStates_.end() && it->second.declared;
}

const PointerState* PointsToState::findPointerState(PointerId ptr) const noexcept {
    const auto it = pointerStates_.find(ptr);
    if (it == pointerStates_.end()) {
        return nullptr;
    }
    return &it->second;
}

PointerState PointsToState::pointerStateOrUndeclared(PointerId ptr) const {
    const auto it = pointerStates_.find(ptr);
    if (it == pointerStates_.end()) {
        return PointerState::makeUndeclared();
    }
    return it->second;
}

bool PointsToState::isLocationLive(MemoryLocationId loc) const noexcept {
    const auto it = locationLiveness_.find(loc);
    return it != locationLiveness_.end() && it->second;
}

bool PointsToState::hasExpiredLocation(MemoryLocationId loc) const noexcept {
    const auto it = locationLiveness_.find(loc);
    return it != locationLiveness_.end() && !it->second;
}

} // namespace rkcc::alias
