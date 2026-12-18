# Steensgaard's Unification-Based Points-to Analysis — RKCC Alias Analysis Engine

## 1. Purpose and Overview

**Steensgaard's Analysis** (`AnalysisAlgorithm::Steensgaard`) is a flow-insensitive, unification-based points-to analysis implemented over the RKCC Tier-1 IR and Control Flow Graph (`int` and `int*` locals). Whereas sequential analysis tracks statement-order strong updates and Andersen's analysis solves directional set-inclusion constraints ($PointsTo(q) \subseteq PointsTo(p)$), Steensgaard models pointer relationships as **undirected equivalence classes** ($PointsTo(p) = PointsTo(q)$) solved via Disjoint Set Union (Union-Find).

### 1.1 Tier-1 Specialization vs. Classical Recursive Steensgaard

Classical Steensgaard points-to analysis models multi-level pointers, structures, and indirect loads/stores (`*p = q`, `p = *q`) using recursive type unification (joining pointed-to location types transitively through dereference types). Because RKCC's current Tier-1 language subset restricts variables to scalar `int` and single-level `int*` pointers, dereferencing `*p` only yields scalar `int` values rather than `int*` addresses. Therefore, this engine implements a **Steensgaard-style unification specialization** tailored cleanly to Tier-1 `int`/`int*` without introducing artificial pointer-to-pointer syntax or fabricating future multi-level type variables:

- **Typed DSU Universe:** Distinct `PtrTarget(PointerId)` nodes and concrete scalar `Obj(MemoryLocationId)` nodes (`StackScalar` targets only — pointer storage slots are never placed into target sets).
- **Address-of (`p = &a`):** Unites `PtrTarget(p)` with `Obj(loc(a))`.
- **Pointer Copy (`p = q`):** Unites `PtrTarget(p)` with `PtrTarget(q)` symmetrically (`union(p, q)`), collapsing directionality.
- **Scalar Dereferences (`*p = 50;`, `int x = *p;`):** Access scalar `int` storage and do not create pointer-level edges.
- **Post-Return Unreachable Code:** Reachable CFG instructions only (`ConstraintBuilder` reuse); unreachable post-return pointer operations are excluded.

---

## 2. Three-Algorithm Comparison (Sequential vs. Andersen vs. Steensgaard)

Consider:
```cpp
int main() {
    int a = 1;
    int b = 2;
    int *p = &a;
    int *q = &b;
    int *r = p;
    r = q;
    return 0;
}
```

| Metric / Pair | Sequential (Default, `LastReachableState`) | Andersen (`AnalysisAlgorithm::Andersen`) | Steensgaard (`AnalysisAlgorithm::Steensgaard`) |
| --- | --- | --- | --- |
| **Order sensitivity** | Flow-sensitive (strong updates) | Flow-insensitive (inclusion) | Flow-insensitive (unification) |
| **Points-to `p`** | `{a}` | `{a}` | `{a, b}` (Class `C1`) |
| **Points-to `q`** | `{b}` | `{b}` | `{a, b}` (Class `C1`) |
| **Points-to `r`** | `{b}` | `{a, b}` | `{a, b}` (Class `C1`) |
| **`Alias(p, q)`** | `NoAlias` | `NoAlias` | **`MayAlias`** (undirected merge via `r`) |
| **`Alias(p, r)`** | `NoAlias` | `MayAlias` | `MayAlias` |
| **`Alias(q, r)`** | `MustAlias` | `MayAlias` | `MayAlias` |
| **Generated TAC** | Identical | Identical | Identical |

### 2.1 Shared Concrete Target Divergence (`p = &a; q = &a; p = &b;`)
Under Andersen: `PointsTo(q) = {a}` while `PointsTo(p) = {a, b}`.

Under Steensgaard: both `p = &a` and `q = &a` unite with `Obj(a)`, and `p = &b` merges that class with `Obj(b)`, collapsing `{p, q}` into a single equivalence class targeting `{a, b}`.

### 2.2 Precision Lattice
Across all Tier-1 programs, the three engines satisfy the sound inclusion hierarchy:
$$PointsTo_{\text{Sequential}}(p) \subseteq PointsTo_{\text{Andersen}}(p) \subseteq PointsTo_{\text{Steensgaard}}(p)$$
and if Steensgaard classifies a valid pair `(p, q)` as `NoAlias`, Andersen and Sequential will never report an alias.

---

## 3. Architecture & Components (`src/steensgaard/`)

1. **`disjoint_set.{h,cpp}` (`DisjointSet`):**
   - Union-by-rank with **iterative** path compression (stack-safe on deep linear chains).
   - Defensive bounds checks returning `std::optional<std::size_t>` from `find` and `bool` validity reporting on `unite`/`connected`.
   - Canonical sorted normalization (`normalizedClasses()`) ordering members and classes independently of union order.
2. **`steensgaard_result.h`:**
   - Defines `EquivalenceClassInfo`, `SteensgaardSolvedState`, `SteensgaardSolverStats`, `FunctionSteensgaardResult`, and `SteensgaardAnalysisResult`.
3. **`steensgaard_solver.{h,cpp}` (`SteensgaardSolver`):**
   - Consumes extracted `InclusionConstraint`s from `ConstraintBuilder`, maps each valid `PointerId` and concrete scalar `MemoryLocationId` to DSU nodes (`STE-001`..`STE-002`), unites endpoints, normalizes pointer-bearing equivalence classes (`C1..Ck`), and expands each pointer's `PointsToSet` deterministically.
4. **`flow_insensitive_overlay.h` & `steensgaard_analysis.{h,cpp}` (`SteensgaardAnalysis`):**
   - Reuses `MemoryModelBuilder`, `ConstraintBuilder`, and the shared auxiliary `detail::applyFlowInsensitiveValidityOverlay` helper so uninitialized pointers, copies from uninitialized pointers, expired inner-scope targets, and out-of-scope inactive pointers retain conservative validity/lifetime metadata without overwriting Steensgaard's unified target sets.
5. **`steensgaard_validator.{h,cpp}` (`SteensgaardValidator`):**
   - Enforces structural validity (`STE-007`), canonical `1..K` numbering and disjoint non-pointer targets (`STE-008`), reachable constraint origins (`STE-009`), and constraint unification / expanded set agreement (`STE-010`).
6. **`steensgaard_printer.{h,cpp}`:**
   - Deterministic formatting of equivalence classes (`C1: Pointers { ... } -> Targets { ... }`), solver DSU statistics, and pointer-level views.

---

## 4. Public API Integration & Alias Rules

```cpp
#include "alias_analysis.h"

rkcc::alias::Analyzer analyzer;
rkcc::alias::AnalysisOptions options;
options.algorithm = rkcc::alias::AnalysisAlgorithm::Steensgaard;
options.includeConstraintsReport = true;
options.includeExplanations = true;

const rkcc::alias::AnalysisResult result = analyzer.analyzeSource(source, options);
const auto classes = result.equivalenceClasses();
```

- `AnalysisAlgorithm::Sequential` remains the default.
- Generated TAC lines and formatting are identical across `Sequential`, `Andersen`, and `Steensgaard`.
- `BeforeInstruction` and `AfterInstruction` queries return `AliasQueryStatus::UnsupportedQueryContext` (`STE-006`) under flow-insensitive Steensgaard analysis.
- Conservative `MustAlias` requires an identical live, initialized, non-summary, non-unknown singleton concrete target `{X}` backed by positive auxiliary lifetime evidence; otherwise identical singletons fall back to `MayAlias` (`FlowInsensitiveNoDefiniteProof`).

---

## 5. Complexity Analysis

Let $P$ be pointer nodes, $M$ concrete scalar memory objects ($V = P + M$ DSU vertices), $U = A + C$ extracted reachable `AddressOf` + `Copy` constraints, $K_{\max}$ maximum targets in a class, and $N$ reachable IR instructions:
- **Disjoint-Set Unification:** $O((V + U) \cdot \alpha(V))$ amortized time, where $\alpha$ is the inverse Ackermann function.
- **Canonical Class Normalization & Set Expansion:** $O(V \log V + P \cdot K_{\max})$ time and $O(V + P \cdot K_{\max})$ memory.
- **Full Pipeline Overhead (including Frontend, CFG, Memory Model, Shared Validity Overlay, Validator):** Note that DSU solving itself is near-linear $O((V + U) \cdot \alpha(V))$, whereas auxiliary validity overlay invocation (`PointsToAnalysis`) adds $O(N \cdot (P \cdot (K + 1) + M))$ end-to-end when run inside `SteensgaardAnalysis`.
- **Single Alias Query / Pairwise Report:** $O(\log P + K_{\max})$ per function-wide query; $O(P^2 \cdot (\log P + K_{\max}))$ when building an on-demand pairwise report.

---

## 6. Known Limitations & Future Extensions

- Supports only Tier-1 scalar `int` and `int*` locals; multi-level pointers (`int**`), recursive type unification, structs/arrays, `nullptr`, heap allocation (`malloc`/`new`), pointer arithmetic, control-flow branches/loops (`if`/`while`), and interprocedural calls remain deferred future extensions.
