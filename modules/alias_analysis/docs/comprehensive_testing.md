# Comprehensive Cross-Algorithm Verification — RKCC Alias Analysis Engine

## 1. Testing Objective & Mentor Context

This document records the Phase 12 end-to-end verification suite constructed per mentor request (15 source-program cases executed across **Sequential**, **Andersen**, and **Steensgaard** — **45 primary algorithm executions**) before pull-request review. The suite validates public API correctness, Three-Address Code (TAC) determinism, cross-algorithm precision containment, conservative alias classification, and diagnostic error handling without modifying production solver semantics.

- **Supported Language Scope:** Tier-1 straight-line C/C++ subset (`int` and `int*` locals, declarations, initialization, `&`, `*`, scalar arithmetic, nested `{ }` lexical blocks, `return`). Multi-level pointers (`int**`), `nullptr`, structs/arrays, heap allocation, branches/loops, and calls remain unsupported frontend constructs tested only as negative inputs.

---

## 2. Test Environment & Baseline

- **OS / Toolchain:** Windows 11, GNU C++ `15.2.0` (`MSYS2 MinGW64`), CMake `4.4.4`, Ninja `1.13.2`, CTest `4.4.4`, C++17 (`-Wall -Wextra -Wpedantic`).
- **Pre-Phase-12 Baseline:** `40/40` CTest suites passing (`1.46 sec` Release), `0` warnings, `0` errors on commit `60d9884`.

---

## 3. Testing Architecture & Independent Expectations

- **Source Fixtures ([tests/end_to_end/cases/](../tests/end_to_end/cases/)):** 15 standalone `.cpp` files (`case_01_basic_address.cpp` .. `case_15_invalid_input.cpp`). Intentionally unsafe fixtures (`case_04`, `case_09`, `case_11`, `case_15`) are analyzed statically and never compiled or executed natively.
- **Independent Expected-Result Specification ([expected_results.h](../tests/end_to_end/expected_results.h)):** Hand-derived expectations specified prior to execution for `Sequential`, `Andersen`, and `Steensgaard` (expected success/failure, TAC lines, target variable names, pointer-uncertainty flags `mayBeUninitialized`/`mayPointToExpired`, expected alias pairs & `AliasDecisionReason`s, and expected Steensgaard equivalence classes).
- **Public E2E Runner ([cross_algorithm_test.cpp](../tests/end_to_end/cross_algorithm_test.cpp)):** Links strictly against public `"alias_analysis.h"` + `rkcc_alias_analysis` (zero `src/` headers), loads every fixture via `Analyzer::analyzeFile`, verifies each algorithm's expectations, checks cross-algorithm invariants (`TAC` equality, `AndersenPointsTo(p) ⊆ SteensgaardPointsTo(p)`, active Sequential target containment, query symmetry, `UnsupportedQueryContext` / `InactivePointer` / `UnreachableProgramPoint`, and repeated-run determinism).
- **Focused Edge & Differential Suite ([cross_algorithm_focused_test.cpp](../tests/cross_algorithm_focused_test.cpp)):** Tests self-copy, duplicate constraints, standalone reassignment, shared concrete targets, multiple outgoing Andersen edges, empty pointer/constraint functions, seedless cyclic constraints, disconnected DSU components, invalid IDs, invalid `AnalysisOptions::algorithm` (`API-002`), missing files, empty sources, lexical/parser/semantic errors across all 3 algorithms, `AmbiguousSymbol`, 60-variable chain, `Analyzer` lifetime independence, nested expired-to-valid reassignment, plus 10 deterministic differential source programs.

---

## 4. Verification Results

- **Release Build & CTest:** `42/42` suites passed (`2.22 sec`), `0` warnings, `0` errors.
  - `cross_algorithm_test`: `15/15` primary cases, `45/45` primary executions (`1701` assertions, `0` failed).
  - `cross_algorithm_focused_test`: `6/6` groups (`276` assertions, `0` failed).
  - Preserved differential oracles: `andersen_solver_test` (`2` cases including `50` seeded random trials against repeated-scan oracle, `PASSED`) and `steensgaard_solver_test` (`4` cases including `60` seeded random trials against BFS connected-components oracle, `PASSED`).
- **Debug Build & CTest:** Built in `%TEMP%\rkcc_debug_p12_build` with `-DCMAKE_BUILD_TYPE=Debug`; `42/42` suites passed (`25.92 sec`), `0` warnings, `0` errors.
- **External Out-of-Tree Consumer:** Built `examples/CMakeLists.txt` (`external_alias_demo.exe`) in `%TEMP%\rkcc_ext_p12_build` linking `rkcc::alias_analysis`; executed `--compare-all` on built-in source and `case_14_algorithm_precision.cpp` cleanly.
- **Sanitizers & Linux Limitations:** `clang++` is not installed; `wsl -l -v` reports no WSL Linux distribution installed; `c++.exe "-fsanitize=address,undefined"` on MSYS2 MinGW GNU `15.2.0` fails linking with `cannot find -lasan` / `cannot find -lubsan`. Native Linux and sanitizer runs remain unexecuted on this host (remaining verification risk before Linux CI/mentor sign-off).
- **Defects Discovered:** Zero production compiler defects discovered within the executed Tier-1 test scope. (Note: `CASE-10` Shadowing revealed an initial expectation nuance in our own test specification: at `LastReachableState`, active `p` remains in Sequential `pointsToSets()` while out-of-scope `q` expires inner `a` and is inspected in Sequential's inner scope snapshot, whereas Andersen/Steensgaard expose `q` function-wide with `mayPointToExpired=true` — fully consistent with existing design invariants.)

---

## 5. Reproduction Commands

### PowerShell (from repository root)
```powershell
cmake -G Ninja -DCMAKE_BUILD_TYPE=Release -S modules/alias_analysis -B modules/alias_analysis/build
cmake --build modules/alias_analysis/build
ctest --test-dir modules/alias_analysis/build --output-on-failure
.\modules\alias_analysis\build\cross_algorithm_test.exe
.\modules\alias_analysis\build\cross_algorithm_focused_test.exe
.\modules\alias_analysis\build\alias_analysis_demo.exe --compare-all
.\modules\alias_analysis\build\alias_analysis_demo.exe .\modules\alias_analysis\examples\input.cpp --andersen
.\modules\alias_analysis\build\alias_analysis_demo.exe .\modules\alias_analysis\examples\input.cpp --steensgaard
```

### Git Bash (from repository root)
```bash
cmake -G Ninja -DCMAKE_BUILD_TYPE=Release -S modules/alias_analysis -B modules/alias_analysis/build
cmake --build modules/alias_analysis/build
ctest --test-dir modules/alias_analysis/build --output-on-failure
./modules/alias_analysis/build/cross_algorithm_test.exe
./modules/alias_analysis/build/cross_algorithm_focused_test.exe
./modules/alias_analysis/build/alias_analysis_demo.exe --compare-all
./modules/alias_analysis/build/alias_analysis_demo.exe ./modules/alias_analysis/examples/input.cpp --andersen
./modules/alias_analysis/build/alias_analysis_demo.exe ./modules/alias_analysis/examples/input.cpp --steensgaard
```
