# Correctness Audit & Reliability Report — RKCC Alias Analysis Engine

## 1. Audit Objective & Scope

This report documents the Phase 13 systematic correctness, safety, and portability audit performed over the RKCC Alias Analysis Engine prior to final documentation and mentor review.

- **Supported Language Scope:** Tier-1 straight-line C/C++ subset (`int`, `int*`, declarations, initialization, `&`, `*`, scalar arithmetic, nested `{ }` blocks, `return`). Multi-level pointers (`int**`), `nullptr`, structs/arrays, heap allocation, branches/loops, and calls remain intentionally unsupported.
- **Initial Git State:** Branch `feat/alias-analysis`, clean working tree, initial HEAD `210814ea671396ef9cd74599bd98bdd948ff3ccf` (`upstream/main...HEAD = 1  6`).

---

## 2. Review Methodology

Each subsystem was inspected against its documented invariants, analyzed statically using GNU C++ `15.2.0` (`-std=c++17 -Wall -Wextra -Wpedantic -fanalyzer`), and verified dynamically through Release (`42/42`), Debug (`42/42`), repeated 10x determinism runs, independent solver oracles, and out-of-tree external consumer builds.

---

## 3. Subsystem Audit Matrix

| Component | Invariant Reviewed | Verification Method | Actual Finding | Status | Evidence Location |
| --- | --- | --- | --- | --- | --- |
| Frontend (`SourceManager`, `Lexer`, `Parser`, `SemanticAnalyzer`) | Invalid/empty inputs rejected; nested scope shadowing assigns distinct `SymbolId`; `int**` & deref-of-int errors prevent `ok()` | Code inspection + `-fanalyzer` + negative tests | Sound rejection (`SEM-*`, `LEX-*`, `PAR-*`); no partial results exposed | Passed | [analyzer.cpp](../src/api/analyzer.cpp), [cross_algorithm_focused_test.cpp](../tests/cross_algorithm_focused_test.cpp) |
| Typed IR & TAC (`IRGenerator`, `IRValidator`, `TACFormatter`) | Unique `InstructionId`/`ProgramPoint`; non-colliding temps; identical TAC across all algorithms; IR consumed directly (no TAC reparsing) | Inspection + `-fanalyzer` + cross-algorithm TAC checks | Deterministic 11-line & multi-scope TAC identical across all 3 engines | Passed | [tac_formatter.cpp](../src/tac/tac_formatter.cpp), [cross_algorithm_test.cpp](../tests/end_to_end/cross_algorithm_test.cpp) |
| CFG & Reachability (`CFGBuilder`, `CFGValidator`) | Entry/Exit blocks, valid edges, consistent pred/succ, post-return block marked unreachable & excluded from constraint extraction | Inspection + `cfg_validator_test` + `CASE-12` | Post-return instructions skipped cleanly; `UnreachableProgramPoint` returned for point queries | Passed | [cfg_builder.cpp](../src/cfg/cfg_builder.cpp), [constraint_builder.cpp](../src/andersen/constraint_builder.cpp) |
| Abstract Memory Model (`AbstractMemoryModel`, `MemoryModelBuilder`) | Distinct `MemoryLocationId` for shadowed vars; `StackPointer` slots kept separate from `StackScalar` targets | Inspection + `memory_model_test` + `CASE-10`/`CASE-11` | Pointer storage never placed in concrete pointee sets; expired targets retain identities | Passed | [abstract_memory_model.cpp](../src/memory/abstract_memory_model.cpp) |
| Sequential Points-to (`PointsToAnalysis`, `ScopeTracker`) | Strong updates on `AddressOf`/`Copy`, safe self-copy, `Before`/`After` snapshots, `LastReachableState` vs exit teardown | Inspection + `-fanalyzer` + `points_to_*_test` + nested reassignment check | Accurate live recovery after nested scope exit; snapshots owned safely by value | Passed | [points_to_analysis.cpp](../src/points_to/points_to_analysis.cpp) |
| Andersen Solver (`ConstraintGraph`, `AndersenSolver`, `AndersenValidator`) | Directional inclusion propagation only, monotone termination on cycles, sorted deduplicated sets, insertion-order invariance | Inspection + 50-trial repeated-scan oracle + `-fanalyzer` | Computes exact least fixed point; rejects invalid IDs (`AND-001`, `AND-003`) | Passed | [andersen_solver.cpp](../src/andersen/andersen_solver.cpp), [andersen_solver_test.cpp](../tests/andersen_solver_test.cpp) |
| Steensgaard Solver (`DisjointSet`, `SteensgaardSolver`, `SteensgaardValidator`) | Iterative path compression, rank balance, typed `PtrTarget`/`Obj` nodes, canonical `C1..Ck` numbering, Tier-1 specialization preserved | Inspection + 60-trial BFS oracle + 50,000-node chain + `-fanalyzer` | Exact equivalence closure; `STE-001..010` enforced; rejects pointer-slot targets | Passed | [disjoint_set.cpp](../src/steensgaard/disjoint_set.cpp), [steensgaard_solver.cpp](../src/steensgaard/steensgaard_solver.cpp) |
| Shared Validity Overlay (`flow_insensitive_overlay.h`) | Preserves uninitialized copy & expired local flags without mutating solved target sets or enabling false `MustAlias` | Inspection + `CASE-09`, `CASE-10`, `CASE-11` + focused test | Correctly marks uninitialized & expired targets across both flow-insensitive solvers | Passed | [flow_insensitive_overlay.h](../src/points_to/flow_insensitive_overlay.h) |
| Alias Classifier & Queries (`AliasAnalysis`) | Sound `MustAlias` (singleton + active + initialized + live), `NoAlias` (disjoint complete known), symmetry, query error statuses | Inspection + `alias_*_test` + `CASE-01..15` | No multi-target, uninitialized, inactive, or expired `MustAlias` / false `NoAlias` | Passed | [alias_engine.cpp](../src/alias/alias_engine.cpp) |
| Public API & Ownership (`alias_analysis.h`, `Analyzer`, `AnalysisResult`) | Self-contained header, C++17, `Sequential` default, safe `shared_ptr` result lifetime after `Analyzer` destruction, MT linking | Inspection + `public_api_test` + `external_consumer_test` + focused stress | Zero leaked pointers; destroyed `Analyzer` & overwritten source keep valid `AnalysisResult` | Passed | [alias_analysis.h](../include/alias_analysis.h), [analysis_result.cpp](../src/api/analysis_result.cpp) |
| E2E Test Harness (`cross_algorithm_test.cpp`) | Safe lifetime on `pointsToSets()` vector returns during test assertions | Inspection + repeated execution + C++ deleted rvalue overload | **Resolved test bug:** eliminated dangling pointer from `findEntry(res.pointsToSets(...))` in `CASE-10`/`CASE-11` | Passed | [cross_algorithm_test.cpp](../tests/end_to_end/cross_algorithm_test.cpp) |
| Sanitizers & Linux Native Execution | Runtime memory safety & UBSan instrumentation on Linux (`-lasan`, `-lubsan`) | Environment toolchain probe | `clang++` missing, WSL distro not installed, MinGW GNU `15.2.0` lacks `-lasan`/`-lubsan` | Not Run | Section 6 below |

---

## 4. Defect Log & Production Audit Conclusion

- **Production Compiler Code (`src/` & `include/`):** **No production defects were detected within the executed audit and regression testing scope.** All 44 library `.cpp` files remained unmodified.
- **Confirmed Defect Resolved in Test Code (`AUD-TEST-001`):**
  - **Affected File:** [cross_algorithm_test.cpp](../tests/end_to_end/cross_algorithm_test.cpp) (`verifyCaseSpecialChecks`, `CASE-10` & `CASE-11`).
  - **Root Cause & Fix:** `findEntry(...)` returned a raw pointer (`const PointsToEntry*`) into a temporary `std::vector<PointsToEntry>` returned by value from `pointsToSets("main")`, causing occasional stale reads once the temporary died at the semicolon. Fixed by binding `andEntries` / `stEntries` to named locals before lookup and deleting the rvalue overload `findEntry(std::vector<PointsToEntry>&&, ...) = delete;` to enforce lifetime safety at compile time.
  - **Additional Regression Hardening:** Added `testReliabilityAndBoundaryStressAcrossAlgorithms` in [cross_algorithm_focused_test.cpp](../tests/cross_algorithm_focused_test.cpp) covering `Analyzer` destruction lifetime, empty sources across all 3 engines, a 60-pointer transitive chain, nested multiple scope exits with valid post-exit reassignment, and `UnknownFunction` queries (`6` cases, `276` assertions, `0` failures).

---

## 5. Verification Evidence Summary

- **GCC Static Analyzer (`-std=c++17 -Wall -Wextra -Wpedantic -fanalyzer -fsyntax-only`):** `44/44` files under `src/` + `cross_algorithm_test.cpp` + `cross_algorithm_focused_test.cpp` completed with `0` warnings and `0` analyzer findings.
- **Release Build & CTest (`-DCMAKE_BUILD_TYPE=Release`):** `42/42` suites passed (`17.53 sec`), `0` warnings, `0` errors.
  - `cross_algorithm_test`: 10 consecutive deterministic runs + primary report passed (`15/15` cases, `45/45` primary executions, `1701/1701` assertions).
  - `cross_algorithm_focused_test`: `6/6` cases, `276/276` assertions passed.
  - `andersen_solver_test`: `PASSED (2 cases)` (`50` random trials vs repeated-scan oracle).
  - `steensgaard_solver_test`: `PASSED (4 cases)` (`60` random trials vs BFS connected-components oracle).
- **Debug Build & CTest (`-DCMAKE_BUILD_TYPE=Debug` in `%TEMP%\rkcc_debug_p13_build`):** `42/42` suites passed (`27.41 sec`), `0` warnings, `0` errors.
- **External Consumer (`examples/CMakeLists.txt`):** Built `external_alias_demo.exe` (`[47/47]`, `0` warnings) out-of-tree linking `rkcc::alias_analysis` and verified `--compare-all`, `input.cpp --andersen`, and `input.cpp --steensgaard`.

---

## 6. Memory Safety Inspection, Limitations & Review Readiness

- **Static Memory Safety Inspection:** AST uses `std::unique_ptr`; IR/CFG/memory models own contiguous value containers without raw owning pointers; `DisjointSet` bounds-checks indices iteratively (avoiding call-stack recursion); `AnalysisResult` holds immutable `std::shared_ptr<const detail::AnalysisResultData>` cleanly isolated from `Analyzer`. Note that manual inspection + `-fanalyzer` do not replace runtime ASan/UBSan instrumentation.
- **Sanitizer & Linux Limitations (`Not Run`):** `clang++` and WSL are not installed on the Windows host, and MSYS2 MinGW GNU `15.2.0` fails linking `-fsanitize=address,undefined` (`cannot find -lasan` / `cannot find -lubsan`).
- **Remaining Risks & Readiness:** Ready for Phase 14 final documentation and walkthrough prep on Windows; Linux CI build + ASan/UBSan execution is recommended prior to final upstream PR merge.

---

## 7. Reproduction Commands

### PowerShell
```powershell
cmake -G Ninja -DCMAKE_BUILD_TYPE=Release -S modules/alias_analysis -B modules/alias_analysis/build
cmake --build modules/alias_analysis/build
ctest --test-dir modules/alias_analysis/build --output-on-failure
.\modules\alias_analysis\build\cross_algorithm_test.exe
.\modules\alias_analysis\build\cross_algorithm_focused_test.exe
.\modules\alias_analysis\build\alias_analysis_demo.exe --compare-all
```

### Git Bash
```bash
cmake -G Ninja -DCMAKE_BUILD_TYPE=Release -S modules/alias_analysis -B modules/alias_analysis/build
cmake --build modules/alias_analysis/build
ctest --test-dir modules/alias_analysis/build --output-on-failure
./modules/alias_analysis/build/cross_algorithm_test.exe
./modules/alias_analysis/build/cross_algorithm_focused_test.exe
./modules/alias_analysis/build/alias_analysis_demo.exe --compare-all
```
