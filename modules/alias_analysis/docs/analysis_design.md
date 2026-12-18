# Memory Model, Points-to Analysis, and Alias Analysis Design

## 1. Abstract Memory Model

Static Alias Analysis cannot depend on runtime memory addresses (`0x7ffd...`). Instead, it models storage using **abstract memory locations**:

- **Variable Storage vs. Pointer Value vs. Pointee Object:**
  A pointer variable `p` occupies its own stack storage location (`loc(p)`), holds a pointer value (a set of abstract target locations), and dereferencing `*p` accesses the pointee location(s) in `PointsTo(p)`.
- **Core Model Types:**
  - `MemoryLocationId` (`uint32_t`): Stable ID for each addressable abstract object.
  - `AbstractObject`: Records `MemoryLocationId id`, `SymbolId ownerSymbol`, `ObjectKind` (`StackScalar`, `StackPointer`, `Unknown`, `Null`), and `bool isSummary` (`false` for unique local variables in Tier 1; `true` for future heap allocation sites, arrays, or loop-allocated objects representing multiple runtime instances).
  - `PointsToSet`: Ordered, deduplicated set of `MemoryLocationId`s plus explicit lattice flags (`mayBeUninitialized`, `mayBeNull`, `mayBeUnknown`).

### 1.1 Tier 1 Object Representations
- **Local variables (`int a`, `int *p`):** Each declaration creates a unique, non-summary (`isSummary == false`) `AbstractObject` bound to its `SymbolId`.
- **Uninitialized pointers (`int *p;`):** Tracked explicitly with `mayBeUninitialized = true` and empty concrete target set until assigned.
- **Unknown targets (`UnknownMemory`):** Conservative sentinel location used when a pointer originates from unsupported or opaque operations (e.g., future external parameters/casts).

---

## 2. Points-to Analysis Design

### 2.1 Initial Strategy (Phase 8–9): Sequential Straight-Line Flow-Sensitive Analysis
For Tier 1 straight-line code inside a single basic block, the engine executes a forward sequential pass updating a `PointsToState` (`SymbolId -> PointsToSet`) at every `ProgramPoint` (`InstructionId`):

| IR Instruction | Transfer Function (`PointsToState'` update) | Explanation |
| --- | --- | --- |
| `Assign(a, const)` (scalar) | No change to pointer points-to sets | Scalar arithmetic does not create valid addresses in Tier 1 |
| `AddressOf(p, a)` | **Strong update:** `PointsTo(p) = { loc(a) }` (clears `uninitialized`/`unknown`) | `p` is a unique local variable definitely overwritten with `&a` |
| `Copy(q, p)` | **Strong update:** `PointsTo(q) = PointsTo(p)` (including flags) | `q` receives `p`'s abstract target set and uncertainty flags |
| `Load(t, p)` | Scalar load (`int` in Tier 1): no pointer target change | Reading `*p` produces an `int`, not an `int*` (multi-level pointers await Phase 13) |
| `Store(p, v)` | **No change to `PointsTo(p)`** | `*p = 50` modifies the *contents* of `a`, not which address `p` holds |

### 2.2 Pointer Reassignment (Flow-Sensitive vs. Flow-Insensitive)
Consider:
```cpp
int *p = &a;
int *q = p;
p = &b;
```
- **Sequential Flow-Sensitive (Initial):** After `p = &b;`, a **strong update** overwrites `PointsTo(p) = { loc(b) }`, while `PointsTo(q)` remains `{ loc(a) }`. At the end of `main`, `*p` and `*q` are `NoAlias`.
- **Flow-Insensitive (Andersen/Steensgaard):** Ignores statement order, accumulating `PointsTo(p) = { loc(a), loc(b) }` and `PointsTo(q) = { loc(a), loc(b) }`, yielding `MayAlias`.

### 2.3 Implemented & Future Solver Extensions
- **Andersen's Analysis (Implemented — Phase 10):** Flow-insensitive, inclusion-based (`PointsTo(q) ⊆ PointsTo(p)`), worklist fixed-point solver over extracted Tier-1 constraints (`src/andersen/`), selectable via `AnalysisAlgorithm::Andersen`. Complex multi-level pointer load/store constraints (`*p = q`, `p = *q`) remain deferred until `int**` support is added.
- **Steensgaard's Analysis (Implemented — Phase 11):** Flow-insensitive, unification-based (`DisjointSet` over pointer equivalence classes `C1..Ck` and concrete scalar objects), near-linear $O((V + U) \cdot \alpha(V))$ solver complexity (`src/steensgaard/`), selectable via `AnalysisAlgorithm::Steensgaard`, lower precision ($Andersen(p) \subseteq Steensgaard(p)$).
- **General CFG Flow-Sensitive (Deferred Extension):** Per-block `IN`/`OUT` states with set-union `JOIN` at CFG merges, **weak updates** when writing through non-singleton/summary pointers, and worklist fixed-point iteration over loops.

---

## 3. Alias Analysis Semantics and Correctness Rules

Alias queries ask whether two pointer expressions `*p` and `*q` (or memory references) at a given `ProgramPoint` can refer to overlapping memory locations — **not** whether variables `p` and `q` themselves share stack storage.

### 3.1 Classification Definitions
- **`MustAlias`:** Two valid queried references definitely access the exact same single concrete memory location at the queried program point.
- **`MayAlias`:** Two references might refer to overlapping memory, or uncertainty prevents proving either `MustAlias` or `NoAlias`.
- **`NoAlias`:** Two valid references are proven to refer to strictly disjoint memory locations.
*(Fine-grained `PartialAlias` for struct fields/sub-ranges is deferred to Phase 13.)*

### 3.2 Mandatory Correctness Rules (Soundness Invariants)
1. **Conservative Unknowns:** Any pointer with `mayBeUnknown == true` or containing `UnknownMemory` must return `MayAlias` against any other pointer (never `NoAlias`).
2. **Never Equate Non-Singleton Sets to `MustAlias`:** If `PointsTo(p) == PointsTo(q) == {a, b}`, the classification is **`MayAlias`**, never `MustAlias` (at runtime `p` could hold `&a` while `q` holds `&b`).
3. **Singleton Proof for `MustAlias`:** `MustAlias` requires `PointsTo(p) == PointsTo(q) == {X}` where `X` is a **unique, non-summary** (`!X.isSummary`) valid object and neither pointer is `mayBeUnknown`/`mayBeUninitialized`/`mayBeNull`.
4. **Disjoint Proof for `NoAlias`:** `NoAlias` requires non-empty concrete sets `PointsTo(p) ∩ PointsTo(q) == ∅` with **no** `UnknownMemory` and complete, sound overapproximation.
5. **Empty / Uninitialized / Null Sets Are Not `NoAlias`:** An uninitialized pointer (`PointsTo(p) == ∅, mayBeUninitialized == true`) has undefined runtime target and **must** classify conservatively as `MayAlias` (never `NoAlias`), accompanied by a diagnostic warning/note.
6. **Program-Point Sensitivity:** Queries must evaluate against the state at the specified `ProgramPoint` (or end-of-function default).
7. **No Unsound Optimization:** Optimization passes (Phase 16) may assume equality only on `MustAlias` and non-interference only on `NoAlias`.

### 3.3 Decision Table

| `PointsTo(p)` | `PointsTo(q)` | Flags (`Unknown`/`Uninit`) | Classification | Rationale |
| --- | --- | --- | --- | --- |
| `{a}` | `{a}` | None (`a` non-summary) | `MustAlias` | Both definitely point to unique stack object `a` |
| `{a}` | `{b}` | None | `NoAlias` | Disjoint, complete, sound singleton sets |
| `{a, b}` | `{a, b}` | None | `MayAlias` | Non-singleton sets may hold different targets at runtime |
| `{a, b}` | `{b}` | None | `MayAlias` | Non-empty intersection `{b}` |
| `{a}` | `{Unknown}` | `q` unknown | `MayAlias` | Conservative overapproximation |
| `{a}` | `∅` | `q` uninitialized | `MayAlias` | Uninitialized pointer target is indeterminate |
| `{summary_obj}` | `{summary_obj}` | `isSummary == true` | `MayAlias` | Summary node can represent multiple runtime instances |

### 3.4 Illustrative Scenarios
1. **Basic:** `int *p = &a; int *q = p; int *r = &b;` → `p->{a}, q->{a}, r->{b}` ⇒ `(p, q): MustAlias`, `(p, r): NoAlias`, `(q, r): NoAlias`.
2. **After Reassignment:** `p = &b;` → `p->{b}, q->{a}, r->{b}` ⇒ `(p, q): NoAlias`, `(p, r): MustAlias`, `(q, r): NoAlias`.
3. **Future CFG Join (`if/else`):** If `p` gets `&a` in `then` and `&b` in `else`, at merge `PointsTo(p) = {a, b}`. If `q = &a`, then `(p, q): MayAlias`.
