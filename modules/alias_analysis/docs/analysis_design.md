# Analysis Algorithms, Memory Semantics & Alias Classification Design

## 1. Pointer Identity & Conservative State (`src/points_to/`)

- **`PointerId`:** Distinguishes pointer symbols (`Kind::Symbol`) and IR temporaries (`Kind::Temporary`) by numeric IR ID rather than string name.
- **`PointsToSet`:** Sorted, deduplicated `std::vector<MemoryLocationId>` ($O(\log K)$ lookup, $O(K_1 + K_2)$ union/intersection).
- **`PointerState`:** Pairs `PointsToSet locations` with conservative flags (`declared`, `mayBeUninitialized`, `mayBeNull`, `mayBeUnknown`, `mayPointToExpired`). An empty set with `mayBeUninitialized == true` or `mayBeUnknown == true` never implies `NoAlias`.
- **`PointsToState`:** Ordered `std::map<PointerId, PointerState>` plus `locationLiveness_` (`MemoryLocationId -> bool`).

---

## 2. Three Implemented Points-to Solvers

| Property | Sequential (`Default`) | Andersen (`Andersen`) | Steensgaard (`Steensgaard`) |
| --- | --- | --- | --- |
| **Analysis context** | Program-point-sensitive (straight-line) | Function-wide (flow-insensitive) | Function-wide (flow-insensitive) |
| **Main technique** | Forward strong-update transfer state | Directional inclusion constraints | Undirected unification |
| **Data structure** | Value-owned `PointsToState` snapshots | Directed `ConstraintGraph` + FIFO worklist | `DisjointSet` (Union-Find) |
| **Reassignment handling** | Strong replacement (`p = &b` overwrites) | Target accumulation (`PointsTo(src) <= PointsTo(dst)`) | Symmetric class merging (`p <-> dst`) |
| **Program-point queries** | Supported (`Before`/`AfterInstruction`) | Unsupported (`UnsupportedQueryContext`) | Unsupported (`UnsupportedQueryContext`) |
| **Diagnostics** | `PTA-001`..`PTA-008` | `AND-001`..`AND-010` | `STE-001`..`STE-010` |

### 2.1 Sequential Flow-Sensitive Analysis
Executes forward over reachable CFG blocks (`Entry` to `Exit`), updating a `PointsToState` snapshot before and after each instruction:
- `AddressOf(p, a)`: **Strong update** sets `State(p) = {loc(a)}` and clears uncertainty.
- `Copy(q, p)`: Independently copies `PointerState(p)` (including flags) to `q`; safe for self-copy `p = p`.
- `Load(t, p)` / `Store(p, v)` / scalar ops: Access scalar `int` memory without altering `PointsTo(p)` (emits warning `PTA-008` on uncertain dereference).
- `ScopeEnter` / `VariableDeclared` / `ScopeExit`: Expires inner-block locals on scope exit, deactivates exited-scope pointers, and marks surviving outer pointers holding expired objects with `mayPointToExpired = true`. `LastReachableState` captures state after the last reachable instruction (prior to function exit cleanup); post-return unreachable blocks remain unexecuted.

### 2.2 Andersen's Inclusion-Based Analysis (`src/andersen/`)
- **Constraints (`ConstraintBuilder`):** Scans reachable CFG instructions only: `p = &a` emits `{loc(a)} <= PointsTo(p)`; `p = q` emits directed edge `q -> p` (`PointsTo(q) <= PointsTo(p)`). Scalar `int*` loads/stores emit no pointer constraints (deferred until multi-level `int**` support).
- **Solver (`AndersenSolver`):** FIFO worklist deduplicates queued nodes and parallel edges (`ConstraintGraph`), propagating sorted target unions until least fixed point. Bounded monotonically ($F \le P \cdot M$), terminating on cycles (`p = q; q = p;`) and seedless cycles identically regardless of constraint order.
- **Metrics:** `pointerNodes`, `memoryObjects`, `addressOfConstraints`, `copyConstraints`, `uniqueEdges`, `discoveredFacts`, `worklistPops`, `successfulPropagations`, `duplicatePropagations`.

### 2.3 Steensgaard's Unification-Based Analysis (`src/steensgaard/`)
- **Tier-1 Specialization Note:** Because Tier-1 supports only `int` and single-level `int*`, dereferencing yields scalar `int` values rather than `int*` pointers. Therefore, this engine implements a **Steensgaard-style unification specialization** over typed vertices (`PtrTarget(PointerId)` and concrete `StackScalar`/`Sentinel` `Obj(MemoryLocationId)`), rather than full recursive multi-level type unification (`*p = q`, `p = *q`). Pointer storage slots (`StackPointer`) are rejected as concrete pointees (`STE-002`, `STE-008`).
- **`DisjointSet` Solver (`SteensgaardSolver`):** Union-by-rank with iterative (stack-safe) path compression unites `PtrTarget(dst)` with `Obj(target)` on `AddressOf` and `PtrTarget(dst)` with `PtrTarget(src)` symmetrically on `Copy`. Normalizes non-empty pointer equivalence classes `C1..Ck` deterministically by sorted `(pointers, concreteTargets)` independent of constraint order.
- **Complexity & Pipeline Distinction:** While DSU solving alone runs in amortized $O((V + U)\alpha(V))$ time ($V = P + M$, $U = A + C$), full pipeline execution also runs parsing, IR/CFG validation, class sorting ($O(V \log V + P \cdot K_{\max})$), and the shared validity overlay (`PointsToAnalysis`). Do not treat solver operation counters (`unionAttempts`, `successfulUnions`, `redundantUnions`, `findOperations`, `equivalenceClassCount`, `maxClassSize`, `discoveredFacts`) as full end-to-end runtime benchmarks.

### 2.4 Shared Flow-Insensitive Validity Overlay (`src/points_to/flow_insensitive_overlay.h`)
Both `AndersenAnalysis` and `SteensgaardAnalysis` run Sequential `PointsToAnalysis` solely as an auxiliary lifetime/initialization pass:
- Preserves `mayBeUninitialized` from declaration or uninitialized copy (`int *p; int *q = p; p = &a;` -> `q` remains uncertain despite `q->{a}`), marks out-of-scope `pointerActiveAtExit` cleanly, and marks `mayPointToExpired` when any solved target expired before exit—**without** ever overwriting solved inclusion/unification target sets.

---

## 3. Alias Classification Soundness & Precision Comparison

`AliasAnalysis` (`src/alias/alias_engine.cpp`, `AliasValidator`) classifies pairs `(lhs, rhs)` symmetrically:

| Condition | Result | `AliasDecisionReason` |
| --- | --- | --- |
| Either pointer uninitialized (`mayBeUninitialized`) | `MayAlias` | `UninitializedPointer` |
| Either unknown / expired / reserved null / summary / empty known set | `MayAlias` | `UnknownTarget` / `ExpiredTarget` / `ReservedNullTarget` / `SummaryTarget` / `EmptyKnownSet` |
| Same valid live non-summary singleton `{X}` == `{X}` (with definite validity proof) | `MustAlias` | `SameKnownSingleton` |
| Identical multi-target set `{X, Y}` == `{X, Y}` | `MayAlias` | `IdenticalMultiTargetSets` |
| Overlapping distinct sets `{X, Y}` vs `{Y, Z}` | `MayAlias` | `OverlappingTargetSets` |
| Disjoint complete live sets | `NoAlias` | `DisjointKnownSets` |

Invalid, inactive, ambiguous, or unreachable/unsupported context queries return non-`Success` `AliasQueryStatus` with `kind == std::nullopt`. (`AA-006`/`AND-006`/`STE-006` emit `UnsupportedQueryContext` for `BeforeInstruction`/`AfterInstruction` under flow-insensitive modes.)

### Precision Hierarchy & Representative Divergence
Across reachable Tier-1 programs:
$$PointsTo_{\text{SequentialKnown}}(p) \subseteq PointsTo_{\text{Andersen}}(p) \subseteq PointsTo_{\text{Steensgaard}}(p)$$

For `int *p = &a; int *q = &b; int *r = p; r = q;`:
- **Sequential (`LastReachableState`):** `p -> {a}`, `q -> {b}`, `r -> {b}` (`p,q: NoAlias`, `p,r: NoAlias`, `q,r: MustAlias`).
- **Andersen (`q -> r`, `p -> r`):** `p -> {a}`, `q -> {b}`, `r -> {a, b}` (`p,q: NoAlias`, `p,r: MayAlias`, `q,r: MayAlias`).
- **Steensgaard (`C1: {p, q, r} -> {a, b}`):** `p, q, r -> {a, b}` (`p,q`, `p,r`, `q,r` all `MayAlias`).
- Generated TAC is identical across all three engines.
