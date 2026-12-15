# RKCC Alias Analysis Engine

## Overview

`modules/alias_analysis/` is an independent C++17 module inside the Red King Compiler Collection (RKCC) for static Alias Analysis and Three-Address Code (TAC) generation.

## Original Mentor Requirements

1. Implement Alias Analysis in C/C++.
2. Provide a reusable `#include` header file (`alias_analysis.h`) callable from C++ programs.
3. Generate Three-Address Code (TAC) as output.

## Current Development Status

**Phase 8 — Abstract Memory Model and Straight-Line Points-to Analysis (Completed)**

- **Implemented:** Phase 0–7 pipeline plus Phase 8 `AbstractMemoryModel`, `MemoryModelBuilder`, `PointsToSet`, `PointerState`, `PointsToState`, `PointsToAnalysis`, `PointsToValidator`, and `PointsToPrinter` (`23/23` CTest suites passing).
- **Not Yet Implemented:** Alias classification (`MustAlias`, `MayAlias`, `NoAlias`), Andersen/Steensgaard/flow-sensitive joins, and `include/alias_analysis.h`.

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
- [IR & Three-Address Code Specification](docs/ir_and_tac_specification.md) — Structured IR opcodes, temporary naming, and TAC formatting rules
- [Memory, Points-to & Alias Analysis Design](docs/analysis_design.md) — Abstract memory model, transfer functions, soundness rules, and alias decision table
- [Public API & Diagnostics Design](docs/api_design.md) — `#include "alias_analysis.h"` design, structured results, and diagnostics model
- [Testing Strategy & Acceptance Cases](docs/testing_strategy.md) — CTest/TDD plan, end-to-end acceptance cases, and requirement traceability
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
