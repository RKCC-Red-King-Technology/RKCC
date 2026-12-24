#pragma once

#include "alias_analysis.h"

#include <string>
#include <vector>

namespace rkcc::alias::e2e {

struct ExpectedPointerSpec {
    std::string pointerName;
    std::vector<std::string> targetNames;
    bool expectUninitialized = false;
    bool expectExpired = false;
};

struct ExpectedAliasSpec {
    std::string lhs;
    std::string rhs;
    AliasKind expectedKind = AliasKind::MayAlias;
    // Empty means any valid sound reason; non-empty checks exact reason.
    bool checkReason = false;
    AliasDecisionReason expectedReason = AliasDecisionReason::SameKnownSingleton;
};

struct ExpectedEquivClassSpec {
    std::vector<std::string> pointerNames;
    std::vector<std::string> targetNames;
};

struct AlgorithmExpectation {
    std::vector<ExpectedPointerSpec> pointers;
    std::vector<ExpectedAliasSpec> aliases;
    std::vector<ExpectedEquivClassSpec> equivClasses; // Steensgaard only
};

struct PrimaryCaseSpec {
    std::string testId;
    std::string filename;
    std::string description;
    bool shouldSucceed = true;
    std::string expectedErrorPrefix; // when shouldSucceed == false
    std::vector<std::string> expectedExactTacLines;
    std::vector<std::string> expectedTacSubstrings;
    AlgorithmExpectation sequential;
    AlgorithmExpectation andersen;
    AlgorithmExpectation steensgaard;
};

inline std::vector<PrimaryCaseSpec> buildPrimaryCaseSpecs() {
    using AK = AliasKind;
    using ADR = AliasDecisionReason;

    return {
        PrimaryCaseSpec{
            "CASE-01",
            "case_01_basic_address.cpp",
            "Basic pointer initialization",
            true,
            "",
            {"a = 10", "p = &a", "return 0"},
            {"p = &a"},
            {{{{"p", {"a"}, false, false}}}, {}, {}},
            {{{{"p", {"a"}, false, false}}}, {}, {}},
            {{{{"p", {"a"}, false, false}}}, {}, {{{"p"}, {"a"}}}},
        },
        PrimaryCaseSpec{
            "CASE-02",
            "case_02_must_alias.cpp",
            "MustAlias via direct pointer copy",
            true,
            "",
            {"a = 10", "p = &a", "q = p", "return 0"},
            {"p = &a", "q = p"},
            {
                {{"p", {"a"}, false, false}, {"q", {"a"}, false, false}},
                {{"p", "q", AK::MustAlias, true, ADR::SameKnownSingleton}},
                {},
            },
            {
                {{"p", {"a"}, false, false}, {"q", {"a"}, false, false}},
                {{"p", "q", AK::MustAlias, true, ADR::SameKnownSingleton}},
                {},
            },
            {
                {{"p", {"a"}, false, false}, {"q", {"a"}, false, false}},
                {{"p", "q", AK::MustAlias, true, ADR::SameKnownSingleton}},
                {{{"p", "q"}, {"a"}}},
            },
        },
        PrimaryCaseSpec{
            "CASE-03",
            "case_03_no_alias.cpp",
            "NoAlias with distinct targets",
            true,
            "",
            {"a = 10", "b = 20", "p = &a", "q = &b", "return 0"},
            {},
            {
                {{"p", {"a"}, false, false}, {"q", {"b"}, false, false}},
                {{"p", "q", AK::NoAlias, true, ADR::DisjointKnownSets}},
                {},
            },
            {
                {{"p", {"a"}, false, false}, {"q", {"b"}, false, false}},
                {{"p", "q", AK::NoAlias, true, ADR::DisjointKnownSets}},
                {},
            },
            {
                {{"p", {"a"}, false, false}, {"q", {"b"}, false, false}},
                {{"p", "q", AK::NoAlias, true, ADR::DisjointKnownSets}},
                {{{"p"}, {"a"}}, {{"q"}, {"b"}}},
            },
        },
        PrimaryCaseSpec{
            "CASE-04",
            "case_04_may_alias.cpp",
            "MayAlias with uninitialized pointer",
            true,
            "",
            {},
            {"q = &a"},
            {
                {{"p", {}, true, false}, {"q", {"a"}, false, false}},
                {{"p", "q", AK::MayAlias, true, ADR::UninitializedPointer}},
                {},
            },
            {
                {{"p", {}, true, false}, {"q", {"a"}, false, false}},
                {{"p", "q", AK::MayAlias, true, ADR::UninitializedPointer}},
                {},
            },
            {
                {{"p", {}, true, false}, {"q", {"a"}, false, false}},
                {{"p", "q", AK::MayAlias, true, ADR::UninitializedPointer}},
                {{{"p"}, {}}, {{"q"}, {"a"}}},
            },
        },
        PrimaryCaseSpec{
            "CASE-05",
            "case_05_pointer_copy.cpp",
            "Pointer copy and copy independence",
            true,
            "",
            {"a = 10", "b = 20", "p = &a", "q = p", "q = &b", "return 0"},
            {},
            {
                {{"p", {"a"}, false, false}, {"q", {"b"}, false, false}},
                {{"p", "q", AK::NoAlias, true, ADR::DisjointKnownSets}},
                {},
            },
            {
                {{"p", {"a"}, false, false}, {"q", {"a", "b"}, false, false}},
                {{"p", "q", AK::MayAlias, true, ADR::OverlappingTargetSets}},
                {},
            },
            {
                {{"p", {"a", "b"}, false, false}, {"q", {"a", "b"}, false, false}},
                {{"p", "q", AK::MayAlias, true, ADR::IdenticalMultiTargetSets}},
                {{{"p", "q"}, {"a", "b"}}},
            },
        },
        PrimaryCaseSpec{
            "CASE-06",
            "case_06_reassignment.cpp",
            "Pointer reassignment",
            true,
            "",
            {"a = 10", "b = 20", "p = &a", "q = p", "p = &b", "return 0"},
            {},
            {
                {{"p", {"b"}, false, false}, {"q", {"a"}, false, false}},
                {{"p", "q", AK::NoAlias, true, ADR::DisjointKnownSets}},
                {},
            },
            {
                {{"p", {"a", "b"}, false, false}, {"q", {"a", "b"}, false, false}},
                {{"p", "q", AK::MayAlias, true, ADR::IdenticalMultiTargetSets}},
                {},
            },
            {
                {{"p", {"a", "b"}, false, false}, {"q", {"a", "b"}, false, false}},
                {{"p", "q", AK::MayAlias, true, ADR::IdenticalMultiTargetSets}},
                {{{"p", "q"}, {"a", "b"}}},
            },
        },
        PrimaryCaseSpec{
            "CASE-07",
            "case_07_copy_chain.cpp",
            "Transitive pointer-copy chain",
            true,
            "",
            {"a = 10", "p = &a", "q = p", "r = q", "s = r", "return 0"},
            {},
            {
                {
                    {"p", {"a"}, false, false},
                    {"q", {"a"}, false, false},
                    {"r", {"a"}, false, false},
                    {"s", {"a"}, false, false},
                },
                {
                    {"p", "q", AK::MustAlias, true, ADR::SameKnownSingleton},
                    {"p", "r", AK::MustAlias, true, ADR::SameKnownSingleton},
                    {"p", "s", AK::MustAlias, true, ADR::SameKnownSingleton},
                    {"q", "r", AK::MustAlias, true, ADR::SameKnownSingleton},
                    {"q", "s", AK::MustAlias, true, ADR::SameKnownSingleton},
                    {"r", "s", AK::MustAlias, true, ADR::SameKnownSingleton},
                },
                {},
            },
            {
                {
                    {"p", {"a"}, false, false},
                    {"q", {"a"}, false, false},
                    {"r", {"a"}, false, false},
                    {"s", {"a"}, false, false},
                },
                {
                    {"p", "q", AK::MustAlias, true, ADR::SameKnownSingleton},
                    {"p", "r", AK::MustAlias, true, ADR::SameKnownSingleton},
                    {"p", "s", AK::MustAlias, true, ADR::SameKnownSingleton},
                    {"q", "r", AK::MustAlias, true, ADR::SameKnownSingleton},
                    {"q", "s", AK::MustAlias, true, ADR::SameKnownSingleton},
                    {"r", "s", AK::MustAlias, true, ADR::SameKnownSingleton},
                },
                {},
            },
            {
                {
                    {"p", {"a"}, false, false},
                    {"q", {"a"}, false, false},
                    {"r", {"a"}, false, false},
                    {"s", {"a"}, false, false},
                },
                {
                    {"p", "q", AK::MustAlias, true, ADR::SameKnownSingleton},
                    {"p", "r", AK::MustAlias, true, ADR::SameKnownSingleton},
                    {"p", "s", AK::MustAlias, true, ADR::SameKnownSingleton},
                    {"q", "r", AK::MustAlias, true, ADR::SameKnownSingleton},
                    {"q", "s", AK::MustAlias, true, ADR::SameKnownSingleton},
                    {"r", "s", AK::MustAlias, true, ADR::SameKnownSingleton},
                },
                {{{"p", "q", "r", "s"}, {"a"}}},
            },
        },
        PrimaryCaseSpec{
            "CASE-08",
            "case_08_load_store.cpp",
            "Integer loads and stores",
            true,
            "",
            {
                "a = 10",
                "b = 20",
                "p = &a",
                "q = p",
                "r = &b",
                "*p = 50",
                "t1 = *q",
                "t2 = *r",
                "t3 = t1 + t2",
                "c = t3",
                "return 0",
            },
            {"*p = 50", "t1 = *q", "t2 = *r", "t3 = t1 + t2", "c = t3"},
            {
                {
                    {"p", {"a"}, false, false},
                    {"q", {"a"}, false, false},
                    {"r", {"b"}, false, false},
                },
                {
                    {"p", "q", AK::MustAlias, true, ADR::SameKnownSingleton},
                    {"p", "r", AK::NoAlias, true, ADR::DisjointKnownSets},
                    {"q", "r", AK::NoAlias, true, ADR::DisjointKnownSets},
                },
                {},
            },
            {
                {
                    {"p", {"a"}, false, false},
                    {"q", {"a"}, false, false},
                    {"r", {"b"}, false, false},
                },
                {
                    {"p", "q", AK::MustAlias, true, ADR::SameKnownSingleton},
                    {"p", "r", AK::NoAlias, true, ADR::DisjointKnownSets},
                    {"q", "r", AK::NoAlias, true, ADR::DisjointKnownSets},
                },
                {},
            },
            {
                {
                    {"p", {"a"}, false, false},
                    {"q", {"a"}, false, false},
                    {"r", {"b"}, false, false},
                },
                {
                    {"p", "q", AK::MustAlias, true, ADR::SameKnownSingleton},
                    {"p", "r", AK::NoAlias, true, ADR::DisjointKnownSets},
                    {"q", "r", AK::NoAlias, true, ADR::DisjointKnownSets},
                },
                {{{"p", "q"}, {"a"}}, {{"r"}, {"b"}}},
            },
        },
        PrimaryCaseSpec{
            "CASE-09",
            "case_09_uninitialized.cpp",
            "Uninitialized copy followed by initialization",
            true,
            "",
            {"a = 10", "q = p", "p = &a", "return 0"},
            {},
            {
                {{"p", {"a"}, false, false}, {"q", {}, true, false}},
                {{"p", "q", AK::MayAlias, true, ADR::UninitializedPointer}},
                {},
            },
            {
                {{"p", {"a"}, false, false}, {"q", {"a"}, true, false}},
                {{"p", "q", AK::MayAlias, true, ADR::UninitializedPointer}},
                {},
            },
            {
                {{"p", {"a"}, false, false}, {"q", {"a"}, true, false}},
                {{"p", "q", AK::MayAlias, true, ADR::UninitializedPointer}},
                {{{"p", "q"}, {"a"}}},
            },
        },
        PrimaryCaseSpec{
            "CASE-10",
            "case_10_shadowing.cpp",
            "Nested scopes and variable shadowing",
            true,
            "",
            {},
            {"p = &a", "q = &a"},
            {
                // At LastReachableState in Sequential, only outer 'p' is active; 'q' is checked at its inner scope snapshot.
                {{"p", {"a"}, false, false}},
                {},
                {},
            },
            {
                // Inner 'a' expires when leaving the nested block, so function-wide 'q' carries mayPointToExpired=true.
                {{"p", {"a"}, false, false}, {"q", {"a"}, false, true}},
                {},
                {},
            },
            {
                {{"p", {"a"}, false, false}, {"q", {"a"}, false, true}},
                {},
                {{{"p"}, {"a"}}, {{"q"}, {"a"}}},
            },
        },
        PrimaryCaseSpec{
            "CASE-11",
            "case_11_expired_target.cpp",
            "Expired memory target",
            true,
            "",
            {},
            {"p = &a", "q = &a", "b = 20", "p = &b"},
            {
                {{"p", {"b"}, false, true}, {"q", {"a"}, false, false}},
                {{"p", "q", AK::MayAlias, true, ADR::ExpiredTarget}},
                {},
            },
            {
                {{"p", {"a", "b"}, false, true}, {"q", {"a"}, false, false}},
                {{"p", "q", AK::MayAlias, true, ADR::ExpiredTarget}},
                {},
            },
            {
                {{"p", {"a", "b"}, false, true}, {"q", {"a", "b"}, false, true}},
                {{"p", "q", AK::MayAlias, true, ADR::ExpiredTarget}},
                {{{"p", "q"}, {"a", "b"}}},
            },
        },
        PrimaryCaseSpec{
            "CASE-12",
            "case_12_unreachable.cpp",
            "Unreachable post-return assignment",
            true,
            "",
            {"a = 10", "b = 20", "p = &a", "return 0", "p = &b"},
            {"p = &b"},
            {
                {{"p", {"a"}, false, false}},
                {},
                {},
            },
            {
                {{"p", {"a"}, false, false}},
                {},
                {},
            },
            {
                {{"p", {"a"}, false, false}},
                {},
                {{{"p"}, {"a"}}},
            },
        },
        PrimaryCaseSpec{
            "CASE-13",
            "case_13_cyclic_constraints.cpp",
            "Cyclic pointer-copy constraints",
            true,
            "",
            {"a = 10", "b = 20", "p = &a", "q = &b", "p = q", "q = p", "return 0"},
            {},
            {
                {{"p", {"b"}, false, false}, {"q", {"b"}, false, false}},
                {{"p", "q", AK::MustAlias, true, ADR::SameKnownSingleton}},
                {},
            },
            {
                {{"p", {"a", "b"}, false, false}, {"q", {"a", "b"}, false, false}},
                {{"p", "q", AK::MayAlias, true, ADR::IdenticalMultiTargetSets}},
                {},
            },
            {
                {{"p", {"a", "b"}, false, false}, {"q", {"a", "b"}, false, false}},
                {{"p", "q", AK::MayAlias, true, ADR::IdenticalMultiTargetSets}},
                {{{"p", "q"}, {"a", "b"}}},
            },
        },
        PrimaryCaseSpec{
            "CASE-14",
            "case_14_algorithm_precision.cpp",
            "Three-way algorithm precision divergence",
            true,
            "",
            {"a = 10", "b = 20", "p = &a", "q = &b", "r = p", "r = q", "return 0"},
            {},
            {
                {
                    {"p", {"a"}, false, false},
                    {"q", {"b"}, false, false},
                    {"r", {"b"}, false, false},
                },
                {
                    {"p", "q", AK::NoAlias, true, ADR::DisjointKnownSets},
                    {"p", "r", AK::NoAlias, true, ADR::DisjointKnownSets},
                    {"q", "r", AK::MustAlias, true, ADR::SameKnownSingleton},
                },
                {},
            },
            {
                {
                    {"p", {"a"}, false, false},
                    {"q", {"b"}, false, false},
                    {"r", {"a", "b"}, false, false},
                },
                {
                    {"p", "q", AK::NoAlias, true, ADR::DisjointKnownSets},
                    {"p", "r", AK::MayAlias, true, ADR::OverlappingTargetSets},
                    {"q", "r", AK::MayAlias, true, ADR::OverlappingTargetSets},
                },
                {},
            },
            {
                {
                    {"p", {"a", "b"}, false, false},
                    {"q", {"a", "b"}, false, false},
                    {"r", {"a", "b"}, false, false},
                },
                {
                    {"p", "q", AK::MayAlias, true, ADR::IdenticalMultiTargetSets},
                    {"p", "r", AK::MayAlias, true, ADR::IdenticalMultiTargetSets},
                    {"q", "r", AK::MayAlias, true, ADR::IdenticalMultiTargetSets},
                },
                {{{"p", "q", "r"}, {"a", "b"}}},
            },
        },
        PrimaryCaseSpec{
            "CASE-15",
            "case_15_invalid_input.cpp",
            "Invalid pointer initialization (semantic error)",
            false,
            "SEM-",
            {},
            {},
            {{}, {}, {}},
            {{}, {}, {}},
            {{}, {}, {}},
        },
    };
}

} // namespace rkcc::alias::e2e
