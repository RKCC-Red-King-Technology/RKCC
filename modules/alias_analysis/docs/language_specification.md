# Language, Lexical, and Grammar Specification

> **Distinction:** The Alias Analysis Engine is *implemented* in **C++17**, whereas the *analyzed input language* is a strictly documented, incrementally expandable subset of C/C++. The engine does not claim complete ISO C++ support.

---

## 1. Supported C/C++ Language Subset

### 1.1 Tier 1 — Implemented Core Subset

| Construct | Example | Tier 1 Status | Justification |
| --- | --- | --- | --- |
| Scalar `int` type | `int a;`, `int b = 20;` | Supported | Primary scalar type (`[-2147483648, 2147483647]`) |
| Single-level pointer `int*` | `int *p;`, `int *p = &a;`, `int *q = p;` | Supported | Core pointer representation for alias analysis |
| `main` function entry | `int main() { ... return 0; }` | Supported | Realistic C/C++ entry point wrapping statements |
| Nested blocks & shadowing | `{ int a = 20; int *q = &a; }` | Supported | Lexical block scoping (`kMaxNestingDepth = 256`) |
| Assignments | `a = 20;`, `p = &b;`, `q = p;` | Supported | Variable & pointer reassignment tracking |
| Address-of (`&`) | `&a`, `&b` | Supported | Direct `int` variable target (`&p` and `&*p` rejected) |
| Dereference (`*`) load/store | `*p = 50;`, `int x = *p;` | Supported | Scalar read/write modeling |
| Binary arithmetic (`+ - * / %`) & unary (`+ -`) | `int c = *p + *q;` | Supported | Exercises temporary generation in TAC |
| Parenthesized expressions | `(a + b) * 2` | Supported | Standard grouping |
| Comments (`//`, `/* */`) | `// note`, `/* block */` | Supported | Realistic source files (`LEX-002` on unterminated `/*`) |
| `return` statement | `return 0;`, `return c;` | Supported | Function exit (`int` expression required) |

### 1.2 Deferred Features (Not Implemented)
- **Control flow & relational/logical operators:** `if`, `else`, `while`, `for`, `switch`, `==`, `!=`, `<`, `<=`, `>`, `>=`, `&&`, `||`, `!` (unimplemented; rejected cleanly by lexer/parser).
- **Additional types & functions:** `void`, multi-function definitions/calls, `nullptr`/null constants (`int *p = 0;` rejected with `SEM-004`).

### 1.3 Explicitly Unsupported Constructs
Rejected cleanly with a structured diagnostic (`LEX`/`SYN`/`SEM` error identifying the unsupported construct) rather than silently misanalyzed:
- Classes, inheritance, templates, namespaces, operator overloading, exceptions, C++ references (`int&`).
- Function pointers, multi-level pointers (`int**` in Tier 1), arrays (`a[i]`), `struct`/`union`, pointer arithmetic (`p + 1`), dynamic allocation (`new`/`malloc`), explicit casts.
- Preprocessor directives (`#include`, `#define`), multiple translation units.

---

## 2. Lexical Specification

### 2.1 Token Categories

| Category | Tier 1 Tokens | Unsupported Reserved Tokens |
| --- | --- | --- |
| **Keywords** | `int`, `return` | `void`, `if`, `else`, `while`, `for` |
| **Identifiers** | `[A-Za-z_][A-Za-z0-9_]*` (excluding keywords) | — |
| **Integer Literals** | `[0-9]+` (base-10; signed 32-bit range checked semantically) | `0x10`, `3.14`, suffixes (`123abc`) rejected (`LEX-004`) |
| **Operators** | `*`, `&`, `=`, `+`, `-`, `/`, `%` | Multi-char (`++`, `==`, `!=`, `<=`, `>=`, `&&`, `||`, `->`, etc.) rejected (`LEX-003`) |
| **Delimiters** | `(`, `)`, `{`, `}`, `;`, `,` | — |
| **Special** | `EndOfFile`, `Invalid` | Preprocessor `#` (`LEX-005`), quotes (`LEX-006`) |

### 2.2 Lexical Rules
- **Whitespace:** Spaces, tabs, `\r`, `\n` separate tokens and update 1-based `line` and `column` counters; they produce no tokens.
- **Comments:** `//` skips until `\n` or EOF; `/* ... */` skips until `*/` (updating line/column). Unterminated `/*` emits `LEX-002` error.
- **Maximal Munch (Longest Match):** Reserved keywords require full identifier boundary (e.g., `integer` is `Identifier`, not `int` + `eger`). Unsupported multi-character operators (`==`, `++`, `&&`) consume as a single `Invalid` token (`LEX-003`) so `x++` is never split into two `+` tokens.
- **Invalid Characters:** Any unexpected character (e.g., `@`, `$`, `#`, unrecognized quotes) emits an `Invalid` token and `LEX-001` diagnostic with exact `line` and `column`.
- **End-of-File:** Always emits a terminal `EndOfFile` token.

### 2.3 Contextual Disambiguation (`*` and `&`)
The lexer is context-free and emits a single `Star` (`*`) or `Ampersand` (`&`) token. Meaning is resolved later:
- `int *p;` → Parser interprets `*` as pointer declarator modifier.
- `int x = *p;` / `*p = 50;` → Parser interprets unary `*` as dereference.
- `int y = a * b;` → Parser interprets binary `*` as multiplication.
- `&a` → Parser interprets unary `&` as address-of; binary `&` is rejected in Tier 1 (reserved for future bitwise AND).

### 2.4 Representative Source-to-Token Example
Input: `int *p = &a;`
```text
Keyword("int", 1:1) -> Star("*", 1:5) -> Identifier("p", 1:6) -> Equal("=", 1:8) -> Ampersand("&", 1:10) -> Identifier("a", 1:11) -> Semicolon(";", 1:12) -> EndOfFile(1:13)
```

---

## 3. Grammar Specification (EBNF)

Designed directly for **LL(1)/LL(2) recursive-descent parsing** with zero left recursion:

```ebnf
program               ::= function_definition EOF ;

function_definition   ::= "int" IDENT "(" ")" compound_statement ;

compound_statement    ::= "{" statement* "}" ;

statement             ::= declaration
                        | assignment_statement
                        | return_statement
                        | compound_statement ;

declaration           ::= "int" "*"? IDENT ( "=" expression )? ";" ;

assignment_statement  ::= lvalue "=" expression ";" ;

lvalue                ::= IDENT
                        | "*" unary_expression ;

return_statement      ::= "return" expression ";" ;

expression            ::= additive_expression ;

additive_expression   ::= multiplicative_expression ( ( "+" | "-" ) multiplicative_expression )* ;

multiplicative_expression
                      ::= unary_expression ( ( "*" | "/" | "%" ) unary_expression )* ;

unary_expression      ::= ( "+" | "-" | "*" | "&" ) unary_expression
                        | primary_expression ;

primary_expression    ::= IDENT
                        | INT_LITERAL
                        | "(" expression ")" ;
```

### 3.1 Precedence and Associativity (High to Low)
1. **Primary / Grouping:** `IDENT`, `INT_LITERAL`, `( expr )`
2. **Unary prefix:** `+`, `-`, `*` (deref), `&` (address-of) — right-associative
3. **Multiplicative:** `*`, `/`, `%` — left-associative
4. **Additive:** `+`, `-` — left-associative
5. **Assignment (statement-level in Tier 1):** `=`

### 3.2 Deliberate Simplifications Relative to ISO C++
- **Statement-level assignment:** `a = b = 10;` chained assignment is excluded in Tier 1 (`assignment_statement` is not an expression) to keep TAC lowering and lvalue validation unambiguous.
- **Single declarator per statement:** `int a, *p;` comma declarators are deferred; each declaration declares one variable.
- **Fixed `int main()` signature:** Parameters and multiple functions are not supported (`PAR-008`).
- **Lvalue & semantic restrictions:** Syntactically `*unary_expression` allows `*(p)`, while semantic analysis enforces strict `int`/`int*` equality (`SEM-004`/`SEM-005`), undeclared/duplicate variable rejection (`SEM-001`/`SEM-002`), address-of direct `int` `IDENT` (`&p` and `&*p` rejected with `SEM-012`), pointer dereference only on `int*` (`SEM-006`), no pointer arithmetic (`SEM-008`), signed 32-bit bounds (`SEM-009`), and non-`void` `return int` (`SEM-011`).

### 3.3 Valid and Invalid Examples
- **Valid:**
  ```cpp
  int main() {
      int a = 10;
      int *p = &a;
      *p = *p + 5;
      return *p;
  }
  ```
- **Invalid (Syntax Error):** `int a = 10` (missing `;`), `int * = &a;` (missing identifier), `a + b = 10;` (non-lvalue assignment target).
- **Invalid (Semantic Error):** `int x = *a;` (`a` is `int`, not `int*`), `int *p = &(a + 1);` (address of rvalue).
