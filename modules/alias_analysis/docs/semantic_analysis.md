# Semantic Analysis, Scoped Symbol Table, and Type System

## 1. Purpose in the Compiler Pipeline

Semantic Analysis consumes a successfully parsed AST (`ParseResult`), binds identifier declarations and uses to unique `SymbolId`s across lexical scopes, enforces Tier-1 `int` / `int*` type rules and signed 32-bit integer bounds, and produces `SemanticResult` for downstream IR lowering:

`ParseResult (AST) -> SemanticAnalyzer (using DiagnosticEngine) -> SemanticResult { ok, SymbolTable, side tables }`

No IR instructions, TAC formatting, CFG basic blocks, points-to sets, or alias classifications are generated in this stage.

---

## 2. File Organization

| Component | Files | Responsibility |
| --- | --- | --- |
| **Semantic Type System** | `src/semantic/type.h`, `src/semantic/type.cpp` | `TypeKind` (`Int`, `IntPointer`, `Error`), `ValueCategory` (`LValue`, `RValue`, `Error`), `SemanticType` compatibility & `SyntacticType` conversion |
| **Symbol Representation** | `src/semantic/symbol.h` | `SymbolId`, `ScopeId`, persistent `Symbol` metadata |
| **Scoped Symbol Table** | `src/semantic/symbol_table.h`, `src/semantic/symbol_table.cpp` | Lexical scope stack (`ScopeGuard`), monotonic `SymbolId` allocation, shadowing, pointer-stable `std::unique_ptr<Symbol>` storage |
| **Semantic Result** | `src/semantic/semantic_result.h` | Side tables mapping `VariableDeclarationNode*`, `IdentifierExpressionNode*`, `ExpressionNode*`, and validated `int32_t` literals |
| **Semantic Analyzer** | `src/semantic/semantic_analyzer.h`, `src/semantic/semantic_analyzer.cpp` | AST traversal, declaration/scope checks, expression type inference, integer range check, pointer & return validation |
| **Semantic Printer** | `src/semantic/semantic_printer.h`, `src/semantic/semantic_printer.cpp` | Deterministic `formatSymbolTable()` and `formatSemanticSummary()` |

---

## 3. Architecture and Ownership Model

```mermaid
flowchart LR
    AST["ProgramNode (AST)"] --> SA["SemanticAnalyzer"]
    SA --> ST["SymbolTable (persistent Symbols + ScopeStack)"]
    SA --> Maps["Side Tables (AST ptr -> SymbolId / ExpressionMetadata)"]
    SA --> Diag["DiagnosticEngine (SEM-* / Note)"]
    ST --> Res["SemanticResult"]
    Maps --> Res
```

- **Side-Table Design:** Storing semantic annotations in `SemanticResult` preserves Phase 3's `ast.h` unchanged. The analyzed `ProgramNode` must outlive `SemanticResult` when querying pointer-keyed maps, while `SymbolTable` and `IdentifierResolution` records own all symbol metadata by value.
- **Persistent Symbol Metadata:** Symbols live in `SymbolTable::symbols_` (`1..N`) and survive `ScopeGuard` exit so Phase 5 IR lowering can query every variable declared in inner blocks via its `SymbolId`.

---

## 4. Scoped Symbol Table, Shadowing, and Declaration Order

- **Scope Stack:** Function body enters `ScopeId 1`; nested `BlockStatementNode`s enter `ScopeId 2, 3, ...` via RAII `ScopeGuard`.
- **Duplicate Declarations:** Redeclaring an identifier in the *same* `ScopeId` emits `SEM-002` error plus a `DiagnosticSeverity::Note` pointing to the original `declarationRange`, without overwriting or allocating a new `SymbolId`.
- **Shadowing:** Declaring the same name in a nested block allocates a distinct `SymbolId` (e.g., outer `a` → `SymbolId 1`, inner `a` → `SymbolId 3`). Upon exiting the nested block, lookups resolve back to `SymbolId 1`.
- **Point of Declaration:** A variable is inserted into the current scope *before* analyzing its initializer (`int a = a;` sees `a` in scope), while referencing a variable declared later (`int *p = &a; int a = 10;`) emits `SEM-001`.

---

## 5. Type System, Value Categories, and Pointer Rules

| Construct | Operand Types / Value Category | Resulting Type / Category | Diagnostic on Violation |
| --- | --- | --- | --- |
| `IntegerLiteral` | Decimal digits in `[-2147483648, 2147483647]` (checked `uint64_t` parsing; `-2147483648` handled via unary `-`) | `int` / `RValue` | `SEM-009` |
| `Identifier` | Declared `Symbol` | Symbol's `SemanticType` / `LValue` | `SEM-001` |
| `&x` (`AddressOf`) | Direct `IdentifierExpressionNode` of type `int` (`LValue`) | `int*` / `RValue` | `SEM-007` (non-lvalue), `SEM-012` (`&p` or `&*p`) |
| `*p` (`Dereference`) | Operand of type `int*` | `int` / `LValue` | `SEM-006` |
| `+x`, `-x` | Operand of type `int` | `int` / `RValue` | `SEM-008` |
| `x op y` (`+ - * / %`) | Both `int` (pointer arithmetic disallowed; left-associative chains walked iteratively) | `int` / `RValue` | `SEM-008` |
| `decl = init;` / `lhs = rhs;` | `lhs` is `LValue`; strict `lhs.type == rhs.type` (no `int* = 0` or `int* = int`) | Validated statement | `SEM-004`, `SEM-005`, `SEM-010` |
| `return expr;` | `expr.type == int` (`main` return type) | Validated return | `SEM-011` |

---

## 6. Semantic Diagnostics and Cascade Suppression

- **Codes (`CompilerPhase::Semantic`):** `SEM-001` (undeclared identifier), `SEM-002` (duplicate declaration + `Note`), `SEM-003` (unsupported type), `SEM-004` (incompatible initializer), `SEM-005` (incompatible assignment), `SEM-006` (invalid dereference), `SEM-007` (invalid address-of), `SEM-008` (invalid arithmetic operand / pointer arithmetic), `SEM-009` (32-bit signed integer overflow), `SEM-010` (non-lvalue target), `SEM-011` (return type mismatch), `SEM-012` (unsupported pointer operation).
- **Error Recovery:** Invalid subexpressions produce `TypeKind::Error` / `ValueCategory::Error`; parent expressions/assignments propagate `Error` silently so unrelated errors on subsequent statements still report without cascading noise.
- **Stage Gate:** Failed `ParseResult` or pre-existing lexical/syntax diagnostics prevent semantic validation from returning `success() == true`.

---

## 7. Representative Output and Negative Examples

For the representative 14-line program (`int a = 10; int b = 20; int *p = &a; int *q = p; int *r = &b; *p = 50; int c = *q + *r; return 0;`), `formatSemanticSummary()` produces:
```text
SemanticStatus: Valid
SymbolId  Name          Type    Scope   Location
----------------------------------------------------
1         a             int     1       2:5
2         b             int     1       3:5
3         p             int*    1       5:5
4         q             int*    1       6:5
5         r             int*    1       7:5
6         c             int     1       11:5
ResolvedIdentifiers:
  a -> SymbolId(1) : int @ 5:15
  p -> SymbolId(3) : int* @ 6:14
  b -> SymbolId(2) : int @ 7:15
  p -> SymbolId(3) : int* @ 9:6
  q -> SymbolId(4) : int* @ 11:14
  r -> SymbolId(5) : int* @ 11:19
```

---

## 8. Boundaries, Limitations, and Phase 5 Interface

- **Analysis Boundaries:** Type checking validates static `int` vs `int*` compatibility only; uninitialized pointer dereferences (`int *p; int x = *p;`) and out-of-scope pointee lifetimes are type-valid here and deferred to Phase 8–9 memory/points-to analysis.
- **Null Pointer Policy:** `int *p = 0;` is rejected (`SEM-004`) until null constants are introduced in Tier 2.
- **Return Policy:** `main` without an explicit `return` statement is permitted (C++ implicit `return 0` convention), while explicit `return expr;` must type-check to `int`.
- **Phase 5 Interface:** `IRGenerator` will consume `const ProgramNode&` and `const SemanticResult&`, using `symbolForDeclaration()`, `symbolForIdentifier()`, `metadataFor()`, and `integerValueFor()` to emit typed `IRInstruction`s over `SymbolId`s.
