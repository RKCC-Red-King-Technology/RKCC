#include "steensgaard/disjoint_set.h"

#include <algorithm>
#include <map>
#include <utility>

namespace rkcc::alias {

DisjointSet::DisjointSet(std::size_t nodeCount)
    : parent_(nodeCount), rank_(nodeCount, 0), classCount_(nodeCount) {
    for (std::size_t i = 0; i < nodeCount; ++i) {
        parent_[i] = i;
    }
    stats_.nodeCount = nodeCount;
}

std::size_t DisjointSet::addNode() {
    const std::size_t idx = parent_.size();
    parent_.push_back(idx);
    rank_.push_back(0);
    ++classCount_;
    stats_.nodeCount = parent_.size();
    return idx;
}

bool DisjointSet::isValidNode(std::size_t node) const noexcept {
    return node < parent_.size();
}

std::size_t DisjointSet::findCompressed(std::size_t node) {
    ++stats_.findOperations;
    std::size_t root = node;
    while (parent_[root] != root) {
        root = parent_[root];
    }
    std::size_t curr = node;
    while (parent_[curr] != root) {
        const std::size_t next = parent_[curr];
        parent_[curr] = root;
        curr = next;
    }
    return root;
}

std::optional<std::size_t> DisjointSet::find(std::size_t node) {
    if (!isValidNode(node)) {
        return std::nullopt;
    }
    return findCompressed(node);
}

bool DisjointSet::unite(std::size_t a, std::size_t b, bool* outValid) {
    if (!isValidNode(a) || !isValidNode(b)) {
        if (outValid != nullptr) {
            *outValid = false;
        }
        return false;
    }
    if (outValid != nullptr) {
        *outValid = true;
    }

    ++stats_.unionAttempts;
    const std::size_t rootA = findCompressed(a);
    const std::size_t rootB = findCompressed(b);
    if (rootA == rootB) {
        ++stats_.redundantUnions;
        return false;
    }

    if (rank_[rootA] < rank_[rootB]) {
        parent_[rootA] = rootB;
    } else if (rank_[rootA] > rank_[rootB]) {
        parent_[rootB] = rootA;
    } else {
        parent_[rootB] = rootA;
        ++rank_[rootA];
    }

    --classCount_;
    ++stats_.successfulUnions;
    return true;
}

bool DisjointSet::connected(std::size_t a, std::size_t b) {
    if (!isValidNode(a) || !isValidNode(b)) {
        return false;
    }
    return findCompressed(a) == findCompressed(b);
}

std::vector<std::vector<std::size_t>> DisjointSet::normalizedClasses() {
    std::map<std::size_t, std::vector<std::size_t>> grouped;
    for (std::size_t i = 0; i < parent_.size(); ++i) {
        grouped[findCompressed(i)].push_back(i);
    }

    std::vector<std::vector<std::size_t>> classes;
    classes.reserve(grouped.size());
    for (auto& [root, members] : grouped) {
        (void)root;
        std::sort(members.begin(), members.end());
        classes.push_back(std::move(members));
    }

    std::sort(classes.begin(),
              classes.end(),
              [](const std::vector<std::size_t>& lhs, const std::vector<std::size_t>& rhs) {
                  return lhs.front() < rhs.front();
              });
    return classes;
}

} // namespace rkcc::alias
