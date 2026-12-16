# Requirements Specification — RKCC Alias Analysis Engine

## 1. Project Objectives and Mentor Requirements

### 1.1 Original Mentor Requirements
The project originates from the following mentor directives at Red King Technology:
> "now, start some alias analysis in C/C++"
> "create an #include file for calling it in cpp programs, and it should give output as an 3-address code..."

From these directives, the **Mandatory** requirements are:
1. **MR-1:** Implement static Alias Analysis targeting C/C++ source code.
2. **MR-2:** Provide a reusable public header file (`#include "alias_analysis.h"`) callable from external C++ programs.
3. **MR-3:** Generate deterministic Three-Address Code (TAC) as an explicit output.

### 1.2 Engineering Decisions vs. Optional Extensions
- **Engineering Decisions (Core):** Use C++17, CMake/Ninja/CTest, C++ Standard Library only, and a modular custom compiler frontend over a well-defined C/C++ subset so that analysis operates on real parsed programs without external LLVM/Clang dependencies.
- **Not Mandated Initially:** Complete ISO C++ support, header-only implementation, LLVM/Clang integration, or immediate coupling into Java-based RKCC modules.
- **Optional / Future Extensions:** Andersen's and Steensgaard's pointer analyses, full CFG flow-sensitive analysis (`if`/`while`/`for`), structs/arrays/heap modeling, interprocedural analysis, alias-driven optimizations, and RKCC Studio Schema v1 JSON integration.

---

## 2. Priority Categories

| Priority | Meaning |
| --- | --- |
| **Mandatory** | Directly required to satisfy original mentor instructions |
| **Core** | Essential engineering capability required for the Phase 9 Core Milestone |
| **Optional** | Valuable refinement planned after the Core Milestone |
| **Future Extension** | Advanced compiler/analysis feature beyond initial internship core scope |

---

## 3. Functional Requirements

### 3.1 Source Input
| ID | Description | Priority | Expected Behavior | Dependencies | Acceptance Criteria | Phase |
| --- | --- | --- | --- | --- | --- | --- |
| **FR-001** | Accept source code from a file path | Core | Read UTF-8/ASCII text from disk into memory | None | Valid file loads cleanly; missing/unreadable file emits `SRC` error | Phase 2 |
| **FR-002** | Accept source code from an in-memory string | Core | Wrap string buffer with virtual filename `<string>` | None | String inputs analyze identically to equivalent files | Phase 2 |
| **FR-003** | Preserve source locations | Core | Track 1-based line and column offsets per buffer | FR-001, FR-002 | Diagnostics and AST/IR nodes report exact file, line, column | Phase 2 |

### 3.2 Lexical Analysis
| ID | Description | Priority | Expected Behavior | Dependencies | Acceptance Criteria | Phase |
| --- | --- | --- | --- | --- | --- | --- |
| **FR-004** | Tokenize keywords, identifiers, integer literals, operators, delimiters | Core | Produce `Token` stream with lexeme and span | FR-003 | All Tier-1 tokens recognized accurately | Phase 2 |
| **FR-005** | Skip whitespace and `//`, `/* */` comments | Core | Advance line/column without emitting comment tokens | FR-003 | Unterminated `/*` emits lexical error | Phase 2 |
| **FR-006** | Diagnose invalid or unsupported characters | Core | Emit structured lexical diagnostic with location | FR-003 | Invalid symbols produce `LEX` error, never crash | Phase 2 |

### 3.3 Syntax Analysis and AST
| ID | Description | Priority | Expected Behavior | Dependencies | Acceptance Criteria | Phase |
| --- | --- | --- | --- | --- | --- | --- |
| **FR-007** | Parse `int main() { ... }` and compound blocks | Core | Build `Program` and `FunctionDeclaration` AST | FR-004 | Valid Tier-1 functions parse cleanly | Phase 3 |
| **FR-008** | Parse scalar and pointer declarations (`int a;`, `int *p = &a;`) | Core | Represent type and optional initializer in AST | FR-004 | Scalar and single-level pointer decls parsed | Phase 3 |
| **FR-009** | Parse assignments, dereference stores (`*p = expr;`), and `return` | Core | Validate syntactic lvalue targets and statement semicolons | FR-004 | Missing `;` or malformed statement emits `SYN` error | Phase 3 |
| **FR-010** | Parse `&`, `*`, unary `+`/`-`, binary `+ - * / %`, and parentheses | Core | Construct AST respecting C precedence and associativity | FR-004 | Nested expressions and `*p + *q` build correct AST | Phase 3 |

### 3.4 Semantic Analysis and Symbol Table
| ID | Description | Priority | Expected Behavior | Dependencies | Acceptance Criteria | Phase |
| --- | --- | --- | --- | --- | --- | --- |
| **FR-011** | Maintain scoped symbol table with unique `SymbolId` | Core | Track variable declarations, scope IDs, and types | FR-007, FR-008 | Shadowing in nested blocks resolves cleanly; duplicates in same scope fail | Phase 4 |
| **FR-012** | Detect undeclared identifier use | Core | Emit `SEM` error on reference before declaration | FR-011 | Undeclared symbols fail semantic stage | Phase 4 |
| **FR-013** | Validate type compatibility for assignments, `&`, `*`, arithmetic | Core | Enforce `int` vs `int*` rules (e.g., disallow `*a` on `int`, `&(a+1)`, `p + q`) | FR-011 | Ill-typed operations emit `SEM` error with location | Phase 4 |

### 3.5 Intermediate Representation and Three-Address Code
| ID | Description | Priority | Expected Behavior | Dependencies | Acceptance Criteria | Phase |
| --- | --- | --- | --- | --- | --- | --- |
| **FR-014** | Lower validated AST to structured typed IR | Core | Emit normalized instructions (`Assign`, `AddressOf`, `Copy`, `Load`, `Store`, `BinaryOp`, `Return`) | FR-011–FR-013 | Every AST statement lowers deterministically | Phase 5 |
| **FR-015** | Introduce unique temporary variables for nested expressions | Core | Flatten complex expressions into <= 3-address form | FR-014 | Temp names never collide with source identifiers | Phase 5–6 |
| **FR-016** | Format deterministic human-readable TAC text | Mandatory | Render structured IR as ordered TAC lines | FR-014, FR-015 | Representative program produces expected TAC lines | Phase 6 |

### 3.6 Control Flow Graph, Memory Model, Points-to, and Alias Analysis
| ID | Description | Priority | Expected Behavior | Dependencies | Acceptance Criteria | Phase |
| --- | --- | --- | --- | --- | --- | --- |
| **FR-017** | Construct basic-block CFG wrapper over IR | Core | Represent single entry/exit block for straight-line code; multi-block later | FR-014 | Straight-line IR maps to 1 basic block | Phase 7 |
| **FR-018** | Represent abstract memory locations (`MemoryLocationId`, `UnknownMemory`) | Core | Abstract stack objects without runtime addresses | FR-011, FR-014 | Scalar variables and targets map to stable abstract IDs | Phase 8 |
| **FR-019** | Compute points-to sets over straight-line IR | Core | Propagate `{obj}` on `AddressOf`, `Copy`, reassignment; handle `*p = v` soundly | FR-017, FR-018 | `p = &a; q = p; p = &b;` yields `p->{b}, q->{a}` | Phase 8 |
| **FR-020** | Classify pointer alias queries (`MustAlias`, `MayAlias`, `NoAlias`) | Mandatory | Derive classification conservatively at program points | FR-019 | `MustAlias`/`NoAlias`/`MayAlias` match correctness rules | Phase 9 |
| **FR-021** | Handle unknown, uninitialized, or null pointers conservatively | Core | Classify uncertain/uninitialized queries as `MayAlias` (never unsound `NoAlias`) | FR-019, FR-020 | Uninitialized pointer queries return `MayAlias` + warning/note | Phase 9 |

### 3.7 Public Library Interface and Extensions
| ID | Description | Priority | Expected Behavior | Dependencies | Acceptance Criteria | Phase |
| --- | --- | --- | --- | --- | --- | --- |
| **FR-022** | Expose `#include "alias_analysis.h"` public C++ API | Mandatory | Provide `Analyzer`, `AnalysisResult`, TAC, points-to, alias queries, diagnostics | FR-016, FR-020 | External C++ test program links and analyzes source files | Phase 9 |
| **FR-023** | Support control flow (`if`/`else`/`while`/`for`) in CFG & analysis | Optional | Lower branches/loops to CFG and perform join/fixed-point analysis | FR-017, FR-020 | Branching pointer reassignment yields `MayAlias` | Phase 12 |
| **FR-024** | Support Andersen's and Steensgaard's pointer analyses | Optional | Selectable analysis algorithm via `AnalysisOptions` | FR-019 | Configurable algorithm selection in API | Phase 10–11 |
| **FR-025** | Support arrays, structs, heap, interprocedural, optimizations, RKCC Studio JSON | Future Extension | Extend memory model, call graph, opt passes, and CLI JSON | FR-022 | Documented in roadmap phases 13–21 | Phase 13–20 |

---

## 4. Non-Functional Requirements

| ID | Category | Requirement | Verification Method |
| --- | --- | --- | --- |
| **NFR-001** | Correctness | Preserve source semantics and never emit unsound `NoAlias` or `MustAlias` | Negative/soundness test suite |
| **NFR-002** | Correctness | Deterministic TAC, points-to ordering, and diagnostic ordering across runs | Determinism tests |
| **NFR-003** | Maintainability | Clean C++17 modules with acyclic dependencies and RAII ownership | Code review & CMake target separation |
| **NFR-004** | Portability | Compile cleanly on Windows (MinGW/MSVC) and Linux (GCC/Clang) using C++17 stdlib | Cross-platform CMake/CTest builds |
| **NFR-005** | Reliability | Zero undefined behavior, zero crashes on malformed input, strict warning flags (`-Wall -Wextra -Wpedantic`) | Negative input tests & warning-free builds |
| **NFR-006** | Testability | Every pipeline stage testable in isolation and end-to-end via CTest | CTest unit + integration suite |
| **NFR-007** | Extensibility | Pluggable analysis passes and IR/CFG extensibility without rewriting lexer/parser | Interface review |
| **NFR-008** | Performance | Avoid redundant string copying (`std::string_view` / ID-indexed tables); benchmark scalability in Phase 19 | Phase 19 benchmarks (no premature optimization) |

---

## 5. Core Deliverable Acceptance Criteria (Phase 9)

The Phase 9 Core Milestone is satisfied when an external C++ program including `alias_analysis.h` can:
1. Load a real Tier-1 C/C++ source file or string.
2. Reject invalid syntax/semantics with accurate source-located diagnostics.
3. Produce deterministic Three-Address Code matching the input program's semantics.
4. Compute accurate points-to sets across address-of, copy, reassignment, load, and store operations.
5. Answer `MustAlias`, `MayAlias`, and `NoAlias` queries conservatively and pass all end-to-end acceptance tests in [testing_strategy.md](testing_strategy.md).
