# Andersen's Inclusion-Based Points-to Analysis — RKCC Alias Analysis Engine

## 1. Purpose and Fundamentals

**Andersen's Analysis** is a flow-insensitive, inclusion-based points-to analysis. Unlike the sequential straight-line pass (which performs order-dependent strong updates), Andersen treats all reachable pointer assignments within a function as directional set-inclusion constraints and solves for their least fixed point across the entire function.

For the supported Tier-1 C/C++ subset (`int` and `int*` locals):
- **Address-of (`p = &a`):** generates $\{ \text{loc}(a) \} \subseteq \text{PointsTo}(p)$.
- **Pointer Copy (`p = q`):** generates $\text{PointsTo}(q) \subseteq \text{PointsTo}(p)$ (directed graph edge `q -> p`).
- **Scalar integer loads/stores & arithmetic (`*p = 50;`, `int x = *p;`):** do **not** create pointer-level load/store constraints in Tier 1, because dereferencing an `int*` reads/writes an `int` rather than a pointer address. (General pointer-to-pointer complex constraints `*p = q` and `p = *q` remain deferred until multi-level pointer support is introduced.)

Because statement order is ignored during constraint solving, sequential reassignments accumulate all possible targets:

```cpp
int *p = &a;
int *q = p;
p = &b;
```

- **Sequential Analysis (`LastReachableState`):** `p -> {b}`, `q -> {a}` → `Alias(p, q) = NoAlias`.
- **Andersen's Analysis (Function-wide):** `p -> {a, b}`, `q -> {a, b}` → `Alias(p, q) = MayAlias`.

---

## 2. Module Components (`src/andersen/`)

1. **`constraint.h` & `constraint_builder.{h,cpp}`:** Extracts `InclusionConstraint` (`AddressOf` or `Copy`) directly from validated reachable CFG/IR instructions while preserving `InstructionId`, `ProgramPoint`, `SourceRange`, and `SymbolId` metadata. Unreachable post-return instructions emit no constraints.
2. **`constraint_graph.{h,cpp}`:** Builds a deterministic directed graph where `Copy(dst = src)` creates edge `src -> dst`, deduplicating parallel propagation edges while keeping node determinism and handling cycles / self-copies safely.
3. **`andersen_solver.{h,cpp}`:** Monotone FIFO worklist fixed-point solver:
   - Seeds points-to sets from every `AddressOf` constraint and schedules updated nodes.
   - Pops pending source nodes and propagates facts along `outgoing(src)` via sorted set union (`PointsToSet::unite`), rescheduling targets whenever new abstract locations are discovered.
   - Tracks solver statistics (`pointerNodes`, `memoryObjects`, `addressOfConstraints`, `copyConstraints`, `uniqueEdges`, `discoveredFacts`, `worklistPops`, `successfulPropagations`, `duplicatePropagations`).
4. **Uncertainty & Lifetime Layer (`andersen_analysis.{h,cpp}`):** Runs the existing sequential `PointsToAnalysis` strictly as an auxiliary validity/lifetime evidence pass (without replacing Andersen's solved sets). Uninitialized copies (`int *p; int *q = p; p = &a;`), out-of-scope pointers, and expired local targets (`int *p; { int a = 10; p = &a; }`) retain conservative uncertainty flags.
5. **`andersen_validator.{h,cpp}` & `andersen_printer.{h,cpp}`:** Enforces reachability, graph edge, sorted target-set, and constraint containment invariants (`AND-001`–`AND-010`) and prints constraints, edges, sets, and statistics deterministically.

---

## 3. Termination, Correctness & Classification Rules

- **Guaranteed Termination:** With $P$ pointer nodes and $M$ abstract objects, every pointer's points-to set grows monotonically over finite subsets of $\{L_1, \dots, L_M\}$. Total discovered facts satisfy $F \le P \cdot M$, guaranteeing finite worklist termination even with arbitrary cycles (`p = q; q = p;`).
- **Sound Alias Classification:**
  - `BeforeInstruction` / `AfterInstruction` queries on Andersen results return `AliasQueryStatus::UnsupportedQueryContext` (`AND-006`).
  - Identical flow-insensitive singletons `{L1}` == `{L1}` return `MustAlias` only when validity/lifetime evidence proves both pointers are initialized, live, active, non-summary, and concrete; otherwise they degrade conservatively to `MayAlias` (`FlowInsensitiveNoDefiniteProof`).
  - Overlapping or identical multi-target sets, uninitialized pointers, and expired targets return `MayAlias`.
  - Disjoint live, known, non-uncertain sets return `NoAlias`.

---

## 4. Public API Usage

```cpp
#include "alias_analysis.h"

rkcc::alias::Analyzer analyzer;
rkcc::alias::AnalysisOptions options;
options.algorithm = rkcc::alias::AnalysisAlgorithm::Andersen;
options.includeExplanations = true;
options.includeConstraintsReport = true;

const rkcc::alias::AnalysisResult result = analyzer.analyzeSource(source, options);
```

- `AnalysisAlgorithm::Sequential` remains the default.
- Generated TAC is identical across both algorithms.

---

## 5. Algorithmic Complexity

For $P$ pointer nodes, $M$ memory objects, $A$ `AddressOf` constraints, $C$ `Copy` constraints, $E$ unique inclusion edges, max target set size $K \le M$, discovered facts $F \le P \cdot M$, and $N$ reachable instructions:
- **Constraint Extraction & Graph Build:** $O(N + A + C \cdot \text{deg}_{\text{out}} + P \log P)$
- **Worklist Fixed-Point Propagation:** Each node enters the worklist at most $K$ times (bounded conservatively by $F$ fact additions across outgoing edges of size $\le E$), with sorted vector union $O(K_1 + K_2)$ per edge traversal: $O(A + K \cdot E \cdot K_{\max})$ worst case (with $F \le P \cdot M$). Note that general multi-level Andersen with pointer loads/stores (`*p = q`, `p = *q`) scales up to $O(n^3)$ in classic formulations; the Tier-1 restricted graph without complex load/store edges avoids dynamic constraint edge creation during solving.
- **Auxiliary Sequential Validity Layer:** $O(M \log M + B + E_{\text{cfg}} + S + N \cdot (P \cdot (K + 1) + M))$ time and $O(N \cdot (P \cdot (K + 1) + M))$ storage when invoked inside `AndersenAnalysis`.
- **Single Query / Pairwise Report:** $O(\log P + K)$ per function-wide query; $O(P^2 \cdot (\log P + K))$ on demand for pairwise reporting.

---

## 6. Known Limitations

- Tier-1 scalar `int` and `int*` locals only (`int**`, arrays, structs, heap allocations, pointer arithmetic, branches, loops, and calls are unsupported).
- Unification-based points-to analysis (`AnalysisAlgorithm::Steensgaard`) is documented separately in [docs/steensgaard_analysis.md](steensgaard_analysis.md).
