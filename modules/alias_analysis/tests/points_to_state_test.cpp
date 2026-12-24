#include "ir/ir_operand.h"
#include "points_to/pointer_state.h"
#include "points_to/points_to_set.h"
#include "points_to/points_to_state.h"

#include <iostream>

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

void testPointsToSetOperations() {
    ++gCasesRun;
    using namespace rkcc::alias;

    PointsToSet s1;
    CHECK(s1.empty());
    CHECK(!s1.insert(kInvalidMemoryLocationId));
    CHECK(s1.insert(3));
    CHECK(s1.insert(1));
    CHECK(!s1.insert(3)); // duplicate ignored
    CHECK(s1.insert(2));
    CHECK(s1.size() == 3);
    CHECK(s1.elements()[0] == 1 && s1.elements()[1] == 2 && s1.elements()[2] == 3);
    CHECK(s1.contains(2));
    CHECK(!s1.contains(4));

    PointsToSet single = PointsToSet::singleton(2);
    CHECK(single.isSingleton());
    CHECK(single.singletonLocation() == 2);
    CHECK(s1.intersects(single));

    PointsToSet disjoint = PointsToSet::singleton(9);
    CHECK(!s1.intersects(disjoint));
    CHECK(single.unite(disjoint));
    CHECK(single.size() == 2);
    CHECK(!single.unite(disjoint));
}

void testPointerStateAndUncertainty() {
    ++gCasesRun;
    using namespace rkcc::alias;

    const PointerState undecl = PointerState::makeUndeclared();
    CHECK(!undecl.declared);
    CHECK(undecl.hasUncertainty());
    CHECK(!undecl.isDefinitelyKnownSingleton());

    const PointerState uninit = PointerState::makeUninitialized();
    CHECK(uninit.declared);
    CHECK(uninit.mayBeUninitialized);
    CHECK(uninit.locations.empty());
    CHECK(uninit.hasUncertainty());
    CHECK(!uninit.isDefinitelyKnownSingleton());

    const PointerState unk = PointerState::makeUnknown();
    CHECK(unk.mayBeUnknown);
    CHECK(unk != uninit);

    const PointerState single = PointerState::makeSingleton(1);
    CHECK(single.isDefinitelyKnownSingleton());
    CHECK(!single.hasUncertainty());

    PointerState joined = single;
    joined.uniteFrom(uninit);
    CHECK(joined.locations.contains(1));
    CHECK(joined.mayBeUninitialized);
    CHECK(!joined.isDefinitelyKnownSingleton());
}

void testPointerIdAndStateIsolation() {
    ++gCasesRun;
    using namespace rkcc::alias;

    const PointerId sym1 = PointerId::fromSymbol(1);
    const PointerId tmp1 = PointerId::fromTemporary(1);
    CHECK(sym1 != tmp1);
    CHECK(sym1.isSymbol() && !sym1.isTemporary());
    CHECK(tmp1.isTemporary() && !tmp1.isSymbol());

    CHECK(!PointerId::fromOperand(IROperand::makeConstant(5)).has_value());
    CHECK(!PointerId::fromOperand(IROperand::makeSymbol(1, SemanticType::makeInt())).has_value());
    CHECK(PointerId::fromOperand(IROperand::makeSymbol(2, SemanticType::makeIntPointer())) == sym1 ? false : true);
    CHECK(PointerId::fromOperand(IROperand::makeSymbol(1, SemanticType::makeIntPointer())) == sym1);
    CHECK(PointerId::fromOperand(IROperand::makeTemporary(1, SemanticType::makeIntPointer())) == tmp1);

    PointsToState state;
    const PointerId p = PointerId::fromSymbol(10);
    const PointerId q = PointerId::fromSymbol(11);
    state.markLocationLive(1);
    state.markLocationLive(2);
    state.setDeclaredUninitialized(p);
    CHECK(state.isDeclared(p));
    CHECK(state.findPointerState(p)->mayBeUninitialized);
    CHECK(state.pointerStateOrUndeclared(q).declared == false);

    // Strong update replaces target
    state.assignState(p, PointerState::makeSingleton(1));
    const PointsToState snapshot1 = state;
    state.assignState(p, PointerState::makeSingleton(2));
    CHECK(snapshot1.findPointerState(p)->locations.singletonLocation() == 1);
    CHECK(state.findPointerState(p)->locations.singletonLocation() == 2);

    // Expiring a target marks active pointers pointing to it
    state.markLocationExpired(2);
    CHECK(state.hasExpiredLocation(2));
    CHECK(!state.isLocationLive(2));
    CHECK(state.findPointerState(p)->mayPointToExpired);

    // Self-copy and deactivation
    state.assignState(p, *state.findPointerState(p));
    CHECK(state.findPointerState(p)->mayPointToExpired);
    state.deactivatePointer(p);
    CHECK(!state.isDeclared(p));
}

} // namespace

int main() {
    testPointsToSetOperations();
    testPointerStateAndUncertainty();
    testPointerIdAndStateIsolation();

    if (gFailures != 0) {
        std::cerr << "points_to_state_test FAILED (" << gFailures << " failures)\n";
        return 1;
    }
    std::cout << "points_to_state_test PASSED (" << gCasesRun << " cases)\n";
    return 0;
}
