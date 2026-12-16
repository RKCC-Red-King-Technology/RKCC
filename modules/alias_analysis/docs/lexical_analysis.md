# Lexical Analysis, Source Management, and Diagnostic Infrastructure

## 1. Purpose in the Compiler Pipeline

Phase 2 implements the character-level frontend entry of the RKCC Alias Analysis Engine:
`Source Text (File / String) -> SourceManager -> Lexer (using DiagnosticEngine) -> std::vector<Token>`

No grammar parsing, AST construction, semantic validation, IR lowering, TAC generation, or alias analysis is performed in this stage.

---

## 2. File Organization

| Component | Files | Responsibility |
| --- | --- | --- |
| **Source Locations** | `src/source/source_location.h` | `SourceLocation` (file, 0-based byte offset, 1-based line & byte column) and half-open `SourceRange` `[begin, end)` |
| **Source Manager** | `src/source/source_manager.h`, `src/source/source_manager.cpp` | Owns immutable `SourceBuffer`s (`std::unique_ptr<SourceBuffer>`), binary file loading, `locationAtOffset` |
| **Diagnostics** | `src/diagnostics/diagnostic.h`, `src/diagnostics/diagnostic_engine.h`, `src/diagnostics/diagnostic_engine.cpp` | `DiagnosticSeverity`, `CompilerPhase`, `Diagnostic`, `DiagnosticEngine`, `formatDiagnostic` |
| **Token Model** | `src/lexer/token.h`, `src/lexer/token.cpp` | `TokenKind`, `Token`, `toString(TokenKind)`, `formatToken(Token)` |
| **Lexer** | `src/lexer/lexer.h`, `src/lexer/lexer.cpp` | Deterministic character-by-character scanner producing `Token` stream |

---

## 3. Source Management & Location Conventions

- **Offsets:** 0-based byte offsets into `SourceBuffer::content`.
- **Lines & Columns:** 1-based line numbers and 1-based byte columns (ASCII/byte-oriented; tabs `\t` advance column by 1).
- **Line Endings:** Files are opened in `std::ios::binary` mode so raw CRLF (`\r\n`) bytes are never stripped silently. Both `\r\n` (2 bytes) and standalone `\r` or `\n` (1 byte) advance `line` by 1 and reset `column` to `1`.
- **File Errors:** Empty paths, directory paths, missing files, and stream read failures emit `SRC-001` via `DiagnosticEngine` and return `nullptr` without terminating the host process.

---

## 4. Diagnostic Infrastructure

- **Severities:** `Error`, `Warning`, `Note`.
- **Phases:** `Source`, `Lexer`, `Parser`, `Semantic`, `IR`, `CFG`, `PointsTo`, `Alias`.
- **Storage vs. Formatting:** `DiagnosticEngine` stores diagnostics in emission order and tracks `errorCount()`, `warningCount()`, and `noteCount()`. `formatDiagnostic()` formats `<file>:<line>:<column>: <severity>: [<code>] <message>` on demand without printing inside compiler stages.
- **Error Codes Implemented in Phase 2:**
  - `SRC-001`: File open/read/path failure.
  - `LEX-001`: Unsupported character or unexpected NUL byte.
  - `LEX-002`: Unterminated block comment (`/* ...`).
  - `LEX-003`: Unsupported single- or multi-character operator/punctuation (`++`, `==`, `!=`, `<=`, `>=`, `&&`, `||`, `+=`, `->`, `!`, etc.).
  - `LEX-004`: Invalid/unsupported integer or floating-point literal (`123abc`, `0x10`, `3.14`).
  - `LEX-005`: Unsupported preprocessor directive (`#`).
  - `LEX-006`: Unsupported string or character literal (`"..."`, `'...'`).

---

## 5. Lexer Algorithm and Token Rules

```mermaid
flowchart TD
    Start["nextToken()"] --> Skip["skipWhitespaceAndComments()"]
    Skip --> EOFCheck{"isAtEnd()?"}
    EOFCheck -->|yes| EmitEOF["Return EndOfFile"]
    EOFCheck -->|no| Dispatch{"Inspect peek()"}
    Dispatch -->|"[A-Za-z_]"| Ident["scanIdentifierOrKeyword()"]
    Dispatch -->|"[0-9]"| Num["scanNumber()"]
    Dispatch -->|"quote (' or double)"| Quote["scanQuotedLiteral() -> Invalid + LEX-006"]
    Dispatch -->|"other"| Op["scanOperatorDelimiterOrInvalid()"]
```

- **Identifiers & Keywords:** Scans `[A-Za-z_][A-Za-z0-9_]*` using safe `unsigned char` ASCII checks. Matches case-sensitive Tier-1 keywords (`int`, `return`) and Tier-2 reserved keywords (`void`, `if`, `else`, `while`, `for`) only after consuming the full identifier (`integer` and `returnValue` remain `Identifier`; `main` remains `Identifier`).
- **Integer Literals:** Scans decimal digits `[0-9]+` as raw lexeme strings (deferring range/overflow evaluation to Phase 4). Rejects malformed suffixes (`123abc`, `0x10`, `10u`) and floats (`3.14`) as a single `Invalid` token with `LEX-004` rather than splitting them.
- **Context-Free Operators & Delimiters:** `*`, `&`, `=`, `+`, `-`, `/`, `%`, `(`, `)`, `{`, `}`, `;`, `,`. Unary `-10` emits `Minus` followed by `IntegerLiteral("10")`. `*` emits `Star` in all contexts (declaration, dereference, multiplication).
- **Longest-Match Unsupported Operators:** Multi-character operators (`++`, `--`, `==`, `!=`, `<=`, `>=`, `&&`, `||`, `+=`, `-=`, `*=`, `/=`, `%=`, `&=`, `|=`, `^=`, `->`, `<<`, `>>`) are consumed as 2-character `Invalid` tokens (`LEX-003`) so `x++` is never split into two `+` tokens.
- **Comments:** `//` skips to `\r`/`\n`/EOF; non-nested `/* ... */` skips to `*/` while updating line/column, or emits `LEX-002` at EOF if unterminated.
- **EOF Behavior:** Every `tokenize()` stream ends with exactly one `EndOfFile` token; repeated `nextToken()` calls at EOF return `EndOfFile` without reading past buffer bounds.

---

## 6. Representative Tokenization Example

For `int *p = &a;`:
- `KeywordInt("int")` at `1:1` (`[0, 3)`)
- `Star("*")` at `1:5` (`[4, 5)`)
- `Identifier("p")` at `1:6` (`[5, 6)`)
- `Equal("=")` at `1:8` (`[7, 8)`)
- `Ampersand("&")` at `1:10` (`[9, 10)`)
- `Identifier("a")` at `1:11` (`[10, 11)`)
- `Semicolon(";")` at `1:12` (`[11, 12)`)
- `EndOfFile` at `1:13` (`[12, 12)`)

---

## 7. Known Limitations & Phase 3 Interface Expectations

- **Not Yet Implemented:** Parser, AST, Semantic Analyzer, Symbol Table, IR, TAC, CFG, Points-to, Alias Analysis, and public `include/alias_analysis.h`.
- **Phase 3 Interface:** The Parser will consume `const std::vector<Token>&` produced by `Lexer::tokenize()` (checking `!diagnostics.hasErrors()` before or alongside syntax parsing) and disambiguate `Star`, `Ampersand`, `Plus`, and `Minus` using the EBNF grammar in [language_specification.md](language_specification.md).
