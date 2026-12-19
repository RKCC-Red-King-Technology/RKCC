# Development Roadmap — RKCC Alias Analysis Engine

## 1. Current Status
- **Phase 0 (Repository Synchronization and Setup):** Completed (`075ef11`).
- **Phase 1 (Requirements and Architecture):** Completed (`091581a`).
- **Phase 2 (Lexical Analysis, Source Management, and Diagnostics):** Completed (`c4acdb9`).
- **Phase 3 (Syntax Analysis and AST):** Completed (`0b0f00d`).
- **Phase 4 (Semantic Analysis, Symbol Table, and Type System):** Completed (`d832a42`).
- **Phase 5 (Intermediate Representation):** Completed (`e8bffa8`).
- **Phase 6 (Three-Address Code Generation):** Completed (`17353ac`).
- **Phase 7 (Control Flow Graph):** Completed (`5bbecdc`).
- **Phase 8 (Memory and Points-to Model):** Completed (`e9b51bb`).
- **Phase 9 (Core Alias Analysis & Public Header — Core Milestone):** Completed (`8d67bf2`).
- **Phase 10 (Andersen's Inclusion-Based Analysis):** Completed (`ConstraintBuilder`, `ConstraintGraph`, `AndersenSolver`, `AndersenAnalysis`, `AndersenValidator`, `AnalysisAlgorithm::Andersen` + differential/15-scenario tests).
- **Phase 11 (Steensgaard's Unification-Based Analysis):** Completed (`DisjointSet`, `SteensgaardSolver`, `SteensgaardAnalysis`, `SteensgaardValidator`, `SteensgaardPrinter`, `AnalysisAlgorithm::Steensgaard`, `equivalenceClasses()`, 3-algorithm comparison + connected-components oracle/15-scenario tests).
- **Phase 12 (Comprehensive 15-Case E2E & Cross-Algorithm Verification):** Completed (`210814e` — 15 independent fixture cases x 3 algorithms = 45 primary executions via public `alias_analysis.h`, focused edge/differential tests, Release & Debug `42/42` CTest verification).
- **Phase 13 (Final Correctness Audit & Regression Hardening):** Completed (systematic audit across all subsystems, GCC `-fanalyzer` clean across all 44 `src/` files, fixed temporary-vector dangling pointer in E2E harness, added boundary/lifetime stress tests, zero production defects in Tier-1 scope).
- **Phases 14–15 & Deferred Extensions:** Not Started.

## 2. Core Deliverable Milestone
**Phase 9** delivers the first complete, mentor-ready milestone: an external C++ program including `"alias_analysis.h"` analyzes real Tier-1 C/C++ programs, emits deterministic TAC, computes straight-line points-to sets, classifies `MustAlias` / `MayAlias` / `NoAlias`, and passes all acceptance cases (`TC-E2E-001` through `TC-NEG-005`).

---

## 3. Master Phase Plan

| Phase | Name | Category | Dependencies | Key Deliverables & Acceptance Criteria |
| --- | --- | --- | --- | --- |
| **Phase 0** | Repository Synchronization and Setup | Mandatory | None | Fork sync, `feat/alias-analysis`, CMake/Ninja/CTest smoke test (`Completed`) |
| **Phase 1** | Requirements and Architecture | Mandatory | Phase 0 | Requirements, language spec, architecture, IR/TAC, analysis, API, test plan (`Completed`) |
| **Phase 2** | Lexical Analysis | Mandatory | Phase 1 | `SourceManager`, `DiagnosticEngine`, `Lexer` + unit tests for tokens/comments/errors (`Completed`) |
| **Phase 3** | Syntax Analysis and AST | Mandatory | Phase 2 | AST nodes (`unique_ptr`), recursive-descent `Parser` + precedence/error tests (`Completed`) |
| **Phase 4** | Semantic Analysis | Mandatory | Phase 3 | Scoped `SymbolTable` (`SymbolId`), type checks (`int` vs `int*`), semantic tests (`Completed`) |
| **Phase 5** | Intermediate Representation | Mandatory | Phase 4 | Typed `IRProgram`, `IRInstruction` (`AddressOf`/`Copy`/`Load`/`Store`/`Assign`/`BinaryOp`), lowering tests (`Completed`) |
| **Phase 6** | Three-Address Code Generation | Mandatory | Phase 5 | `TACFormatter` with collision-free temps & deterministic output matching spec (`Completed`) |
| **Phase 7** | Control Flow Graph | Mandatory | Phase 5 | `BasicBlock`, `ControlFlowGraph`, `CFGBuilder`, `CFGValidator`, `CFGPrinter` + CFG tests (`Completed`) |
| **Phase 8** | Memory and Points-to Model | Mandatory | Phase 7 | `AbstractMemoryModel` + sequential straight-line `PointsToAnalysis` + transfer tests (`Completed`) |
| **Phase 9** | Core Alias Analysis | Mandatory | Phase 6, 8 | `AliasAnalysis`, `include/alias_analysis.h`, `rkcc_alias_analysis` lib, full E2E acceptance suite (`Completed`) |
| **Phase 10** | Andersen's Pointer Analysis | Core Ext. | Phase 9 | Constraint extractor, inclusion graph, monotone worklist solver, uncertainty overlay, 15 scenarios + differential oracle (`Completed`) |
| **Phase 11** | Steensgaard's Pointer Analysis | Core Ext. | Phase 9 | Union-find unification solver + Sequential vs. Andersen vs. Steensgaard comparison (`Completed`) |
| **Phase 12** | Comprehensive 15-Case E2E Verification | Mandatory | Phase 10, 11 | Full 15-case cross-algorithm end-to-end verification suite (`Completed`) |
| **Phase 13** | Correctness Audit and Regression Testing | Mandatory | Phase 12 | Full subsystem audit, `-fanalyzer` static analysis, test hardening, Release & Debug verification (`Completed`) |
| **Phase 14** | Final Documentation and Demonstration | Mandatory | Phase 13 | Complete docs sync, side-by-side demos, mentor walkthrough prep |
| **Phase 15** | Pull Request and Mentor Review | Mandatory | Phase 14 | Upstream compatibility check, PR preparation, and mentor review |
| **Deferred** | Flow-Sensitive Joins / Advanced Memory / Interprocedural / Opts | Future Ext. | Phase 15+ | Tier-2 `if`/`while` joins, `int**`/`nullptr`/structs/heap, call graphs, opt passes, Studio Schema v1 adapter |
