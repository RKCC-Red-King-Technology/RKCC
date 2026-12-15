#pragma once

#include "points_to/points_to_set.h"

namespace rkcc::alias {

// Conservative abstract value state of a tracked pointer identity.
// Preserves uncertainty flags independently of concrete target locations so an
// empty points-to set is never silently confused with NoAlias.
struct PointerState {
    PointsToSet locations;
    bool declared = false;
    bool mayBeUninitialized = false;
    bool mayBeNull = false;
    bool mayBeUnknown = false;
    bool mayPointToExpired = false;

    static PointerState makeUndeclared() {
        return PointerState{};
    }

    static PointerState makeUninitialized() {
        PointerState s;
        s.declared = true;
        s.mayBeUninitialized = true;
        return s;
    }

    static PointerState makeSingleton(MemoryLocationId locationId) {
        PointerState s;
        s.declared = true;
        if (locationId == kInvalidMemoryLocationId) {
            s.mayBeUnknown = true;
        } else {
            s.locations.insert(locationId);
        }
        return s;
    }

    static PointerState makeUnknown(MemoryLocationId unknownLocationId = kInvalidMemoryLocationId) {
        PointerState s;
        s.declared = true;
        s.mayBeUnknown = true;
        if (unknownLocationId != kInvalidMemoryLocationId) {
            s.locations.insert(unknownLocationId);
        }
        return s;
    }

    bool hasUncertainty() const noexcept {
        return !declared || mayBeUninitialized || mayBeNull || mayBeUnknown || mayPointToExpired;
    }

    bool isDefinitelyKnownSingleton() const noexcept {
        return declared && !hasUncertainty() && locations.isSingleton();
    }

    void uniteFrom(const PointerState& other) {
        locations.unite(other.locations);
        declared = declared || other.declared;
        mayBeUninitialized = mayBeUninitialized || other.mayBeUninitialized;
        mayBeNull = mayBeNull || other.mayBeNull;
        mayBeUnknown = mayBeUnknown || other.mayBeUnknown;
        mayPointToExpired = mayPointToExpired || other.mayPointToExpired;
    }

    bool operator==(const PointerState& other) const noexcept {
        return locations == other.locations &&
               declared == other.declared &&
               mayBeUninitialized == other.mayBeUninitialized &&
               mayBeNull == other.mayBeNull &&
               mayBeUnknown == other.mayBeUnknown &&
               mayPointToExpired == other.mayPointToExpired;
    }

    bool operator!=(const PointerState& other) const noexcept {
        return !(*this == other);
    }
};

} // namespace rkcc::alias
