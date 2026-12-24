# System Architecture & IR Specification — RKCC Alias Analysis Engine

## 1. Existing RKCC Context & Design Selection

Existing RKCC modules (`modules/javacompiler/`, `modules/studio/`, `modules/boolean/`, `modules/string/`, `src/java/editor/`) are Java-based and preserved untouched. This C++17 module (`modules/alias_analysis/`) implements a self-contained custom frontend and analysis pipeline using only the C++ Standard Library—avoiding JVM/JNI coupling and heavy LLVM/Clang dependencies while remaining independently buildable (`rkcc::alias_analysis`).

---

## 2. End-to-End Compiler Analysis Pipeline

```mermaid
flowchart TD
    Src["C/C++ Source (File or String)"] --> SM["SourceManager"]
    SM --> Lex["Lexer"]
    Lex --> Par["Recursive-Descent Parser"]
    Par --> AST["AST (unique_ptr tree)"]
    AST --> Sem["SemanticAnalyzer + SymbolTable"]
    Sem --> IR["IRGenerator -> Typed Structured IR"]
    IR --> TAC["TACFormatter (Textual Projection)"]
    IR --> CFG["CFGBuilder (Basic Blocks)"]
    CFG --> Mem["AbstractMemoryModel"]
    Mem --> Sel{"AnalysisAlgorithm Selection"}
    Sel -->|"Sequential (Default)"| Seq["Sequential PointsToAnalysis"]
    Sel -->|"Andersen"| And["Andersen Solver + Shared Validity Overlay"]
    Sel -->|"Steensgaard"| Ste["Steensgaard DSU + Shared Validity Overlay"]
    Seq --> AA["AliasAnalysis"]
    And --> AA
    Ste --> AA
    TAC --> Res["AnalysisResult (shared_ptr handle)"]
    AA --> Res
    Diag["Diagnostics (Errors / Warnings / Notes)"] --> Res
    Res --> API["Public C++ API (include/alias_analysis.h)"]
```

**Critical Architecture Contracts:**
- **Structured IR vs. Formatted TAC:** `TACFormatter` is a pure textual projection of validated `IRProgram`. **All CFG construction, memory modeling, and points-to/alias analyses consume structured IR directly—never by reparsing formatted TAC text.**
- **Fail-Closed Propagation:** Fatal diagnostics from `SourceManager`, `Lexer`, `Parser`, `SemanticAnalyzer`, `IRValidator`, `CFGValidator`, or solver validators halt downstream stages so `AnalysisResult::ok()` is `false` with empty TAC and empty analysis state.
- **Value Ownership:** `AST` uses `std::unique_ptr`; `IRProgram`, `ControlFlowGraph`, `AbstractMemoryModel`, and `PointsToState` snapshots are value-owned; `AnalysisResult` holds immutable `std::shared_ptr<const detail::AnalysisResultData>` independent of `Analyzer` and caller strings.

---

## 3. Frontend Stages

| Stage | Modules (`src/`) | Key Responsibilities & Limits | Diagnostics |
| --- | --- | --- | --- |
| **Source** | `source/` | Value-owned UTF-8/ASCII `SourceBuffer`s with 1-based `(file, line, col)` spans | `API-001` |
| **Lexer** | `lexer/` | Scans keywords (`int`, `return`), identifiers, raw decimal ints, operators (`* & = + - / %`), `//` and `/* */`; maximal-munch rejects unsupported `++`, `==`, `#`, quotes, floats | `LEX-001`..`LEX-006` |
| **Parser & AST** | `ast/`, `parser/` | LL(1)/LL(2) recursive-descent building `ProgramNode`, `FunctionDeclarationNode`, `VariableDeclarationNode`, statements/expressions; `kMaxNestingDepth = 256`; panic recovery | `PAR-001`..`PAR-010` |
| **Semantic & Symbols** | `semantic/` | Scoped stack (`ScopeGuard`, persistent monotonic `SymbolId` `1..N`); enforces `int`/`int*` equality, `&` on direct `int` identifier (`&p` and `&*p` rejected), `*` on `int*`, checked signed 32-bit literals (`[-2147483648, 2147483647]`), `int* = 0` rejected, iterative deep-binary walk | `SEM-001`..`SEM-012` |

---

## 4. Typed Structured IR & Three-Address Code (TAC)

### 4.1 Structured IR Model (`src/ir/`)
Non-SSA, value-owned `IRProgram` / `IRFunction` pairing monotonic `InstructionId` (`1..N`) with `ProgramPoint` (`0..N-1`), `SourceRange`, `ScopeId`, ordered `IRScopeEvent`s (`ScopeEnter`, `VariableDeclared`, `ScopeExit`), `IRSymbolInfo`, and `IRTempInfo`:
- **Operands (`std::variant` + `SemanticType`):** `IRSymbolRef` (`SymbolId`), `IRTempRef` (`TempId`), and `IRIntConstant` (`int32_t`, representing `INT32_MIN` directly without intermediate positive overflow).
- **Instruction Opcodes:** `Assign` (scalar constant/copy), `AddressOf` (`p = &a`), `Copy` (`q = p`), `Load` (`t = *p`), `Store` (`*p = v`), `BinaryOp` (`+ - * / %`), `UnaryOp` (`+ -`), and `Return`.
- **Policy:** Uninitialized declarations emit `VariableDeclared` events without fabricated assignments; post-return source statements remain represented in `IRFunction`; `IRValidator` (`IR-001`..`IR-009`) verifies operand types, temp def-before-use, unique IDs, and balanced scope events.

### 4.2 Deterministic TAC Formatting (`src/tac/`)
- Left-to-right binary lowering with one operation per line (`<dst> = <lhs> <op> <rhs>`, `<dst> = &<target>`, `<dst> = *<ptr>`, `*<ptr> = <val>`, `return <val>`). Chained dereferences always flatten through temporaries (`t1 = *q`, `t2 = *r`, `t3 = t1 + t2`).
- **Collision-Safe Naming (`TACNamingTable`):** Source shadows disambiguate cleanly (`a`, `a_1`); temporaries render `t1, t2, ...` or `_t1` if a source variable already uses `t1`, preventing collisions (`TAC-001`..`TAC-005`).

---

## 5. Control Flow Graph (`src/cfg/`)

- `CFGBuilder` partitions validated `IRFunction` slices linearly into `BasicBlock`s (`Entry`, `Normal`, `Exit`) with `CFGEdge`s (`EntryTransfer`, `Fallthrough`, `ReturnToExit`), closes a `Normal` block after each `Return`, and runs BFS reachability from `Entry` in $O(N + B + E)$ time.
- Post-return dead instructions stay preserved in `reachable == false` `Normal` blocks—excluded from Sequential transfer execution and advanced constraint extraction—and rejected for point queries (`UnreachableProgramPoint`).
- `CFGValidator` enforces `CFG-001`..`CFG-010` (synthetic entry/exit endpoints, matching `edges()`/`predecessors`/`successors`, full instruction coverage, accurate BFS `reachable` flags); `CFGPrinter` exports deterministic text and Graphviz DOT.

---

## 6. Abstract Memory Model (`src/memory/`)

- Static analysis assigns compile-time `MemoryLocationId`s (`1..N`, `kInvalidMemoryLocationId = 0`) sorted deterministically by `SymbolId` ($O(M \log M)$ construction, $O(1)$ average lookup):
  - `ObjectKind::StackScalar` (`int` storage), `ObjectKind::StackPointer` (`int*` variable slot), `ObjectKind::Unknown` (`isSummary = true`), and reserved `ObjectKind::Null`.
- **Storage vs. Pointee Separation:** Pointer variable `p` occupies its own `StackPointer` slot, distinct from its target `StackScalar` (`PointsTo(p)` stores `{loc(a)}`, never `loc(p)`).
- Shadowed inner-block variables receive distinct `MemoryLocationId`s with independent `ScopeId`s; compiler temporaries are excluded from source-level addressable objects (`MEM-001`..`MEM-004`).

---

## 7. Module Directory Structure

```text
modules/alias_analysis/
├── include/alias_analysis.h    # Public API header
├── src/
│   ├── source/                 # SourceManager & SourceRange
│   ├── diagnostics/            # DiagnosticEngine
│   ├── lexer/                  # Token & Lexer
│   ├── ast/                    # AstNode hierarchy & AstPrinter
│   ├── parser/                 # Recursive-Descent Parser
│   ├── semantic/               # SemanticType, SymbolTable, SemanticAnalyzer
│   ├── ir/                     # Typed IR, IRGenerator, IRValidator, IRPrinter
│   ├── tac/                    # TACFormatter & TACNamingTable
│   ├── cfg/                    # ControlFlowGraph, CFGBuilder, CFGValidator, CFGPrinter
│   ├── memory/                 # AbstractMemoryModel & MemoryModelBuilder
│   ├── points_to/              # Sequential PointsToAnalysis & flow_insensitive_overlay.h
│   ├── andersen/               # ConstraintBuilder, ConstraintGraph, AndersenSolver/Validator
│   ├── steensgaard/            # DisjointSet, SteensgaardSolver, SteensgaardAnalysis/Validator
│   ├── alias/                  # AliasAnalysis engine & AliasPrinter
│   └── api/                    # Analyzer & AnalysisResult implementation
├── tests/                      # Unit, integration, oracle, end-to-end & consumer suites
├── examples/                   # Standalone CMake consumer & alias_analysis_demo
└── docs/                       # Consolidated documentation set
```
