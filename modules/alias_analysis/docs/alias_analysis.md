# Core Alias Analysis Classification — RKCC Alias Analysis Engine

## 1. Overview: Points-to vs. Alias Analysis

**Points-to Analysis** answers *which abstract memory locations a pointer may hold*: $\text{PointsTo}(p) = \{L_1, \dots\}$.

**Alias Analysis** answers whether *two queried pointer expressions may reference the same abstract memory object at a common program point* (`MustAlias`, `MayAlias`, `NoAlias`).

Notice that pointer variables occupy distinct stack storage (`StackPointer` slots such as `L3: p` and `L4: q`). Alias queries compare their **pointee targets**, not whether variables `p` and `q` occupy the same slot.

```mermaid
flowchart LR
    PTA["PointsToAnalysisResult"] --> AA["AliasAnalysis::query / queryByName"]
    AA --> UNCERT{"Any uncertainty?\n(uninit / unknown / expired / null / summary / empty)"}
    UNCERT -- "Yes" --> MAY1["MayAlias"]
    UNCERT -- "No" --> SINGLE{"Same single live\nnon-summary target?"}
    SINGLE -- "Yes" --> MUST["MustAlias"]
    SINGLE -- "No" --> DISJ{"Disjoint target sets?"}
    DISJ -- "Yes" --> NOA["NoAlias"]
    DISJ -- "No" --> MAY2["MayAlias"]
```

---

## 2. Classification Decision Rules (`src/alias/`)

| Left State | Right State | Result | Decision Reason |
| --- | --- | --- | --- |
| Known `{L1}` | Known `{L1}` | `MustAlias` | `SameKnownSingleton` |
| Known `{L1}` | Known `{L2}` | `NoAlias` | `DisjointKnownSets` |
| Known `{L1, L2}` | Known `{L2, L3}` | `MayAlias` | `OverlappingTargetSets` |
| Known `{L1, L2}` | Known `{L1, L2}` | `MayAlias` | `IdenticalMultiTargetSets` |
| Known `{L1, L2}` | Known `{L3, L4}` | `NoAlias` | `DisjointKnownSets` |
| Uninitialized | Any valid state | `MayAlias` | `UninitializedPointer` |
| Unknown (`mayBeUnknown` or `ObjectKind::Unknown`) | Any valid state | `MayAlias` | `UnknownTarget` |
| Expired (`mayPointToExpired` or expired target) | Any valid state | `MayAlias` | `ExpiredTarget` |
| Reserved null uncertainty | Any valid state | `MayAlias` | `ReservedNullTarget` |
| Summary object | Any valid state | `MayAlias` | `SummaryTarget` |
| Empty known set | Any valid state | `MayAlias` | `EmptyKnownSet` |
| Invalid ID / Scalar / Unreachable / Inactive | Any | Non-`Success` (`std::nullopt`) | `AliasQueryStatus` diagnostic |

**Key Soundness Invariants (`AliasValidator`):**
1. Identical non-singleton sets (`{L1, L2}` == `{L1, L2}`) never yield `MustAlias`.
2. Empty sets or uncertain pointers never yield `NoAlias`.
3. Valid alias relations are symmetric (`Alias(p, q) == Alias(q, p)`), while `MayAlias` is not transitive.
4. Summary targets (`isSummary == true`) never prove `MustAlias`.

---

## 3. Program-Point, Lifetime & Unreachable Semantics

- **Selections (`ProgramPointSelection`):**
  - `LastReachableState` (default): state right after the final reachable instruction prior to function-scope teardown (so local bindings are reported faithfully without claiming variables outlive return).
  - `BeforeInstruction` / `AfterInstruction`: exact `InstructionId` snapshot boundaries (`StateBefore(p = &b)` can be `MustAlias` while `StateAfter(p = &b)` becomes `NoAlias`).
- **Unreachable Code:** Querying instructions in unreachable CFG blocks returns `AliasQueryStatus::UnreachableProgramPoint` (`std::nullopt`).
- **Shadowing & Ambiguity:** Identity queries (`PointerId`) distinguish shadowed declarations unambiguously; name-based queries check lexical visibility and return `AliasQueryStatus::AmbiguousSymbol` or `InactivePointer` when a name cannot resolve uniquely.

---

## 4. Complexity

For $N$ instructions, $P$ tracked pointers, $M$ abstract objects, and target sets of size $K_1, K_2$:
- **State / Object Lookups:** $O(\log P)$ pointer-state lookup, $O(1)$ average memory-object lookup.
- **Target Validation & Classification:** $O(K_1 + K_2)$ (`std::vector` sorted intersection scan).
- **Single Alias Query (`AliasAnalysis::query`):** $O(\log P + K_1 + K_2)$ (or $O(\log N)$ / linear snapshot scan if looking up arbitrary `InstructionId`; $O(N)$ snapshot search).
- **Pairwise Reporting (`buildPairwiseReport`):** Generates $\frac{P(P - 1)}{2}$ unique unordered pairs on demand in $O(P^2 \cdot (\log P + K_{\max}))$ total time (never run eagerly unless requested).

---

## 5. Limitations & Next Extensions

Supports Tier-1 straight-line `int` and `int*` locals only. Flow-insensitive solvers (Andersen/Steensgaard, Phases 10–11), general branching/loop fixed-point joins (Phase 12), multi-level pointers / `nullptr` / structs / heap objects (Phase 13), and interprocedural calls (Phase 14) are planned for subsequent phases.
