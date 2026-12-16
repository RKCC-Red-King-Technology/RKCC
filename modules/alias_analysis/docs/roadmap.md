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
- **Phase 9 (Core Alias Analysis & Public Header — Core Milestone):** Completed (`AliasAnalysis`, `include/alias_analysis.h`, `Analyzer`, `AnalysisResult`, `rkcc_alias_analysis` + consumer verification).
- **Phases 10–21:** Not Started.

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
| **Phase 10** | Andersen's Pointer Analysis | Optional | Phase 8 | Flow-insensitive inclusion-based solver + precision comparison tests |
| **Phase 11** | Steensgaard's Pointer Analysis | Optional | Phase 8 | Union-find unification solver + tests |
| **Phase 12** | Flow-Sensitive Alias Analysis | Optional | Phase 7, 8 | Tier-2 `if`/`else`/`while`/`for` grammar, CFG edges, worklist fixed-point join solver |
| **Phase 13** | Advanced Memory Analysis | Future Ext. | Phase 12 | Multi-level pointers (`int**`), `nullptr`, arrays/structs, `PartialAlias` |
| **Phase 14** | Interprocedural Alias Analysis | Future Ext. | Phase 12 | Multi-function calls, call graph, parameter/return binding |
| **Phase 15** | Public Header and Library API Refinement | Optional | Phase 9 | Multi-function / program-point query polish, CMake install/package targets |
| **Phase 16** | Alias-Based Compiler Optimizations | Future Ext. | Phase 9/12 | Sound dead-store elimination / redundant load elimination gated by alias proofs |
| **Phase 17** | Diagnostics and Reporting | Optional | Phase 9 | Richer source spans, JSON/structured reporting |
| **Phase 18** | Comprehensive Testing and Validation | Mandatory (Ongoing) | Phase 9+ | Fuzz/randomized differential tests and expanded regression suite |
| **Phase 19** | Performance Benchmarking | Optional | Phase 9/12 | `benchmarks/` harness measuring time, memory, and solver convergence |
| **Phase 20** | RKCC Integration and Compatibility Review | Optional | Phase 9 | CLI adapter matching RKCC Studio Schema v1 (`ir` with `formatId: "tac"`) & upstream check |
| **Phase 21** | Documentation and Release Preparation | Mandatory (Before PR) | Phase 9+ | Final docs sync, upstream compatibility audit, PR readiness review |
