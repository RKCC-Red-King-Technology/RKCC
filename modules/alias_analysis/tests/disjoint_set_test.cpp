#include "steensgaard/disjoint_set.h"

#include <iostream>
#include <vector>

namespace {

int gFailures = 0;
int gCasesRun = 0;

void check(bool condition, const char* expr, int line) {
    if (!condition) {
        std::cerr << "FAIL line " << line << ": " << expr << '\n';
        ++gFailures;
    }
}

#define CHECK(cond) check((cond), #cond, __LINE__)

void testEmptyAndSingleNode() {
    ++gCasesRun;
    rkcc::alias::DisjointSet emptyDsu;
    CHECK(emptyDsu.nodeCount() == 0);
    CHECK(emptyDsu.classCount() == 0);
    CHECK(!emptyDsu.isValidNode(0));
    CHECK(!emptyDsu.find(0).has_value());
    CHECK(!emptyDsu.connected(0, 0));
    bool valid = true;
    CHECK(!emptyDsu.unite(0, 0, &valid));
    CHECK(!valid);
    CHECK(emptyDsu.normalizedClasses().empty());

    rkcc::alias::DisjointSet singleDsu(1);
    CHECK(singleDsu.nodeCount() == 1);
    CHECK(singleDsu.classCount() == 1);
    CHECK(singleDsu.isValidNode(0));
    CHECK(!singleDsu.isValidNode(1));
    CHECK(singleDsu.find(0) == 0);
    CHECK(singleDsu.connected(0, 0));
    valid = false;
    CHECK(!singleDsu.unite(0, 0, &valid));
    CHECK(valid);
    CHECK(singleDsu.stats().redundantUnions == 1);
    CHECK(singleDsu.stats().successfulUnions == 0);
    CHECK(singleDsu.classCount() == 1);
    const auto classes = singleDsu.normalizedClasses();
    CHECK(classes.size() == 1 && classes[0] == std::vector<std::size_t>{0});
}

void testDynamicAddNodeAndOutOfRange() {
    ++gCasesRun;
    rkcc::alias::DisjointSet dsu;
    const std::size_t n0 = dsu.addNode();
    const std::size_t n1 = dsu.addNode();
    const std::size_t n2 = dsu.addNode();
    CHECK(n0 == 0 && n1 == 1 && n2 == 2);
    CHECK(dsu.classCount() == 3);

    bool valid = true;
    CHECK(!dsu.unite(0, 99, &valid));
    CHECK(!valid);
    CHECK(!dsu.find(3).has_value());
    CHECK(!dsu.connected(1, 5));

    CHECK(dsu.unite(n0, n2, &valid));
    CHECK(valid);
    CHECK(dsu.classCount() == 2);
    CHECK(dsu.connected(n0, n2));
    CHECK(!dsu.connected(n0, n1));
}

void testCanonicalNormalizationAndSymmetry() {
    ++gCasesRun;
    rkcc::alias::DisjointSet forward(6);
    CHECK(forward.unite(0, 2));
    CHECK(forward.unite(2, 4));
    CHECK(forward.unite(1, 5));

    rkcc::alias::DisjointSet reverse(6);
    CHECK(reverse.unite(5, 1));
    CHECK(reverse.unite(4, 2));
    CHECK(reverse.unite(2, 0));

    const auto cf = forward.normalizedClasses();
    const auto cr = reverse.normalizedClasses();
    CHECK(cf == cr);
    CHECK(cf.size() == 3);
    CHECK(cf[0] == (std::vector<std::size_t>{0, 2, 4}));
    CHECK(cf[1] == (std::vector<std::size_t>{1, 5}));
    CHECK(cf[2] == (std::vector<std::size_t>{3}));

    CHECK(forward.unite(4, 0) == false);
    CHECK(forward.stats().successfulUnions == 3);
    CHECK(forward.stats().redundantUnions == 1);
    CHECK(forward.stats().unionAttempts == 4);
}

void testDeepChainIterativePathCompression() {
    ++gCasesRun;
    constexpr std::size_t kChainSize = 50000;
    rkcc::alias::DisjointSet dsu(kChainSize);
    for (std::size_t i = 0; i + 1 < kChainSize; ++i) {
        CHECK(dsu.unite(i, i + 1));
    }
    CHECK(dsu.classCount() == 1);

    const auto root0 = dsu.find(0);
    const auto rootEnd = dsu.find(kChainSize - 1);
    CHECK(root0.has_value() && rootEnd.has_value());
    CHECK(*root0 == *rootEnd);
    CHECK(dsu.connected(123, kChainSize - 1));

    const auto classes = dsu.normalizedClasses();
    CHECK(classes.size() == 1);
    CHECK(classes[0].size() == kChainSize);
    CHECK(classes[0].front() == 0);
    CHECK(classes[0].back() == kChainSize - 1);
}

} // namespace

int main() {
    testEmptyAndSingleNode();
    testDynamicAddNodeAndOutOfRange();
    testCanonicalNormalizationAndSymmetry();
    testDeepChainIterativePathCompression();

    if (gFailures != 0) {
        std::cerr << "disjoint_set_test FAILED (" << gFailures << " failures)\n";
        return 1;
    }
    std::cout << "disjoint_set_test PASSED (" << gCasesRun << " cases)\n";
    return 0;
}
