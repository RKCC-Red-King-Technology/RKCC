#pragma once

#include <cstddef>
#include <optional>
#include <vector>

namespace rkcc::alias {

struct DisjointSetStats {
    std::size_t nodeCount = 0;
    std::size_t findOperations = 0;
    std::size_t unionAttempts = 0;
    std::size_t successfulUnions = 0;
    std::size_t redundantUnions = 0;
};

// Reusable Union-Find (Disjoint Set Union) over dense 0-based node indices
// using iterative path compression and union by rank.
class DisjointSet {
public:
    DisjointSet() = default;
    explicit DisjointSet(std::size_t nodeCount);

    std::size_t addNode();
    bool isValidNode(std::size_t node) const noexcept;

    std::optional<std::size_t> find(std::size_t node);
    bool unite(std::size_t a, std::size_t b, bool* outValid = nullptr);
    bool connected(std::size_t a, std::size_t b);

    // Returns sorted member indices per equivalence class, with classes
    // sorted canonically by minimum member index (independent of union history).
    std::vector<std::vector<std::size_t>> normalizedClasses();

    std::size_t nodeCount() const noexcept { return parent_.size(); }
    std::size_t classCount() const noexcept { return classCount_; }
    const DisjointSetStats& stats() const noexcept { return stats_; }

private:
    std::vector<std::size_t> parent_;
    std::vector<std::size_t> rank_;
    std::size_t classCount_ = 0;
    DisjointSetStats stats_;

    std::size_t findCompressed(std::size_t node);
};

} // namespace rkcc::alias
