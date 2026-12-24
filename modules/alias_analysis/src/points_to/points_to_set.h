#pragma once

#include "memory/memory_location.h"

#include <algorithm>
#include <cstddef>
#include <vector>

namespace rkcc::alias {

// Sorted, deduplicated deterministic set of abstract MemoryLocationIds.
// Time complexities (K = set size):
// - contains():   O(log K) via binary search
// - insert():     O(log K) search + O(K) shift on new element
// - unite/inter:  O(K1 + K2) sorted two-pointer merge/scan
// Space complexity: O(K) contiguous uint32_t vector.
class PointsToSet {
public:
    PointsToSet() = default;

    static PointsToSet singleton(MemoryLocationId id) {
        PointsToSet set;
        set.insert(id);
        return set;
    }

    bool insert(MemoryLocationId id) {
        if (id == kInvalidMemoryLocationId) {
            return false;
        }
        const auto it = std::lower_bound(locations_.begin(), locations_.end(), id);
        if (it != locations_.end() && *it == id) {
            return false;
        }
        locations_.insert(it, id);
        return true;
    }

    bool contains(MemoryLocationId id) const noexcept {
        if (id == kInvalidMemoryLocationId) {
            return false;
        }
        return std::binary_search(locations_.begin(), locations_.end(), id);
    }

    bool unite(const PointsToSet& other) {
        if (other.empty()) {
            return false;
        }
        std::vector<MemoryLocationId> merged;
        merged.reserve(locations_.size() + other.locations_.size());
        std::set_union(locations_.begin(),
                       locations_.end(),
                       other.locations_.begin(),
                       other.locations_.end(),
                       std::back_inserter(merged));
        const bool changed = merged.size() != locations_.size();
        locations_ = std::move(merged);
        return changed;
    }

    bool intersects(const PointsToSet& other) const noexcept {
        std::size_t i = 0;
        std::size_t j = 0;
        while (i < locations_.size() && j < other.locations_.size()) {
            if (locations_[i] == other.locations_[j]) {
                return true;
            }
            if (locations_[i] < other.locations_[j]) {
                ++i;
            } else {
                ++j;
            }
        }
        return false;
    }

    void clear() noexcept { locations_.clear(); }
    bool empty() const noexcept { return locations_.empty(); }
    std::size_t size() const noexcept { return locations_.size(); }
    bool isSingleton() const noexcept { return locations_.size() == 1; }

    MemoryLocationId singletonLocation() const noexcept {
        return isSingleton() ? locations_.front() : kInvalidMemoryLocationId;
    }

    const std::vector<MemoryLocationId>& elements() const noexcept { return locations_; }

    bool operator==(const PointsToSet& other) const noexcept {
        return locations_ == other.locations_;
    }

    bool operator!=(const PointsToSet& other) const noexcept {
        return !(*this == other);
    }

private:
    std::vector<MemoryLocationId> locations_;
};

} // namespace rkcc::alias
