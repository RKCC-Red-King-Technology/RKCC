# Requirements Specification, Traceability & Module Status

## 1. Original Mentor Requirements & Scope

Originating from mentor instructions at Red King Technology:
- **MR-1:** Implement static Alias Analysis targeting C/C++ source code.
- **MR-2:** Provide a reusable public `#include` header (`#include "alias_analysis.h"`) callable from external C++ programs.
- **MR-3:** Generate deterministic Three-Address Code (TAC) output.
- **MR-4 / MR-5:** Implement and compare Andersen's and Steensgaard's pointer analyses alongside the default Sequential analysis, validated with ~10–15 meaningful source-program test cases before PR merge.

**Implementation Scope:** Supports the documented Tier-1 straight-line `int`/`int*` C/C++ subset (`int main()`), not arbitrary ISO C++, using C++17 and the C++ Standard Library only (`rkcc::alias_analysis`).

---

## 2. Functional & Non-Functional Requirements

### 2.1 Functional Requirements (`FR-*`)
| ID | Capability | Priority | Implementation Summary |
| --- | --- | --- | --- |
| **FR-001..003** | File/string loading with 1-based `(file, line, col)` spans | Core | `SourceManager`, `SourceBuffer`, `SourceRange` |
| **FR-004..006** | Tokenization, `//`/`/* */` comments, invalid lexeme errors (`LEX-*`) | Core | `Lexer`, `Token` |
| **FR-007..010** | Recursive-descent AST for `int main()`, declarations, `&`/`*`/arith/`return` (`PAR-*`) | Core | `Parser`, `AstNode` (`unique_ptr`) |
| **FR-011..013** | Scoped `SymbolTable` (`SymbolId`), shadowing, strict `int`/`int*` rules (`SEM-*`) | Core | `SemanticAnalyzer`, `SemanticType` |
| **FR-014..016** | Typed structured IR (`IR-*`), non-colliding temps, canonical TAC formatting | Mandatory | `IRGenerator`, `IRValidator`, `TACFormatter` |
| **FR-017** | Basic-block CFG wrapper (`Entry`/`Normal`/`Exit`) & reachability (`CFG-*`) | Core | `CFGBuilder`, `CFGValidator` |
| **FR-018** | Abstract memory locations (`MemoryLocationId`, `StackScalar`, `StackPointer`, `Unknown`) | Core | `AbstractMemoryModel`, `MemoryModelBuilder` |
| **FR-019..021** | Points-to analysis & conservative `MustAlias`/`MayAlias`/`NoAlias` with uncertainty safety | Mandatory | `PointsToAnalysis`, `AliasAnalysis` |
| **FR-022** | Reusable `#include "alias_analysis.h"` public C++ API + `rkcc::alias_analysis` lib | Mandatory | `Analyzer`, `AnalysisResult` |
| **FR-024** | Selectable Andersen inclusion & Steensgaard unification solvers | Extended Core | `AndersenAnalysis`, `SteensgaardAnalysis`, `flow_insensitive_overlay.h` |
| **FR-023, FR-025** | Branching/loop CFG joins (`if`/`while`/`for`), `int**`, `nullptr`, structs/arrays, heap, calls, opts, Studio JSON | Deferred | Not implemented in Tier-1 |

### 2.2 Non-Functional Requirements (`NFR-*`)
- **NFR-001 (Soundness):** Never emit unsound `NoAlias` or `MustAlias` on uninitialized, unknown, expired, or multi-target pointers.
- **NFR-002 (Determinism):** Identical TAC, target ordering, equivalence-class numbering, and diagnostics across repeated runs.
- **NFR-003..007 (Modularity, Portability, Safety, Testability, Extensibility):** Warning-free `-Wall -Wextra -Wpedantic` C++17 static library with acyclic module layering, value/RAII/`shared_ptr` ownership, and isolated CTest unit + E2E suites.

---

## 3. Requirements Traceability Matrix

| Requirement | Implementation Component | Public Interface | Verification Evidence | Status | Known Limitations |
| --- | --- | --- | --- | --- | --- |
| Reusable C++ `#include` header | `src/api/analyzer.cpp`, `analysis_result.cpp` | `#include "alias_analysis.h"`, `rkcc::alias_analysis` | `public_api_test`, `external_consumer_test`, out-of-tree demo | Verified | Compiled static library + header, not header-only |
| C/C++ source analysis | `source/`, `lexer/`, `parser/`, `ast/`, `semantic/` | `analyzeSource()`, `analyzeFile()` | Frontend unit suites + `CASE-15` | Verified | Tier-1 `int`/`int*` straight-line subset only |
| Deterministic TAC output | `src/ir/`, `src/tac/tac_formatter.cpp` | `tacLines()`, `formatTAC()`, `printTAC()` | `tac_*_test` + cross-algorithm TAC invariance | Verified | Single-function straight-line TAC |
| Conservative alias classification | `src/alias/alias_engine.cpp`, `alias_validator.cpp` | `queryAlias()`, `pairwiseAliases()` | `alias_*_test`, `CASE-01..14` | Verified | `PartialAlias` deferred with structs/arrays |
| Andersen inclusion analysis | `src/andersen/` + `flow_insensitive_overlay.h` | `AnalysisAlgorithm::Andersen`, `formatConstraintsReport()` | `andersen_*_test`, 50-trial oracle, `CASE-01..15` | Verified | Tier-1 `AddressOf`/`Copy` (`*p=q` deferred) |
| Steensgaard unification analysis | `src/steensgaard/` + `flow_insensitive_overlay.h` | `AnalysisAlgorithm::Steensgaard`, `equivalenceClasses()` | `disjoint_set_test`, `steensgaard_*_test`, 60-trial oracle | Verified | Tier-1 DSU specialization (no recursive types) |
| 10–15 meaningful E2E test cases | [tests/end_to_end/cases/](../tests/end_to_end/cases/) | `Analyzer::analyzeFile` (`alias_analysis.h` only) | `cross_algorithm_test` (15 cases / 45 executions) + focused suite | Verified | Linux & ASan/UBSan pending CI |

---

## 4. Current Implementation Status, Deferred Features & Pending Review

- **Completed Locally (`feat/alias-analysis`):** Repository setup, requirements & architecture specs, frontend (`SourceManager`, `Lexer`, `Parser`/`AST`, `SemanticAnalyzer`/`SymbolTable`), typed `IR` & `TACFormatter`, `CFGBuilder`, `AbstractMemoryModel`, `Sequential` points-to analysis, `AliasAnalysis` + `alias_analysis.h` public API, `Andersen` inclusion solver, `Steensgaard` unification specialization, 15-case / 45-execution E2E suite, correctness audit (`AUD-TEST-001` fixed, zero production Tier-1 defects detected), and consolidated documentation.
- **Deferred Extensions:** Tier-2 control flow (`if`/`else`, `while`, `for` joins/loops), multi-level pointers (`int**`), `nullptr`, structs/arrays, heap allocation modeling, pointer arithmetic, interprocedural calls, compiler optimizations, controlled benchmarking, LLVM/Clang integration, and RKCC Studio Schema v1 adapter.
- **Pending Verification & Review (Not Completed):**
  - Native Linux build/CTest and runtime `ASan`/`UBSan` instrumentation (unavailable on Windows MinGW host).
  - Final upstream PR submission, mentor walkthrough, and merge approval.
