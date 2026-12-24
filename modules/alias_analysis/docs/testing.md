# Testing, Cross-Algorithm Verification & Correctness Audit

## 1. Testing Strategy Overview

Verification combines C++17 CTest unit/integration binaries, independent solver reference oracles, a 15-case public-API cross-algorithm corpus, focused edge/reliability tests, out-of-tree external consumer builds, Release and Debug builds, and invariant correctness auditing—without external test frameworks.

---

## 2. Primary 15-Case Cross-Algorithm Verification Corpus

All 15 fixtures ([tests/end_to_end/cases/](../tests/end_to_end/cases/)) execute against **Sequential**, **Andersen**, and **Steensgaard** (**45 primary algorithm executions**) via the public-header-only runner [cross_algorithm_test.cpp](../tests/end_to_end/cross_algorithm_test.cpp) checked against independent specifications in [expected_results.h](../tests/end_to_end/expected_results.h). Intentionally unsafe fixtures (`CASE-04`, `CASE-09`, `CASE-11`, `CASE-15`) are analyzed statically only.

| Test ID | Scenario | Sequential (`Default`) | Andersen | Steensgaard | Diagnostics / Context Verified | Status |
| --- | --- | --- | --- | --- | --- | --- |
| `CASE-01` | Basic init (`int *p = &a;`) | `p->{a}` | `p->{a}` | `C1:{p}->{a}` | Zero diags; valid ID; `p,p=MustAlias` | Pass (3/3) |
| `CASE-02` | Direct copy (`MustAlias`) | `p,q->{a}`, `MustAlias` | `p,q->{a}`, `MustAlias` | `C1:{p,q}->{a}`, `MustAlias` | `SameKnownSingleton`, symmetric query | Pass (3/3) |
| `CASE-03` | Disjoint targets (`NoAlias`) | `p->{a},q->{b}`, `NoAlias` | `p->{a},q->{b}`, `NoAlias` | `C1:{p}->{a},C2:{q}->{b}`, `NoAlias` | Distinct `targetLocationIds`, `DisjointKnownSets` | Pass (3/3) |
| `CASE-04` | Uninitialized pointer (`MayAlias`) | `p->{},q->{a}`, `MayAlias` | `p->{},q->{a}`, `MayAlias` | `C1:{p}->{},C2:{q}->{a}`, `MayAlias` | `mayBeUninitialized=true`, `UninitializedPointer` | Pass (3/3) |
| `CASE-05` | Copy independence (`q=p;q=&b;`) | `p->{a},q->{b}`, `NoAlias` | `p->{a},q->{a,b}`, `MayAlias` | `C1:{p,q}->{a,b}`, `MayAlias` | Directional Andersen vs symmetric Steensgaard | Pass (3/3) |
| `CASE-06` | Reassignment (`q=p;p=&b;`) | `p->{b},q->{a}`, `NoAlias` | `p,q->{a,b}`, `MayAlias` | `C1:{p,q}->{a,b}`, `MayAlias` | Seq Before=`Must`/After=`No`; AND/ST `UnsupportedQueryContext` | Pass (3/3) |
| `CASE-07` | Transitive 4-ptr chain (`p..s`) | `p..s->{a}`, 6 `MustAlias` | `p..s->{a}`, 6 `MustAlias` | `C1:{p,q,r,s}->{a}`, 6 `MustAlias` | Transitive closure; 6 symmetric pairs | Pass (3/3) |
| `CASE-08` | Scalar loads & stores (`*p=50; *q+*r`) | `p,q->{a},r->{b}`, `Must/No/No` | Same | `C1:{p,q}->{a},C2:{r}->{b}`, same | Exact 11-line TAC (`t1=*q`, `t2=*r`, `t3=t1+t2`) | Pass (3/3) |
| `CASE-09` | Uninit copy then init (`q=p;p=&a;`) | `p->{a},q->{}`, `MayAlias` | `p->{a},q->{a}(uninit)`, `MayAlias` | `C1:{p,q}->{a},q(uninit)`, `MayAlias` | Validity overlay preserves `UninitializedPointer` | Pass (3/3) |
| `CASE-10` | Nested scopes & shadowing | Outer `p->{a}`; inner snap `q->{a}`, `NoAlias` | `p->{a},q->{a}(expired)` distinct IDs | `C1:{p}->{a},C2:{q}->{a}(expired)` distinct IDs | Distinct `MemoryLocationId`s; exit `InactivePointer` | Pass (3/3) |
| `CASE-11` | Expired target (`{int b;p=&b;} q=&a;`) | `p->{b}(exp),q->{a}`, `MayAlias` | `p->{a,b}(exp),q->{a}`, `MayAlias` | `C1:{p,q}->{a,b}(exp)`, `MayAlias` | `mayPointToExpired=true`, `ExpiredTarget` | Pass (3/3) |
| `CASE-12` | Post-return unreachable `p=&b;` | `p->{a}` | `p->{a}` | `C1:{p}->{a}` | TAC keeps `p=&b`; Seq point `UnreachableProgramPoint` | Pass (3/3) |
| `CASE-13` | Cyclic copies (`p=q;q=p;`) | `p,q->{b}`, `MustAlias` | `p,q->{a,b}`, `MayAlias` | `C1:{p,q}->{a,b}`, `MayAlias` | Fixed-point/DSU convergence, no duplicates | Pass (3/3) |
| `CASE-14` | Three-way divergence (`r=p;r=q;`) | `p:{a},q:{b},r:{b}` (`No/No/Must`) | `p:{a},q:{b},r:{a,b}` (`No/May/May`) | `C1:{p,q,r}->{a,b}` (`May/May/May`) | Identical TAC; strict precision hierarchy | Pass (3/3) |
| `CASE-15` | Invalid init (`int *p = a;`) | `!ok()`, empty TAC, `SEM-*` | `!ok()`, empty TAC, `SEM-*` | `!ok()`, empty TAC, `SEM-*` | `AnalysisUnavailable`, no partial results | Pass (3/3) |

**Cross-Algorithm Invariants Verified Across Valid Cases:** Byte-for-byte identical TAC across all three solvers, distinct concrete target IDs, $PointsTo_{\text{SequentialKnown}}(p) \subseteq PointsTo_{\text{Andersen}}(p) \subseteq PointsTo_{\text{Steensgaard}}(p)$, query symmetry `Alias(lhs, rhs) == Alias(rhs, lhs)`, and repeated-execution determinism.

---

## 3. Component, Oracle & Focused Regression Coverage

- **Unit & Stage Integration Suites (42 CTest targets in `CMakeLists.txt`):** Source management, diagnostic engine, lexer, AST, parser, type system, symbol table, semantic analyzer, IR model/generator/validator, TAC formatter, CFG model/builder/validator, memory model, sequential points-to state/analysis/validator, alias classification/query, public API, Andersen constraint/graph/solver/validator/API, Steensgaard DSU/constraint/solver/validator/API, focused cross-algorithm tests, primary E2E suite, and multi-TU external consumer test.
- **Independent Reference Oracles:**
  - `andersen_solver_test`: Verified against an independent repeated-scan fixed-point oracle (`solveReferenceOracle`) across handwritten cyclic/seedless/chain cases plus `50` deterministically seeded random graphs (`std::mt19937(20261218u)`) and shuffled constraint orders.
  - `steensgaard_solver_test`: Verified against an independent BFS connected-components oracle (`solveConnectedComponentsOracle`) across handwritten cases plus `60` seeded random graphs (`std::mt19937(20261218u)`) and order invariance, alongside a `50,000`-node chain check in `disjoint_set_test`.
- **Focused Edge & Reliability Coverage (`cross_algorithm_focused_test`):** Self-copy, duplicate constraints, standalone reassignment, shared concrete targets, multiple outgoing Andersen edges, empty pointerless functions, seedless cyclic graphs, disconnected DSU components, invalid IDs/enums (`API-002`), empty sources, missing files, lexical/parser/`int**`/dereference errors, `AmbiguousSymbol`, `UnknownFunction`, `Analyzer` & source-buffer destruction lifetime independence, bounded `60`-pointer transitive chain, nested scope exits with live post-exit reassignment, and a `10`-program differential source corpus (`6` groups, `276` assertions).

---

## 4. Correctness Audit, Static Analysis & Defect Log

A systematic invariant and C++ ownership audit reviewed every compiler stage (`source/`, `lexer/`, `parser/`, `ast/`, `semantic/`, `ir/`, `tac/`, `cfg/`, `memory/`, `points_to/`, `andersen/`, `steensgaard/`, `alias/`, `api/`):

- **Production Compiler Code (`src/` & `include/`):** Zero production defects were detected within the executed Tier-1 audit and regression testing scope.
- **Resolved Test-Harness Defect (`AUD-TEST-001`):**
  - *Location:* [tests/end_to_end/cross_algorithm_test.cpp](../tests/end_to_end/cross_algorithm_test.cpp) (`CASE-10` and `CASE-11`).
  - *Root Cause & Resolution:* `findEntry(...)` returned pointers into temporary `std::vector<PointsToEntry>` prvalues destroyed at the semicolon. Fixed by binding returned vectors locally before lookup and adding `const PointsToEntry* findEntry(std::vector<PointsToEntry>&&, const std::string&) = delete;` to forbid temporary lookups at compile time. Passed `10` consecutive direct runs afterwards.
- **Normal Compiler Warnings vs. Static Analysis Findings:**
  - *Normal Compilation (`-Wall -Wextra -Wpedantic`):* `0` compiler warnings and `0` compiler errors in both Release and Debug builds.
  - *GCC Static Analyzer (`c++ 15.2.0 -std=c++17 -Wall -Wextra -Wpedantic -fanalyzer -c`):* Executed into an isolated temporary object directory across all `44` library units under `src/` plus `cross_algorithm_test.cpp` and `cross_algorithm_focused_test.cpp` (exit code `0`; earlier `-fanalyzer -fsyntax-only` skipped IPA passes). GCC `-fanalyzer` emitted `203` static-analyzer warnings involving `libstdc++` headers and value returns (`175` `-Wanalyzer-use-of-uninitialized-value` and `28` `-Wanalyzer-malloc-leak` across MinGW `<bits/new_allocator.h>`, `<bits/basic_string.*>`, `std::string`-returning switches, and `alias_engine.cpp` lambdas) and zero project `-Wanalyzer-null-dereference`, `-Wanalyzer-use-after-free`, `-Wanalyzer-out-of-bounds`, or `-Wanalyzer-double-free` findings. These `-fanalyzer` warnings have not been suppressed or individually disproven under runtime sanitizers.

---

## 5. Build, Verification Results & Pending Limitations

- **Verified Environment:** Windows 11, GNU C++ `15.2.0` (`MSYS2 MinGW64`), CMake `4.4.4`, CTest `4.4.4`, Ninja `1.13.2`.
- **Release & Debug CTest:** `42/42` CTest suites passing in both Release and Debug (`0` normal build warnings, `0` errors).
- **E2E & Focused Suites:** `cross_algorithm_test` (`15` primary cases, `45` executions, `1701` assertions, `0` failed); `cross_algorithm_focused_test` (`6` cases, `276` assertions, `0` failed); `andersen_solver_test` (`2` cases, `50` oracle trials); `steensgaard_solver_test` (`4` cases, `60` oracle trials).
- **External Consumer & Demo CLI:** Out-of-tree `examples/CMakeLists.txt` linking `rkcc::alias_analysis` and `alias_analysis_demo.exe --compare-all` verified.
- **Pending Platform Checks (`Not Run`):** `clang++`, `clang-tidy`, `cppcheck`, and WSL are not installed on this Windows host, and MSYS2 MinGW GNU `15.2.0` cannot link `-fsanitize=address,undefined` (`cannot find -lasan` / `cannot find -lubsan`). Native Linux builds and runtime `ASan`/`UBSan` execution remain pending CI verification before merge.

### Reproduction Commands (from repository root)
```bash
cmake -G Ninja -DCMAKE_BUILD_TYPE=Release -S modules/alias_analysis -B modules/alias_analysis/build
cmake --build modules/alias_analysis/build
ctest --test-dir modules/alias_analysis/build --output-on-failure
./modules/alias_analysis/build/cross_algorithm_test.exe
./modules/alias_analysis/build/cross_algorithm_focused_test.exe
./modules/alias_analysis/build/alias_analysis_demo.exe --compare-all
```
