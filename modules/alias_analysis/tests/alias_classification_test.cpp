#include "alias/alias_engine.h"
#include "memory/abstract_memory_model.h"
#include "points_to/points_to_state.h"

#include <iostream>
#include <string>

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

struct TestModelFixture {
    rkcc::alias::AbstractMemoryModel model;
    rkcc::alias::PointsToState ctx;
    rkcc::alias::MemoryLocationId l1 = 0;
    rkcc::alias::MemoryLocationId l2 = 0;
    rkcc::alias::MemoryLocationId l3 = 0;
    rkcc::alias::MemoryLocationId l4 = 0;
    rkcc::alias::MemoryLocationId lUnk = 0;
    rkcc::alias::MemoryLocationId lSum = 0;
    rkcc::alias::MemoryLocationId lNull = 0;

    TestModelFixture() {
        using namespace rkcc::alias;
        l1 = model.registerObject(1, "a", SemanticType::makeInt(), 1, "main", SourceRange{}, ObjectKind::StackScalar);
        l2 = model.registerObject(2, "b", SemanticType::makeInt(), 1, "main", SourceRange{}, ObjectKind::StackScalar);
        l3 = model.registerObject(3, "c", SemanticType::makeInt(), 1, "main", SourceRange{}, ObjectKind::StackScalar);
        l4 = model.registerObject(4, "d", SemanticType::makeInt(), 1, "main", SourceRange{}, ObjectKind::StackScalar);
        lUnk = model.ensureUnknownObject("main");
        lSum = model.registerObject(kInvalidSymbolId, "sum_obj", SemanticType::makeInt(), 1, "main", SourceRange{}, ObjectKind::StackScalar, true);
        lNull = model.registerObject(kInvalidSymbolId, "null_obj", SemanticType::makeError(), 1, "main", SourceRange{}, ObjectKind::Null, true);

        ctx.markLocationLive(l1);
        ctx.markLocationLive(l2);
        ctx.markLocationLive(l3);
        ctx.markLocationLive(l4);
        ctx.markLocationLive(lUnk);
        ctx.markLocationLive(lSum);
        ctx.markLocationLive(lNull);
    }
};

void testConcreteSetsAndMultiTargetRules() {
    ++gCasesRun;
    using namespace rkcc::alias;
    const TestModelFixture fx;
    AliasAnalysis engine;

    const PointerState sL1 = PointerState::makeSingleton(fx.l1);
    const PointerState sL2 = PointerState::makeSingleton(fx.l2);

    // Same known singleton -> MustAlias
    {
        const auto res = engine.classifyPair(sL1, sL1, fx.model, fx.ctx);
        CHECK(res.succeeded());
        CHECK(*res.kind == AliasKind::MustAlias);
        CHECK(res.reason == AliasDecisionReason::SameKnownSingleton);
    }

    // Distinct known singletons -> NoAlias
    {
        const auto r12 = engine.classifyPair(sL1, sL2, fx.model, fx.ctx);
        const auto r21 = engine.classifyPair(sL2, sL1, fx.model, fx.ctx);
        CHECK(r12.succeeded() && r21.succeeded());
        CHECK(*r12.kind == AliasKind::NoAlias);
        CHECK(*r21.kind == AliasKind::NoAlias);
        CHECK(r12.reason == AliasDecisionReason::DisjointKnownSets);
    }

    // Equal multi-target sets {L1, L2} vs {L1, L2} -> MayAlias (NEVER MustAlias)
    PointerState sL12;
    sL12.declared = true;
    sL12.locations.insert(fx.l1);
    sL12.locations.insert(fx.l2);
    {
        const auto res = engine.classifyPair(sL12, sL12, fx.model, fx.ctx);
        CHECK(res.succeeded());
        CHECK(*res.kind == AliasKind::MayAlias);
        CHECK(res.reason == AliasDecisionReason::IdenticalMultiTargetSets);
    }

    // Overlapping multi-target sets {L1, L2} vs {L2, L3} and {L1} vs {L1, L2} -> MayAlias
    PointerState sL23;
    sL23.declared = true;
    sL23.locations.insert(fx.l2);
    sL23.locations.insert(fx.l3);
    {
        const auto overlap = engine.classifyPair(sL12, sL23, fx.model, fx.ctx);
        CHECK(overlap.succeeded() && *overlap.kind == AliasKind::MayAlias);
        CHECK(overlap.reason == AliasDecisionReason::OverlappingTargetSets);

        const auto singleVsMulti = engine.classifyPair(sL1, sL12, fx.model, fx.ctx);
        CHECK(singleVsMulti.succeeded() && *singleVsMulti.kind == AliasKind::MayAlias);
    }

    // Disjoint complete multi-target sets {L1, L2} vs {L3, L4} -> NoAlias
    PointerState sL34;
    sL34.declared = true;
    sL34.locations.insert(fx.l3);
    sL34.locations.insert(fx.l4);
    {
        const auto disjoint = engine.classifyPair(sL12, sL34, fx.model, fx.ctx);
        const auto singleVsDisjoint = engine.classifyPair(sL1, sL34, fx.model, fx.ctx);
        CHECK(disjoint.succeeded() && *disjoint.kind == AliasKind::NoAlias);
        CHECK(singleVsDisjoint.succeeded() && *singleVsDisjoint.kind == AliasKind::NoAlias);
    }
}

void testConservativeUncertaintySummaryAndExpired() {
    ++gCasesRun;
    using namespace rkcc::alias;
    TestModelFixture fx;
    AliasAnalysis engine;

    const PointerState sL1 = PointerState::makeSingleton(fx.l1);
    const PointerState uninit = PointerState::makeUninitialized();
    const PointerState unkFlag = PointerState::makeUnknown();
    const PointerState unkObj = PointerState::makeUnknown(fx.lUnk);

    PointerState emptyKnown;
    emptyKnown.declared = true;

    PointerState reservedNull;
    reservedNull.declared = true;
    reservedNull.mayBeNull = true;

    const PointerState summary = PointerState::makeSingleton(fx.lSum);

    // Uninitialized vs known / uninit / self -> MayAlias
    CHECK(*engine.classifyPair(uninit, sL1, fx.model, fx.ctx).kind == AliasKind::MayAlias);
    CHECK(*engine.classifyPair(sL1, uninit, fx.model, fx.ctx).kind == AliasKind::MayAlias);
    CHECK(*engine.classifyPair(uninit, uninit, fx.model, fx.ctx).kind == AliasKind::MayAlias);

    // Unknown flag & Unknown object -> MayAlias (including self-unknown)
    CHECK(*engine.classifyPair(unkFlag, sL1, fx.model, fx.ctx).kind == AliasKind::MayAlias);
    CHECK(*engine.classifyPair(unkObj, unkObj, fx.model, fx.ctx).kind == AliasKind::MayAlias);
    CHECK(engine.classifyPair(unkObj, sL1, fx.model, fx.ctx).reason == AliasDecisionReason::UnknownTarget);

    // Reserved null uncertainty -> MayAlias
    CHECK(*engine.classifyPair(reservedNull, sL1, fx.model, fx.ctx).kind == AliasKind::MayAlias);
    CHECK(engine.classifyPair(reservedNull, sL1, fx.model, fx.ctx).reason == AliasDecisionReason::ReservedNullTarget);

    // Empty known set -> MayAlias (never NoAlias)
    CHECK(*engine.classifyPair(emptyKnown, sL1, fx.model, fx.ctx).kind == AliasKind::MayAlias);
    CHECK(engine.classifyPair(emptyKnown, sL1, fx.model, fx.ctx).reason == AliasDecisionReason::EmptyKnownSet);

    // Summary object {lSum} vs {lSum} and {lSum} vs {l1} -> MayAlias
    CHECK(*engine.classifyPair(summary, summary, fx.model, fx.ctx).kind == AliasKind::MayAlias);
    CHECK(*engine.classifyPair(summary, sL1, fx.model, fx.ctx).kind == AliasKind::MayAlias);
    CHECK(engine.classifyPair(summary, summary, fx.model, fx.ctx).reason == AliasDecisionReason::SummaryTarget);

    // Expired location -> MayAlias (even when both hold l1)
    fx.ctx.markLocationExpired(fx.l1);
    PointerState expiredP = sL1;
    expiredP.mayPointToExpired = true;
    const auto expRes = engine.classifyPair(expiredP, sL1, fx.model, fx.ctx);
    CHECK(expRes.succeeded() && *expRes.kind == AliasKind::MayAlias);
    CHECK(expRes.reason == AliasDecisionReason::ExpiredTarget);
}

void testInvalidStateInputs() {
    ++gCasesRun;
    using namespace rkcc::alias;
    const TestModelFixture fx;
    AliasAnalysis engine;

    const PointerState undecl = PointerState::makeUndeclared();
    const PointerState sL1 = PointerState::makeSingleton(fx.l1);
    const PointerState badLoc = PointerState::makeSingleton(999);

    const auto inactive = engine.classifyPair(undecl, sL1, fx.model, fx.ctx);
    CHECK(!inactive.succeeded());
    CHECK(inactive.status == AliasQueryStatus::InactivePointer);

    const auto missingLoc = engine.classifyPair(badLoc, sL1, fx.model, fx.ctx);
    CHECK(!missingLoc.succeeded());
    CHECK(missingLoc.status == AliasQueryStatus::InvalidPointer);
}

} // namespace

int main() {
    testConcreteSetsAndMultiTargetRules();
    testConservativeUncertaintySummaryAndExpired();
    testInvalidStateInputs();

    if (gFailures != 0) {
        std::cerr << "alias_classification_test FAILED (" << gFailures << " failures)\n";
        return 1;
    }
    std::cout << "alias_classification_test PASSED (" << gCasesRun << " cases)\n";
    return 0;
}
