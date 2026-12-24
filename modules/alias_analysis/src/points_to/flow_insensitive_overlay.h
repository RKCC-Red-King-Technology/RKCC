#pragma once

#include "memory/abstract_memory_model.h"
#include "points_to/points_to_result.h"

#include <map>

namespace rkcc::alias::detail {

// Overlays reachable initialization, scope-exit activity, and expired-object
// uncertainty evidence from Sequential PointsToAnalysis onto any flow-insensitive
// pointer -> PointsToSet map without overwriting its solved target sets.
inline void applyFlowInsensitiveValidityOverlay(
    const FunctionPointsToResult& seqValidity,
    const std::map<PointerId, PointsToSet>& solvedSets,
    PointsToState& outFunctionWideState,
    std::map<PointerId, bool>& outPointerActiveAtExit,
    std::map<PointerId, bool>& outPointerHasDefiniteValidity) {
    for (const auto& [locId, live] : seqValidity.lastReachableState.locationLiveness()) {
        if (live) {
            outFunctionWideState.markLocationLive(locId);
        } else {
            outFunctionWideState.markLocationExpired(locId);
        }
    }

    for (const auto& [ptr, solvedSet] : solvedSets) {
        PointerState combined;
        combined.declared = true;
        combined.locations = solvedSet;

        const PointerState* seqEndState = seqValidity.lastReachableState.findPointerState(ptr);
        const bool activeAtExit = (seqEndState != nullptr);
        outPointerActiveAtExit[ptr] = activeAtExit;

        bool sawUncertainAssignment = false;
        bool sawUninitializedAtEnd = false;
        bool sawUnknown = false;
        bool sawNull = false;
        bool sawExpired = false;

        if (seqEndState != nullptr) {
            sawUninitializedAtEnd = seqEndState->mayBeUninitialized;
            sawUnknown = seqEndState->mayBeUnknown;
            sawNull = seqEndState->mayBeNull;
            sawExpired = seqEndState->mayPointToExpired;
        }

        for (const ProgramPointState& snap : seqValidity.snapshots) {
            if (!snap.reachable) {
                continue;
            }
            const PointerState* afterPtr = snap.after.findPointerState(ptr);
            if (afterPtr == nullptr) {
                continue;
            }
            const PointerState* beforePtr = snap.before.findPointerState(ptr);
            const bool changedHere = (beforePtr == nullptr || *beforePtr != *afterPtr);
            if (changedHere && afterPtr->hasUncertainty()) {
                sawUncertainAssignment = true;
                sawUnknown = sawUnknown || afterPtr->mayBeUnknown;
                sawNull = sawNull || afterPtr->mayBeNull;
                sawExpired = sawExpired || afterPtr->mayPointToExpired;
            }
        }

        for (MemoryLocationId locId : solvedSet.elements()) {
            if (outFunctionWideState.hasExpiredLocation(locId)) {
                sawExpired = true;
            }
        }

        combined.mayBeUninitialized = sawUninitializedAtEnd || sawUncertainAssignment;
        combined.mayBeUnknown = sawUnknown;
        combined.mayBeNull = sawNull;
        combined.mayPointToExpired = sawExpired;

        outPointerHasDefiniteValidity[ptr] =
            activeAtExit && !combined.hasUncertainty() && !solvedSet.empty();
        outFunctionWideState.assignState(ptr, combined);
    }
}

} // namespace rkcc::alias::detail
