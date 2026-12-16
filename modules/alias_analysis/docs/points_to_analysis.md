# Straight-Line Points-to Analysis — RKCC Alias Analysis Engine

## 1. Purpose and Pipeline Position

Points-to Analysis computes, at every reachable `ProgramPoint` of a validated straight-line CFG, which abstract memory locations (`MemoryLocationId`) each pointer variable may reference and what conservative uncertainty applies.

```mermaid
flowchart LR
    IR["Validated IRProgram"] --> CFG["Validated ControlFlowGraph"]
    IR --> MEM["MemoryModelBuilder"]
    MEM --> AMM["AbstractMemoryModel"]
    CFG --> PTA["PointsToAnalysis"]
    AMM --> PTA
    PTA --> VAL["PointsToValidator"]
    VAL --> RES["PointsToAnalysisResult / PointsToPrinter"]
    RES --> FUT["Future Phase 9 Alias Classification"]
```

---

## 2. State Representation (`src/points_to/`)

### 2.1 `PointerId`

Separates pointer-valued symbols (`PointerId::Kind::Symbol`) and pointer-valued temporaries (`PointerId::Kind::Temporary`) by typed IR identity rather than display name strings. Scalar `int` operands and integer constants are excluded.

### 2.2 `PointsToSet` and `PointerState`

- `PointsToSet` stores a sorted, deduplicated `std::vector<MemoryLocationId>`:
  - `contains()`: $O(\log K)$ binary search
  - `insert()`: $O(\log K)$ search + $O(K)$ shift
  - `unite()` / `intersects()`: $O(K_1 + K_2)$
- `PointerState` pairs `PointsToSet locations` with explicit uncertainty flags:
  - `declared`
  - `mayBeUninitialized`
  - `mayBeNull` (reserved for future `nullptr` support)
  - `mayBeUnknown`
  - `mayPointToExpired`

An empty `locations` set with `mayBeUninitialized == true` or `mayBeUnknown == true` is **not** equivalent to an empty known target or future `NoAlias`.

### 2.3 `PointsToState` & Value-Owned Snapshots

`PointsToState` maps `PointerId -> PointerState` via ordered `std::map` ($O(\log P)$ lookup, deterministic iteration) and tracks `locationLiveness_` (`MemoryLocationId -> bool`). Each instruction boundary stores full value-owned `before` and `after` snapshots in `FunctionPointsToResult` so historical queries remain immutable after later reassignments.

---

## 3. Straight-Line Transfer Functions & Scope Events

For each reachable basic block from CFG `Entry` to `Exit`:

1. **Pre-instruction boundary (`IRScopeEvent` at `instructionIndex == pp`):**
   - `ScopeEnter`: pushes lexical scope onto active scope stack.
   - `VariableDeclared`: marks `AbstractObject` live; initializes pointer declarations as `{ } [uninitialized]`.
   - `ScopeExit`: expires inner scope objects (`locationLiveness_[loc] = false`), deactivates pointers belonging to the exited scope, and marks any surviving outer pointer referencing an expired object with `mayPointToExpired = true` (retaining historical target identity).
2. **`AddressOf(p, a)`:** **Strong update** setting `State(p) = { loc(a) }` with uncertainty cleared (unless `loc(a)` is already expired). Sequential `p = &a; p = &b;` yields `{loc(b)}`, not `{loc(a), loc(b)}`.
3. **`Copy(q, p)` (pointer):** Copies `PointerState(p)` independently to `State(q)` including uncertainty flags (`q = p; p = &b;` leaves `q -> {loc(a)}`). Safe for self-copy `p = p`.
4. **`Assign` / scalar `Copy` / `BinaryOp` / `UnaryOp`:** Scalar arithmetic preserves all pointer points-to sets unchanged.
5. **`Load(t, p)` and `Store(p, v)` (`int*`):** Reading/writing an `int` through `*p` does not modify `PointsTo(p)` (conservatively warns `PTA-008` if `p` has uncertainty).
6. **`Return` and Unreachable Blocks:** Traversal follows `ReturnToExit` edges directly to `Exit`. Post-return unreachable CFG blocks are not executed (`reachable == false` snapshots remain empty). `lastReachableState` records pointer relationships immediately after the last reachable instruction (before function exit cleanup), while `exitState` captures lifetime expiration at CFG `Exit`.

---

## 4. Validation and Diagnostics

`PointsToValidator` enforces invariants across `AbstractMemoryModel`, `PointsToState`, `ProgramPointState`, and IR/CFG correspondence, reporting under `CompilerPhase::PointsTo`:
- `PTA-001` / `PTA-002`: failed CFG or invalid IR input.
- `PTA-003`: IR/CFG function count or structural correspondence mismatch.
- `PTA-004`: unsupported branching or cyclic CFG (`successors.size() > 1`, non-Exit merge, or cycle).
- `PTA-005`: unsupported non-scalar arithmetic or invalid pointer operand types.
- `PTA-006` / `PTA-008`: conservative warnings when copying/dereferencing undeclared or uncertain pointers.
- `PTA-007`: malformed/out-of-order `IRScopeEvent`.
- `PTA-009`..`PTA-014`: snapshot misalignment, memory model corruption, unreachable instruction execution, invalid `PointerId`, invalid/non-int targets, or inconsistent uncertainty flags.

---

## 5. Complexity Summary

Let $N$ = reachable instructions, $P$ = tracked pointers, $M$ = abstract objects, $K$ = max points-to set size, $B$ = CFG blocks, $E$ = CFG edges, $S$ = scope events:
- **Memory model construction:** $O(M \log M)$
- **Per-instruction `AddressOf` / `Copy`:** $O(\log P + K)$
- **Scope-exit lifetime update:** $O(M_{\text{scope}} \cdot (P \cdot \log K + \log M))$ across surviving active pointers
- **Snapshot copy at instruction boundary:** $O(P \cdot (K + 1) + M)$ because both `pointerStates_` and `locationLiveness_` maps are value-copied per `before`/`after` snapshot
- **Total straight-line analysis time:** $O(M \log M + B + E + S + N \cdot (P \cdot (K + 1) + M))$ plus scope-expiration scans
- **Total snapshot storage:** $O(N \cdot (P \cdot (K + 1) + M))$ across $N$ reachable instruction snapshots, alongside base `AbstractMemoryModel` storage

---

## 6. Current Limitations vs. Future Phases

- Supports sequential flow-aware straight-line analysis over Tier-1 `int` and `int*` locals only.
- General CFG joins/loops fixed-point solvers (Phase 12), Andersen/Steensgaard whole-program solvers (Phases 10–11), `MustAlias`/`MayAlias`/`NoAlias` classification and `include/alias_analysis.h` (Phase 9), and multi-level pointers / `nullptr` / heap objects (Phase 13) remain unimplemented and reserved for subsequent phases.
