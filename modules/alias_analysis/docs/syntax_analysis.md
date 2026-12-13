# Syntax Analysis and Abstract Syntax Tree

## 1. Purpose in the Compiler Pipeline

Syntax Analysis validates that the token stream produced by `Lexer` conforms to the Tier-1 grammar in [language_specification.md](language_specification.md) and constructs an explicitly owned **Abstract Syntax Tree (AST)**:

`std::vector<Token> -> Parser (using DiagnosticEngine) -> ParseResult { unique_ptr<ProgramNode>, ok }`

No symbol table, name resolution, type checking, IR lowering, TAC generation, or alias analysis occurs in this stage.

---

## 2. File Organization

| Component | Files | Responsibility |
| --- | --- | --- |
| **AST Nodes & Syntactic Types** | `src/ast/ast.h`, `src/ast/ast.cpp` | `AstNode` hierarchy, `SyntacticType` (`int` / `int*`), `UnaryOperator`, `BinaryOperator`, `std::unique_ptr` child ownership |
| **AST Printer** | `src/ast/ast_printer.h`, `src/ast/ast_printer.cpp` | Deterministic `formatAst()` / `printAst()` without pointer addresses |
| **Recursive Descent Parser** | `src/parser/parser.h`, `src/parser/parser.cpp` | LL(1)/LL(2) grammar methods, precedence/associativity, `PAR-*` diagnostics, panic-mode recovery, depth guard |

---

## 3. AST Node Hierarchy & Ownership

```mermaid
flowchart TD
    Program["ProgramNode"] --> Fn["FunctionDeclarationNode"]
    Fn --> Body["BlockStatementNode"]
    Body --> S1["VariableDeclarationNode"]
    Body --> S2["AssignmentStatementNode"]
    Body --> S3["ReturnStatementNode"]
    Body --> S4["BlockStatementNode (nested)"]
    S1 --> E["ExpressionNode"]
    S2 --> T["Target: ExpressionNode"]
    S2 --> V["Value: ExpressionNode"]
    E --> Id["IdentifierExpressionNode"]
    E --> Lit["IntegerLiteralExpressionNode"]
    E --> Un["UnaryExpressionNode (+, -, *, &)"]
    E --> Bin["BinaryExpressionNode (+, -, *, /, %)"]
```

- **Exclusive Ownership:** Every parent node owns its children exclusively via `std::unique_ptr` (`AstNode` is non-copyable, movable, with `virtual ~AstNode() = default`).
- **Syntactic Type (`SyntacticType`):** Records `BaseType::Int` and `pointerDepth` (`0` for `int`, `1` for `int*`) plus the type's `SourceRange`.
- **Source Range Propagation:** Every node preserves a half-open `[begin, end)` `SourceRange` derived from its consumed tokens; parenthesized expressions update the inner expression's range to span `(` through `)` without introducing punctuation-only AST nodes.

---

## 4. Recursive Descent Architecture & Grammar Mapping

| Grammar Production | Parser Method | Key Behavior |
| --- | --- | --- |
| `program` | `Parser::parse()` | Validates non-empty stream, trailing `EndOfFile`, single function, rejects trailing tokens (`PAR-009`) |
| `function_definition` | `parseFunctionDeclaration()` | Enforces `int main() { ... }` (`PAR-008` on `void`, non-`main`, or parameters) |
| `compound_statement` | `parseBlockStatement()` | Parses `{ statement* }`, enforces depth guard and closing `}` (`PAR-006`) |
| `statement` | `parseStatement()` | Dispatches declarations, nested blocks, `return`, assignments, or rejects Tier-2 keywords (`PAR-008`) |
| `declaration` | `parseVariableDeclaration()` | Parses `int`, optional single `*` (rejects `int**`), identifier, optional `= expr`, `;` |
| `assignment_statement` | `parseAssignmentStatement()` | Parses `IDENT` or `*unary_expression` lvalue target, `=`, expression, `;` |
| `return_statement` | `parseReturnStatement()` | Parses `return expression ;` |
| `expression` / `additive` | `parseAdditive()` | Left-associative `+`, `-` loop over `parseMultiplicative()` |
| `multiplicative` | `parseMultiplicative()` | Left-associative `*`, `/`, `%` loop over `parseUnary()` |
| `unary` | `parseUnary()` | Right-associative prefix `+`, `-`, `*` (deref), `&` (addr-of) |
| `primary` | `parsePrimary()` | `Identifier`, `IntegerLiteral` (raw lexeme), or `( expression )` |

---

## 5. Context-Dependent Operators, Precedence, and Associativity

- **Precedence (high to low):** primary/parentheses → unary (`+`, `-`, `*`, `&`) → multiplicative (`*`, `/`, `%`) → additive (`+`, `-`).
- **`TokenKind::Star` Disambiguation:**
  - `int *p;` → `SyntacticType::pointerDepth = 1`
  - `*p = 50;` / `int x = *p;` → `UnaryExpressionNode(UnaryOperator::Dereference)`
  - `a * b` → `BinaryExpressionNode(BinaryOperator::Mul)`
- **Associativity:** `a - b - c` parses as `Sub(Sub(a, b), c)` and `a / b / c` as `Div(Div(a, b), c)`.

---

## 6. Diagnostics, Lexical Boundary, and Error Recovery

- **Diagnostic Codes:**
  - `PAR-001`: Unexpected token, empty/malformed token stream, or missing `{`
  - `PAR-002`: Missing identifier
  - `PAR-003`: Missing expression or empty `()`
  - `PAR-004`: Missing `;`
  - `PAR-005`: Missing `)`
  - `PAR-006`: Missing `}`
  - `PAR-007`: Invalid assignment target or missing `=`
  - `PAR-008`: Unsupported Tier-1 syntax (`void`, non-`main`, params, `int**`, Tier-2 keywords `if`/`else`/`while`/`for`, empty `;`)
  - `PAR-009`: Unexpected trailing tokens after function definition
  - `PAR-010`: Maximum nesting depth (`kMaxNestingDepth = 256`) exceeded
- **Lexical Boundary:** When `DiagnosticEngine` already contains lexical errors, `Parser` ensures `ParseResult::success()` is `false` without emitting duplicate errors on `TokenKind::Invalid`.
- **Panic-Mode Synchronization:** `synchronize()` advances to `;` (consuming it), `}` (leaving it for the enclosing block), a statement-start keyword, or `EndOfFile`. On any error, `ParseResult::program` is reset to `nullptr`.

---

## 7. Representative AST Output

For the representative program (`int a = 10; ... int *p = &a; *p = 50; int c = *q + *r; return 0;`), `formatAst()` outputs:
```text
Program
  FunctionDeclaration(int main)
    BlockStatement
      VariableDeclaration(int a)
        IntegerLiteralExpression(10)
      VariableDeclaration(int b)
        IntegerLiteralExpression(20)
      VariableDeclaration(int* p)
        UnaryExpression(AddressOf)
          IdentifierExpression(a)
      VariableDeclaration(int* q)
        IdentifierExpression(p)
      VariableDeclaration(int* r)
        UnaryExpression(AddressOf)
          IdentifierExpression(b)
      AssignmentStatement
        Target:
          UnaryExpression(Dereference)
            IdentifierExpression(p)
        Value:
          IntegerLiteralExpression(50)
      VariableDeclaration(int c)
        BinaryExpression(Add)
          UnaryExpression(Dereference)
            IdentifierExpression(q)
          UnaryExpression(Dereference)
            IdentifierExpression(r)
      ReturnStatement
        IntegerLiteralExpression(0)
```

---

## 8. Limitations & Phase 4 Interface Expectations

- **Current Limitations:** Maximum nesting depth of `256` (due to recursive descent, printing, and destructor recursion); Tier-2 control flow, multi-level pointers, function parameters, and multiple functions are rejected cleanly.
- **Phase 4 Interface:** Semantic Analysis will traverse `const ProgramNode&` from `ParseResult::program`, allocate `SymbolId`s in a scoped `SymbolTable`, resolve `IdentifierExpressionNode` references, validate `int` vs `int*` compatibility (e.g., rejecting `int *p = 20;`), and check `IntegerLiteralExpressionNode` numeric ranges.
