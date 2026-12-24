# RKCC Alias Analysis Engine

## 1. Overview

`modules/alias_analysis/` is a standalone C++17 static program analysis module and reusable C++ library inside the Red King Compiler Collection (RKCC). Given supported Tier-1 C/C++ source code (file or string), it emits canonical **Three-Address Code (TAC)**, models stack abstract memory locations, computes points-to sets under three selectable algorithms (**Sequential**, **Andersen**, and **Steensgaard**), answers conservative `MustAlias`, `MayAlias`, and `NoAlias` queries, and provides source-located diagnostics through `include/alias_analysis.h`.

## 2. Supported Features & Analysis Algorithms

- **Tier-1 Language Scope:** Single-function `int main() { ... }` with scalar `int` and single-level `int*` locals, declarations, initializers, address-of (`&var`), dereference load/store (`*p`), unary `+`/`-`, binary `+ - * / %`, comments (`//`, `/* */`), nested `{ }` lexical blocks with variable shadowing, and `return`.
- **Sequential (`AnalysisAlgorithm::Sequential`, Default):** Program-point-sensitive forward analysis over straight-line control flow with strong updates and exact `BeforeInstruction` / `AfterInstruction` queries.
- **Andersen (`AnalysisAlgorithm::Andersen`):** Flow-insensitive, directional inclusion-based solver (`PointsTo(src) <= PointsTo(dst)`) using a directed constraint graph and monotone worklist propagation.
- **Steensgaard (`AnalysisAlgorithm::Steensgaard`):** Flow-insensitive, unification-based solver using Disjoint Set Union (union-by-rank, iterative path compression) specialized for Tier-1 `int`/`int*` pointer equivalence classes `C1..Ck` (not full recursive multi-level C++ type unification).

Flow-insensitive modes share an auxiliary sequential validity/lifetime overlay so uninitialized copies and expired stack targets remain conservative without modifying solved target sets.

## 3. Directory Structure

```text
modules/alias_analysis/
├── include/alias_analysis.h    # Public C++17 header (consumer entry point)
├── src/                        # Private compiler stages, solvers, validators, API impl
├── tests/                      # Unit, integration, solver-oracle, E2E & consumer suites
├── examples/                   # External CMake consumer demo & input.cpp
├── docs/                       # Consolidated technical & verification documentation
├── CMakeLists.txt
└── README.md
```

## 4. Build, Run & Demonstration Instructions

Prerequisites: C++17 compiler, CMake (`>= 3.16`), CTest, and Ninja (verified with GNU C++ `15.2.0` on Windows MSYS2 MinGW64, CMake `4.4.4`, Ninja `1.13.2`). Zero external LLVM/Clang dependencies.

From the RKCC repository root:

```bash
cmake -G Ninja -DCMAKE_BUILD_TYPE=Release -S modules/alias_analysis -B modules/alias_analysis/build
cmake --build modules/alias_analysis/build
```

Run the demonstration CLI in **Git Bash** (or replace `/` with `.\` in **PowerShell**):

```bash
# Default Sequential mode (builtin original mentor sample)
./modules/alias_analysis/build/alias_analysis_demo.exe

# Analyze an explicit source file under Sequential, Andersen, or Steensgaard
./modules/alias_analysis/build/alias_analysis_demo.exe ./modules/alias_analysis/examples/input.cpp
./modules/alias_analysis/build/alias_analysis_demo.exe ./modules/alias_analysis/examples/input.cpp --andersen
./modules/alias_analysis/build/alias_analysis_demo.exe ./modules/alias_analysis/examples/input.cpp --steensgaard

# Compare Sequential vs. Andersen (--compare) or all three engines (--compare-all)
./modules/alias_analysis/build/alias_analysis_demo.exe --compare
./modules/alias_analysis/build/alias_analysis_demo.exe --compare-all
```

Walkthrough order for quick demonstration: inspect `include/alias_analysis.h` -> run `examples/input.cpp` -> compare algorithms with `--compare-all` -> run `cross_algorithm_test.exe` and `ctest`.

## 5. Representative Input / Output Example

For [examples/input.cpp](examples/input.cpp):

```cpp
int main() {
    int a = 10; int b = 20;
    int *p = &a; int *q = p; int *r = &b;
    *p = 50;
    int c = *q + *r;
    return 0;
}
```

Generated TAC (11 lines, identical across Sequential, Andersen, and Steensgaard):

```text
a = 10
b = 20
p = &a
q = p
r = &b
*p = 50
t1 = *q
t2 = *r
t3 = t1 + t2
c = t3
return 0
```

Points-to & alias output: `p -> {L1: a}`, `q -> {L1: a}`, `r -> {L2: b}`; `p, q : MustAlias (SameKnownSingleton)`, `p, r : NoAlias (DisjointKnownSets)`, `q, r : NoAlias (DisjointKnownSets)`. Scalar `*p = 50` writes through `p` without changing `PointsTo(p)`, and static analysis does not evaluate runtime integer arithmetic.

## 6. External Library Integration Overview

`include/alias_analysis.h` is the public header for the compiled static library target **`rkcc::alias_analysis`** (keep `src/` headers private; not header-only):

```cmake
add_subdirectory(modules/alias_analysis alias_analysis_build)
add_executable(my_tool main.cpp)
target_link_libraries(my_tool PRIVATE rkcc::alias_analysis)
```

Full API signatures and runnable C++ examples are in [docs/public_api_usage.md](docs/public_api_usage.md).

## 7. Testing Commands

```bash
ctest --test-dir modules/alias_analysis/build --output-on-failure
ctest --test-dir modules/alias_analysis/build -N
./modules/alias_analysis/build/cross_algorithm_test.exe
./modules/alias_analysis/build/cross_algorithm_focused_test.exe
```

## 8. Current Limitations

- **Supported Subset Only:** Unsupported constructs (arbitrary C++, `int**`, `nullptr`, arrays, structs, heap allocations, pointer arithmetic, `if`/`while`/`for` branches/loops, function calls, interprocedural analysis, optimizations, full recursive Steensgaard type unification) emit frontend diagnostics with `ok() == false`.
- **Pending Platform Checks:** Native Linux builds and runtime `ASan`/`UBSan` checks (`-lasan`/`-lubsan`) are **Not Run** on the Windows MinGW host (`clang++` and WSL unavailable).

## 9. Documentation Index

- [Architecture & IR Specification](docs/architecture.md) — End-to-end pipeline, frontend, typed IR, TAC formatting, CFG, and memory model
- [Analysis Algorithms & Soundness Design](docs/analysis_design.md) — Sequential, Andersen, and Steensgaard solvers, validity overlay, and alias rules
- [Public API & Integration Guide](docs/public_api_usage.md) — `#include "alias_analysis.h"`, `Analyzer`, `AnalysisResult`, CMake linking, and examples
- [Language & Grammar Specification](docs/language_specification.md) — Tier-1 subset, EBNF grammar, lexical rules, and deferred syntax
- [Testing & Verification Report](docs/testing.md) — 15-case / 45-execution E2E matrix, oracles, Release/Debug suites, audit findings, and pending checks
- [Requirements & Status](docs/requirements.md) — Mentor requirements, `FR`/`NFR` specs, traceability matrix, status, and deferred extensions
