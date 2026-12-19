# RKCC Alias Analysis Engine

## Overview

`modules/alias_analysis/` is an independent C++17 module inside the Red King Compiler Collection (RKCC) for static Alias Analysis and Three-Address Code (TAC) generation.

## Original Mentor Requirements

1. Implement Alias Analysis in C/C++.
2. Provide a reusable `#include` header file (`alias_analysis.h`) callable from C++ programs.
3. Generate Three-Address Code (TAC) as output.

## Current Development Status

**Phase 13 — Final Correctness Audit & Regression Hardening (Completed)**

- **Implemented:** Full Tier-1 pipeline (`Sequential` straight-line flow-sensitive default, `Andersen` flow-insensitive inclusion-based solver, **and** `Steensgaard` flow-insensitive unification-based Disjoint-Set solver), deterministic TAC generation, CFG/Memory/Points-to/Andersen/Steensgaard validators, `MustAlias`/`MayAlias`/`NoAlias` classification, public `#include "alias_analysis.h"` + `rkcc_alias_analysis` (`rkcc::alias_analysis`) library, 15-case / 45-execution E2E verification, and full correctness audit (`42/42` Release & Debug CTest suites, GCC `-fanalyzer` clean).
- **Not Yet Implemented:** Phases 14–15 final walkthrough & PR prep, native Linux/sanitizer verification, general CFG branching/loop joins, multi-level pointers (`int**`), `nullptr`, structs/arrays, heap allocation, and interprocedural calls (deferred extensions).

## Architecture & Design Documentation

- [Requirements Specification](docs/requirements.md) — Mentor requirements, `FR-*` / `NFR-*` specs, and Phase 9 Core Milestone criteria
- [Language, Lexical & Grammar Specification](docs/language_specification.md) — Supported C/C++ subset, token categories, EBNF grammar, and precedence
- [System Architecture](docs/architecture.md) — RKCC assessment, pipeline diagram, component contracts, AST, Symbol Table, and CFG design
- [Lexical Analysis Implementation](docs/lexical_analysis.md) — SourceManager, DiagnosticEngine, Token, and Lexer design
- [Syntax Analysis & AST Implementation](docs/syntax_analysis.md) — Recursive Descent Parser, AST nodes, precedence, and error recovery
- [Semantic Analysis & Symbol Table](docs/semantic_analysis.md) — Semantic types, `SymbolId`, scoping, type checking, and diagnostics
- [Intermediate Representation Implementation](docs/intermediate_representation.md) — Typed non-SSA IR, operands, lowering, scope events, and validator
- [Three-Address Code Generation](docs/three_address_code.md) — Deterministic TAC formatter, collision-free naming, and line metadata mapping
- [Control Flow Graph Construction](docs/control_flow_graph.md) — Basic blocks, directed edges, BFS reachability, CFG validator invariants, and DOT export
- [Abstract Memory Model](docs/abstract_memory_model.md) — `MemoryLocationId`, `AbstractObject`, symbol/scope mapping, and deterministic builder
- [Points-to Analysis Implementation](docs/points_to_analysis.md) — `PointsToSet`, conservative `PointerState`, straight-line transfers, snapshots, and validation
- [Core Alias Analysis](docs/alias_analysis.md) — `MustAlias` / `MayAlias` / `NoAlias` decision rules, soundness invariants, and complexity
- [Andersen's Inclusion Analysis](docs/andersen_analysis.md) — Flow-insensitive constraints, inclusion graph, worklist fixed-point solver, and complexity
- [Steensgaard's Unification Analysis](docs/steensgaard_analysis.md) — Flow-insensitive Disjoint-Set unification solver, 3-algorithm comparison, and complexity
- [Public API & Integration Guide](docs/public_api_usage.md) — `#include "alias_analysis.h"`, `Analyzer`, `AnalysisResult`, and external CMake linking
- [IR & Three-Address Code Specification](docs/ir_and_tac_specification.md) — Structured IR opcodes, temporary naming, and TAC formatting rules
- [Memory, Points-to & Alias Analysis Design](docs/analysis_design.md) — Abstract memory model, transfer functions, soundness rules, and alias decision table
- [Public API & Diagnostics Design](docs/api_design.md) — `#include "alias_analysis.h"` design, structured results, and diagnostics model
- [Testing Strategy & Acceptance Cases](docs/testing_strategy.md) — CTest/TDD plan, end-to-end acceptance cases, and requirement traceability
- [Comprehensive Verification Report](docs/comprehensive_testing.md) — 15-case / 45-execution cross-algorithm E2E testing, Release/Debug evidence, and limitations
- [End-to-End Test Case Matrix](docs/test_case_matrix.md) — Expected vs. actual Sequential, Andersen, and Steensgaard matrix across Cases 01–15
- [Correctness Audit & Reliability Report](docs/correctness_audit.md) — Systematic invariant audit, static analysis, safety inspection, and regression results
- [Development Roadmap](docs/roadmap.md) — 21-phase master plan and Phase 9 core milestone targets

## Proposed Technical Configuration

- **Parent Project:** RKCC
- **Module Location:** `modules/alias_analysis/`
- **Language:** C++17
- **Build System:** CMake (`>= 3.16`) with Ninja generator
- **Testing:** CTest
- **Initial Dependencies:** C++ Standard Library only

## Build and Test Instructions

Out-of-source CMake + Ninja + CTest build from the RKCC repository root:

```bash
cmake -G Ninja -S modules/alias_analysis -B modules/alias_analysis/build
cmake --build modules/alias_analysis/build
ctest --test-dir modules/alias_analysis/build --output-on-failure
```

For multi-configuration generators (such as Visual Studio):

```bash
cmake --build modules/alias_analysis/build --config Debug
ctest --test-dir modules/alias_analysis/build -C Debug --output-on-failure
```

## Known Limitations

- The compiler frontend, IR/TAC pipeline, and alias analysis engine are designed in `docs/` but **not yet implemented**.
- The current `smoke_test.cpp` validates only the C++17 compiler toolchain and CMake/CTest configuration.
