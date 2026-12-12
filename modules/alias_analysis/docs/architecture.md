# System Architecture — RKCC Alias Analysis Engine

## 1. Existing RKCC Architecture Assessment

| Existing Module | Path | Language / Build | Responsibility | Reusability for Alias Analysis |
| --- | --- | --- | --- | --- |
| **JavaCompiler** | `modules/javacompiler/` | Java 17 / Maven | Java-to-x86-64 NASM compiler (`Lexer`, `Parser`, `SemanticAnalyzer`, `PeepholeOptimizer`, `CompilerCli`) | No direct code reuse (Java language & Java-only grammar); provides reference design for stage isolation & diagnostics |
| **RKCC Studio** | `modules/studio/` | Java 21 + JavaFX / Maven | Desktop IDE with Schema v1 JSON compiler integration (`M06B_INTEGRATION_PROTOCOL.md`) | Future UI consumer; Schema v1 `"ir"` (`formatId: "tac"`) & `"diagnostics"` guide future CLI JSON export (Phase 20) |
| **Boolean Prototype** | `modules/boolean/` | Java 21 / Scripts | Standalone boolean type prototype | Unrelated; preserved untouched |
| **String Prototype** | `modules/string/` | Java / Scripts | Standalone string type prototype | Unrelated; preserved untouched |
| **Legacy Editor** | `src/java/editor/` | Java | Legacy Swing editor | Unrelated; preserved untouched |

**Conclusion:** No C/C++ frontend, IR, or pointer analysis infrastructure exists in RKCC. All existing modules are Java-based and preserved untouched. Placing this C++17 library at `modules/alias_analysis/` aligns with RKCC's `modules/<name>/` convention.

---

## 2. Architectural Alternatives & Selection

| Criterion | Approach A: Reuse RKCC Java Modules | Approach B: Lightweight Custom C++17 Frontend | Approach C: Clang / LLVM |
| --- | --- | --- | --- |
| **C/C++ Pointer Parsing** | Not supported (Java-only) | Full control for documented subset | Complete C/C++ |
| **Dependencies** | JDK / JVM (cross-language JNI friction) | C++17 Standard Library only | Multi-GB LLVM/Clang SDK, complex Windows/Linux linkage |
| **TAC Output Control** | Generates NASM, not C/C++ TAC | Native structured IR → clean TAC | LLVM IR is SSA register-based, distinct from classic TAC |
| **Learning & Transparency** | Low for C++ pointers | High (every compiler stage visible & testable) | Obscured behind LLVM pass manager |
| **RKCC Module Independence** | Coupled to Java | Standalone CMake/CTest library (`alias_analysis.h`) | Heavy external CI burden |

**Selected Architecture (Approach D + Approach B):** Implement `modules/alias_analysis/` as an independently buildable **C++17 library** with a **modular custom frontend and analysis pipeline** using only the C++ Standard Library. No external dependencies (LLVM/Clang/Flex/Bison) are introduced.

---

## 3. End-to-End Compiler Analysis Pipeline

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
    Mem --> PTA["PointsToAnalysis"]
    PTA --> AA["AliasAnalysis"]
    TAC --> Res["AnalysisResult"]
    AA --> Res
    Diag["Diagnostics (Errors / Warnings / Notes)"] --> Res
    Res --> API["Public C++ API (alias_analysis.h)"]
```

### Key Pipeline Contracts
- **TAC vs. IR:** TAC is **not** a second IR. `TACFormatter` is a pure textual projection over the structured IR (`IRProgram`). Analysis operates strictly on structured IR/CFG, never by reparsing TAC strings.
- **Error Propagation:** All stages report into a shared `DiagnosticEngine`. If `SourceManager`, `Lexer`, `Parser`, or `SemanticAnalyzer` records an `Error`, downstream stages do not execute; `AnalysisResult` returns `success() == false` with all collected diagnostics.
- **Dependency Direction:** Dependencies strictly flow downstream (`source -> lexer -> parser/ast -> semantic -> ir -> tac/cfg -> analysis -> api`), with `diagnostics` and `source` location types shared as foundational leaves.

---

## 4. Component Responsibilities & Interfaces

| Component | Phase | Input | Output | Ownership / Lifetime | Key Dependencies |
| --- | --- | --- | --- | --- | --- |
| **SourceManager** | 2 | File path or `std::string` | `SourceBuffer` + `SourceLocation` | Owns source text buffer by value | None |
| **Lexer** | 2 | `SourceBuffer` | `std::vector<Token>` | Value tokens referencing `SourceBuffer` or owning lexeme | SourceManager, Diagnostics |
| **Parser** | 3 | `std::vector<Token>` | `std::unique_ptr<ProgramNode>` | Transfers AST ownership to caller | Lexer tokens, AST, Diagnostics |
| **AST** | 3 | Constructed by Parser | Hierarchical `AstNode` tree | `std::unique_ptr` parent-to-child ownership | SourceLocation |
| **SymbolTable** | 4 | Declarations / lookups | `SymbolId`, `SymbolInfo` | Owned by `SemanticResult` / IR context | TypeInfo, SourceLocation |
| **SemanticAnalyzer** | 4 | `ProgramNode` | Validated AST annotations + `SymbolTable` | Borrows AST, owns `SymbolTable` | AST, SymbolTable, Diagnostics |
| **IRGenerator / IR** | 5 | Validated AST + `SymbolTable` | `IRProgram` (`IRFunction`, `IRInstruction`) | Owns instructions and temp IDs by value | AST, SymbolTable |
| **TACFormatter** | 6 | `const IRProgram&` | `std::vector<std::string>` / formatted text | Stateless formatter | IR |
| **CFGBuilder** | 7 | `IRFunction` | `ControlFlowGraph` (`BasicBlock`s + edges) | Owns blocks (`std::vector<BasicBlock>`) | IR |
| **AbstractMemoryModel** | 8 | `SymbolTable` | `MemoryLocationId` mappings | Value table owned by analysis context | SymbolTable, IR |
| **PointsToAnalysis** | 8 | `ControlFlowGraph` + `AbstractMemoryModel` | `ProgramPoint -> PointsToMap` | Owns computed points-to state | CFG, MemoryModel, Diagnostics |
| **AliasAnalysis** | 9 | `PointsToState` + query pair | `AliasKind` (`MustAlias`/`MayAlias`/`NoAlias`) | Queries immutable points-to state | PointsToAnalysis, MemoryModel |
| **Diagnostics** | 2+ | Stage error/warning events | Ordered `std::vector<Diagnostic>` | Value list attached to `AnalysisResult` | SourceLocation |
| **Public API (`Analyzer`)** | 9 | File path or source string + `AnalysisOptions` | `AnalysisResult` | Owns complete analysis output cleanly | All internal stages (hidden behind PIMPL/impl) |

Illustrative internal interface sketch (non-normative):
```cpp
namespace rkcc::alias::internal {
struct SourceLocation { std::size_t line = 1; std::size_t column = 1; };
class Lexer { public: std::vector<Token> tokenize(const SourceBuffer&, DiagnosticEngine&); };
class Parser { public: std::unique_ptr<ProgramNode> parse(const std::vector<Token>&, DiagnosticEngine&); };
}
```

---

## 5. Abstract Syntax Tree (AST) Design

### 5.1 Node Hierarchy & Ownership
- Base `AstNode` carries `SourceLocation` and virtual destructor.
- Children are owned via `std::unique_ptr` (`std::vector<std::unique_ptr<StatementNode>>`, `std::unique_ptr<ExpressionNode>`).
- **Single `VariableDeclarationNode`:** Uses `TypeInfo` (`baseType = Int`, `pointerDepth = 0 | 1`) rather than separate scalar vs. pointer declaration classes, preventing duplicated codegen/semantic paths.
- **Semantic Annotation:** `IdentifierExpressionNode` and `VariableDeclarationNode` store an optional `SymbolId` populated during Phase 4 rather than mutating tree shape.

### 5.2 Illustrative AST Examples
**Example 1:** `int *p = &a;`
```text
VariableDeclaration(name="p", type="int*", symbolId=?)
 └── initializer: UnaryExpression(op=AddressOf)
      └── operand: IdentifierExpression(name="a")
```

**Example 2:** `int c = *p + *q;`
```text
VariableDeclaration(name="c", type="int")
 └── initializer: BinaryExpression(op=Add)
      ├── lhs: UnaryExpression(op=Dereference) -> IdentifierExpression("p")
      └── rhs: UnaryExpression(op=Dereference) -> IdentifierExpression("q")
```

---

## 6. Symbol Table and Type System Design

- **Stable Symbol Identity:** Every declaration receives a monotonic `SymbolId` (`uint32_t`, `1..N`), independent of source name, so future block shadowing (`{ int a = 1; { int a = 2; } }`) never conflates distinct variables.
- **Fields per `SymbolInfo`:** `SymbolId id`, `std::string name`, `TypeInfo type` (`BaseType::Int` + `uint8_t pointerDepth`), `ScopeId scopeId`, `SourceLocation declLoc`, `bool hasInitializer`.
- **Scope Rules:** Scope stack (`pushScope`/`popScope`). Duplicate names in the *same* `ScopeId` emit `SEM-001`. Lookup walks innermost-to-outermost active scopes; missing symbol emits `SEM-002`.
- **Type Compatibility:** `int` accepts `int`; `int*` accepts `&<int-lvalue>` or `int*`. Pointer arithmetic (`int* + int`) and dereferencing `int` emit `SEM-003`.

**Illustrative Symbol Table** for `int a = 10; int b = 20; int *p = &a; int *q = p;`:

| SymbolId | Name | Type | Pointer Depth | ScopeId |
| --- | --- | --- | --- | --- |
| `1` | `a` | `int` | `0` | `1` (main) |
| `2` | `b` | `int` | `0` | `1` (main) |
| `3` | `p` | `int*` | `1` | `1` (main) |
| `4` | `q` | `int*` | `1` | `1` (main) |

---

## 7. Control Flow Graph (CFG) Design

- A `ControlFlowGraph` contains `std::vector<BasicBlock>` with explicit `entryBlockId` and `exitBlockId`. Each `BasicBlock` holds an ordered slice/list of `IRInstruction`s, `predecessors`, and `successors`.
- **Tier 1 (Straight-Line Subset):** All instructions of `main` reside in a single `BasicBlock` (`BB0: Entry -> Exit`). This keeps the Phase 8–9 points-to transfer loop identical to the future per-block transfer function.
- **Tier 2 (Future Control Flow):** `if`/`else`/`while`/`for` lower into conditional/unconditional branch terminators (`CondJump`, `Jump`, `Label`), splitting blocks and enabling predecessor joins and fixed-point iteration in Phase 12:

```mermaid
flowchart LR
    B0["BB0: entry / cond"] -->|true| B1["BB1: then (p = &a)"]
    B0 -->|false| B2["BB2: else (p = &b)"]
    B1 --> B3["BB3: join (PointsTo(p) = {a, b})"]
    B2 --> B3
```

---

## 8. Long-Term Module Directory Structure

Directories under `src/` and `include/` will be created **incrementally** only when their corresponding phase begins:
```text
modules/alias_analysis/
├── include/alias_analysis.h      # Phase 9
├── src/
│   ├── source/                   # Phase 2
│   ├── lexer/                    # Phase 2
│   ├── parser/                   # Phase 3
│   ├── ast/                      # Phase 3
│   ├── semantic/                 # Phase 4
│   ├── ir/                       # Phase 5
│   ├── tac/                      # Phase 6
│   ├── cfg/                      # Phase 7
│   ├── analysis/                 # Phase 8–9
│   ├── diagnostics/              # Phase 2
│   └── api/                      # Phase 9
├── tests/                        # Ongoing
├── examples/                     # Phase 9+
├── docs/                         # Phase 1 (active)
├── benchmarks/                   # Phase 19
├── CMakeLists.txt
├── README.md
└── .gitignore
```
