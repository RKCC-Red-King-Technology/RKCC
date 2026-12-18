#include "steensgaard/steensgaard_solver.h"

#include "steensgaard/disjoint_set.h"

#include <algorithm>
#include <map>
#include <set>
#include <variant>

namespace rkcc::alias {

namespace {

struct TypedNode {
    bool isPointer = true;
    PointerId pointer;
    MemoryLocationId object = kInvalidMemoryLocationId;
};

} // namespace

SteensgaardSolver::SteensgaardSolver(DiagnosticEngine& diagnostics) noexcept
    : diagnostics_(&diagnostics) {}

bool SteensgaardSolver::solve(const std::vector<PointerId>& seedPointers,
                              const std::vector<MemoryLocationId>& seedObjects,
                              const std::vector<InclusionConstraint>& constraints,
                              const AbstractMemoryModel* memoryModel,
                              SteensgaardSolvedState& outState) const {
    outState = SteensgaardSolvedState{};

    std::set<PointerId> uniquePointers(seedPointers.begin(), seedPointers.end());
    std::set<MemoryLocationId> uniqueObjects(seedObjects.begin(), seedObjects.end());

    for (const InclusionConstraint& c : constraints) {
        if (!c.destination.isValid()) {
            reportError("STE-001", "Unification constraint has invalid destination PointerId", c.range);
            return false;
        }
        uniquePointers.insert(c.destination);

        if (c.kind == ConstraintKind::AddressOf) {
            if (c.targetLocation == kInvalidMemoryLocationId) {
                reportError("STE-002", "AddressOf constraint has invalid MemoryLocationId 0", c.range);
                return false;
            }
            if (memoryModel != nullptr) {
                const AbstractObject* obj = memoryModel->findObject(c.targetLocation);
                if (obj == nullptr || (!obj->isSentinel() && !obj->type.isInt())) {
                    reportError("STE-002",
                                "AddressOf constraint targets missing or non-scalar MemoryLocationId L" +
                                    std::to_string(c.targetLocation),
                                c.range);
                    return false;
                }
            }
            uniqueObjects.insert(c.targetLocation);
        } else {
            if (!c.sourcePointer.isValid()) {
                reportError("STE-001", "Copy constraint has invalid source PointerId", c.range);
                return false;
            }
            uniquePointers.insert(c.sourcePointer);
        }
    }

    for (PointerId ptr : uniquePointers) {
        if (!ptr.isValid()) {
            reportError("STE-001", "Seed pointer set contains invalid PointerId 0");
            return false;
        }
    }
    for (MemoryLocationId loc : uniqueObjects) {
        if (loc == kInvalidMemoryLocationId) {
            reportError("STE-002", "Seed object set contains invalid MemoryLocationId 0");
            return false;
        }
    }

    std::vector<TypedNode> nodes;
    nodes.reserve(uniquePointers.size() + uniqueObjects.size());
    std::map<PointerId, std::size_t> pointerToIndex;
    std::map<MemoryLocationId, std::size_t> objectToIndex;

    // Register all pointer target abstractions first, then concrete target objects,
    // ensuring canonical DSU ordering never depends on insertion order or host pointers.
    for (PointerId ptr : uniquePointers) {
        pointerToIndex[ptr] = nodes.size();
        TypedNode node;
        node.isPointer = true;
        node.pointer = ptr;
        nodes.push_back(node);
    }
    for (MemoryLocationId loc : uniqueObjects) {
        objectToIndex[loc] = nodes.size();
        TypedNode node;
        node.isPointer = false;
        node.object = loc;
        nodes.push_back(node);
    }

    DisjointSet dsu(nodes.size());

    for (const InclusionConstraint& c : constraints) {
        const std::size_t dstIdx = pointerToIndex.at(c.destination);
        if (c.kind == ConstraintKind::AddressOf) {
            ++outState.stats.addressOfConstraints;
            const std::size_t objIdx = objectToIndex.at(c.targetLocation);
            dsu.unite(dstIdx, objIdx);
        } else {
            ++outState.stats.copyConstraints;
            const std::size_t srcIdx = pointerToIndex.at(c.sourcePointer);
            dsu.unite(srcIdx, dstIdx);
        }
    }

    // Build normalized equivalence classes sorted deterministically by canonical content:
    // non-empty pointer/object lists sorted ascending, classes ordered by first pointer then target.
    const auto rawClasses = dsu.normalizedClasses();
    struct RawEquiv {
        std::vector<PointerId> ptrs;
        std::vector<MemoryLocationId> objs;
    };
    std::vector<RawEquiv> collected;
    collected.reserve(rawClasses.size());

    for (const auto& cls : rawClasses) {
        RawEquiv item;
        for (std::size_t idx : cls) {
            if (nodes[idx].isPointer) {
                item.ptrs.push_back(nodes[idx].pointer);
            } else {
                item.objs.push_back(nodes[idx].object);
            }
        }
        std::sort(item.ptrs.begin(), item.ptrs.end());
        std::sort(item.objs.begin(), item.objs.end());
        // Skip isolated concrete scalar objects not referenced by any pointer
        // if no pointer exists in their equivalence class? Keep or track cleanly!
        if (!item.ptrs.empty()) {
            collected.push_back(std::move(item));
        }
    }

    std::sort(collected.begin(),
              collected.end(),
              [](const RawEquiv& lhs, const RawEquiv& rhs) {
                  if (lhs.ptrs.empty() != rhs.ptrs.empty()) {
                      return !lhs.ptrs.empty();
                  }
                  if (!lhs.ptrs.empty() && lhs.ptrs.front() != rhs.ptrs.front()) {
                      return lhs.ptrs.front() < rhs.ptrs.front();
                  }
                  return lhs.objs < rhs.objs;
              });

    std::uint32_t nextClassId = 1;
    for (RawEquiv& item : collected) {
        EquivalenceClassInfo info;
        info.classId = nextClassId++;
        info.pointers = std::move(item.ptrs);
        info.concreteTargets = std::move(item.objs);

        const std::size_t memberCount = info.pointers.size() + info.concreteTargets.size();
        if (memberCount > outState.stats.maxClassSize) {
            outState.stats.maxClassSize = memberCount;
        }

        PointsToSet expanded;
        for (MemoryLocationId loc : info.concreteTargets) {
            expanded.insert(loc);
        }

        for (PointerId ptr : info.pointers) {
            outState.pointerToClassId[ptr] = info.classId;
            outState.expandedPointsToSets[ptr] = expanded;
            outState.stats.discoveredFacts += expanded.size();
        }

        outState.equivalenceClasses.push_back(std::move(info));
    }

    outState.stats.pointerTargetNodes = uniquePointers.size();
    outState.stats.concreteObjectNodes = uniqueObjects.size();
    outState.stats.totalDsuNodes = nodes.size();
    outState.stats.unionAttempts = dsu.stats().unionAttempts;
    outState.stats.successfulUnions = dsu.stats().successfulUnions;
    outState.stats.redundantUnions = dsu.stats().redundantUnions;
    outState.stats.findOperations = dsu.stats().findOperations;
    outState.stats.equivalenceClassCount = outState.equivalenceClasses.size();

    return true;
}

void SteensgaardSolver::reportError(const std::string& code,
                                    const std::string& message,
                                    SourceRange range) const {
    if (diagnostics_ != nullptr) {
        diagnostics_->reportError(code, CompilerPhase::PointsTo, message, range);
    }
}

} // namespace rkcc::alias
