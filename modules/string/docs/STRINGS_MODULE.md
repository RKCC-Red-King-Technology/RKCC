# RKCC String module - design and technical report

**Author:** Ayush Walgaonkar (String parsing + x86-64 generation)

Standalone module of the RKCC compiler project. Layout follows the repo's `src/java/` convention: `src/java/compiler/str/`, with tests in `test/java/compiler/str/StrTests.java`. Plain Java (no records, sealed types or other newer features), no third-party dependencies. Package `compiler.str`.

## Table of contents

1. [Pipeline](#1-pipeline)
2. [Abstract base classes (the shared design)](#2-abstract-base-classes-the-shared-design)
3. [Supported Java syntax](#3-supported-java-syntax)
4. [Token recognition](#4-token-recognition)
5. [AST (Ast.java)](#5-ast-astjava)
6. [Semantic rules (StrChecker)](#6-semantic-rules-strchecker)
7. [x86-64 generation (StrCodegen)](#7-x86-64-generation-strcodegen)
8. [Error reporting](#8-error-reporting)
9. [Limitations](#9-limitations)
10. [Testing](#10-testing)

---

## 1. Pipeline

```text
source text -> StrLexer -> tokens -> StrParser -> AST -> StrChecker -> StrCodegen -> NASM text
              (lexical)             (syntax)             (semantic)    (x86-64)
```

Facade: `StrCompiler.compile(source)` returns the assembly as a `String`. Each stage is its own class and is re-armed by a `read_...` method (`read_Source`, `read_Tokens`, `read_Declarations`), so one compiler object can be reused. Errors are `StrCompileException(message, position)`. Compilation stops at the first error.

| Class | Role |
| --- | --- |
| `Token` | One token: a type constant (`STRING_KW`, `ID`, `STRING_LIT`, `EQUALS`, `PLUS`, `SEMI`, `EOF`) plus its text |
| `StrLexer` | Characters to `ArrayList<Token>` |
| `Ast` (`Expr`, `StringLiteral`, `VarRef`, `Concat`, `Declaration`) | The syntax tree |
| `TypeParser` (abstract) | Shared parser skeleton: token cursor, `expect`, the `parse()` loop |
| `StrParser` | Extends `TypeParser`; builds `Declaration` objects |
| `StrChecker` | Semantic rules (declared once, declared before use) |
| `StrCodegen` | AST to NASM x86-64 text |
| `TypeCompiler` (abstract) | Shared compiler facade: `typeName()`, `compile()`, `compileAndShow()` |
| `StrCompiler` | Extends `TypeCompiler`; wires the four stages together; has `main` |
| `StrCompileException` | Error with message and position |

## 2. Abstract base classes (the shared design)

The assignment asks for an **abstract** class that handles the Java type tokens and produces generic x86 assembly, with each team member implementing one type. Two abstract classes carry that design, so the int, double and boolean modules can follow the same pattern.

### `TypeCompiler` (the abstract facade)

- `abstract String typeName()`: what the module is called (`"String"`).
- `abstract String compile(String source) throws Exception`: source text in, assembly out. `StrCompiler` narrows the `throws` clause to `StrCompileException`, which Java allows for an overriding method.
- `compileAndShow(source)` (concrete, inherited by every type): calls `compile`, prints `--- <typeName> x86 assembly ---` and the assembly, or prints the error. This is the template-method pattern: the shared part is written once, and the type-specific part is filled in by the subclass.

### `TypeParser` (the abstract parser)

- Holds the token list and the cursor `pos`. Provides `current()`, `expect(type, what)` (consume a token or throw `Expected <what> but found '<text>'`) and `parse()`, which loops `parseStatement()` until `EOF`.
- `protected abstract void parseStatement()`: the only thing a type must supply. `StrParser` implements it as "parse one String declaration".
- A new type module (say `IntParser`) only has to write its own `parseStatement()`, and gets the cursor, `expect` and the main loop for free.

Tests prove the polymorphism: a `TypeCompiler` variable holds a `StrCompiler` and `compile()` and `typeName()` work through it; an `Expr` variable holds a `StringLiteral` and `show()` dispatches to the child.

## 3. Supported Java syntax

| Construct | Example |
| --- | --- |
| String literal | `"hello"`, empty string `""` |
| Declaration with initialiser | `String name = "Ayush";` |
| Variable reference | `String b = a;` |
| Concatenation (chainable, left-associative) | `String c = "Hello " + name + "!";` |
| Whitespace (space, tab, new line, carriage return) | skipped anywhere between tokens |

Grammar:

```text
program     := declaration* EOF
declaration := 'String' ID '=' expr ';'
expr        := primary ('+' primary)*
primary     := STRING_LIT | ID
```

The empty program is valid. `expr` is parsed with a loop, which builds the tree left-to-right: `"x" + "y" + "z"` becomes `Concat(Concat("x", "y"), "z")`, matching Java's `+`.

## 4. Token recognition

Token types: `STRING_KW`, `ID`, `STRING_LIT`, `EQUALS`, `PLUS`, `SEMI`, `EOF`.

- **Words:** a letter or `_`, then letters, digits or `_`. The word `String` (exact case) is `STRING_KW`; everything else is `ID`. So `string` and `Strings` are ordinary identifiers (Java is case-sensitive).
- **String literals:** from an opening `"` to the next `"`. The token text is the content without the quotes. A new line or end of input before the closing quote is `Unterminated string`, reported at the position of the opening quote.
- **Single characters:** `=` `+` `;`.
- **Anything else** (digits, `'`, `-`, `(`, ...) gives `Unknown character '<c>'`.
- An `EOF` token is always appended, so the parser's cursor never runs off the end of the list.

## 5. AST (`Ast.java`)

Plain classes, each filled by a `read_<Name>(...)` method and read through getters.

- `abstract class Expr` with `abstract String show()`.
- `StringLiteral(value)`: `show()` gives `"value"`.
- `VarRef(name)`: `show()` gives the name.
- `Concat(left, right)`: `show()` gives `(left + right)`, which makes the nesting visible.
- `Declaration(name, value)`: `display()` prints `String name = <value.show()>;`.

Every stage also has a `display()` method (tokens, tree, declared names, assembly) for debugging.

## 6. Semantic rules (`StrChecker`)

1. **Declared before use:** a `VarRef` must name a variable from an *earlier* declaration, else `Variable '<x>' is not declared`. Declarations are processed top to bottom, so use-before-declaration and `String a = a;` (self reference) are both rejected.
2. **Declared once:** a second declaration of the same name gives `Variable '<x>' is already declared`.

- Each declaration's value is checked *before* its name is added to the list; this is what makes a self reference an error.
- There is only one type in this language, so no type-mismatch rule is needed; every expression is a String.

When one declaration breaks both rules, the undeclared-variable error is reported first, because the value is checked before the name.

## 7. x86-64 generation (`StrCodegen`)

- **Target:** NASM, x86-64, Intel syntax, `bits 64`, `default rel` (RIP-relative addressing, works for PIE or static).
- **Compile-time evaluation:** a String program has no runtime input, so every variable's final text is known at compile time. `generate()` walks the declarations in order and *evaluates* each expression: a literal gives its text, a `VarRef` looks up the value stored for that name, a `Concat` joins the evaluated sides. The result is stored as initialised data, so the generated code does no concatenation at run time.
- **Representation:** each variable is a NUL-terminated byte string in `.data`, symbol `s_<name>`: `s_name: db "Ayush", 0`. The `s_` prefix stops user names from clashing with registers, mnemonics or `_start` and `str_main`.
- **Library mode (default):** exports `global str_main`, whose body is just `ret` (there is nothing to execute). No libc, no syscalls, no `_start`.
- **Standalone mode** (`setStandalone(true)`, used by `StrCompiler.main`): adds a print table and an entry point.
  - Per variable, in `.data`: `d_<name>: db "<name>=<text>", 10` and `l_<name> equ $ - d_<name>` (the assembler computes the length, including the new line).
  - `_start` calls `str_main`, then per variable does a Linux `write(1, d_<name>, l_<name>)` (`mov eax, 1` / `mov edi, 1` / `lea rsi, [d_<name>]` / `mov edx, l_<name>` / `syscall`), then `exit(0)` (`mov eax, 60` / `xor edi, edi` / `syscall`).
- **Label uniqueness:** the three prefixes `s_`, `d_`, `l_` differ in their first character and variable names are unique (checker rule 2), so two generated labels can never be equal.
- **Non-executable stack marker:** both modes end with `section .note.GNU-stack noalloc noexec nowrite progbits`, so `ld`/`gcc` do not warn about an executable stack. This is an ELF section: assemble with `nasm -f elf64`.

### Example

Input:

```java
String name = "Ayush";
String greet = "Hello " + name;
```

Library output:

```nasm
; Generated by the RKCC String module
; Target: x86-64, NASM, Intel syntax.  Strings end with 0.
bits 64
default rel

section .data
s_name: db "Ayush", 0
s_greet: db "Hello Ayush", 0

section .text
global str_main
str_main:
    ret

section .note.GNU-stack noalloc noexec nowrite progbits
```

In standalone mode, the same program also gets these extra lines (shown for `name` only; `greet` gets an identical block):

```nasm
d_name: db "name=Ayush", 10
l_name equ $ - d_name
...
global _start
_start:
    call str_main
    mov eax, 1              ; sys_write
    mov edi, 1              ; stdout
    lea rsi, [d_name]
    mov edx, l_name
    syscall
    ...
    mov eax, 60             ; sys_exit
    xor edi, edi
    syscall
```

Run it from the console: `java -cp out compiler.str.StrCompiler`, type the code, finish with an empty line. This runs in standalone mode and prints the assembly.

## 8. Error reporting

`StrCompileException(message, position)`; `display()` prints `Compile Error: <message> (at position N)`. The meaning of `position` depends on the stage that raised the error:

| Stage | Position is | Example |
| --- | --- | --- |
| Lexer | character index in the source | `String a = "hi;` gives `Unterminated string` at 11 (the opening quote) |
| Parser | index of the offending token in the token list | `String a = ;` gives `Expected a string or variable but found ';'` at token 3 |
| Checker | index of the declaration being checked | `String a = b;` gives `Variable 'b' is not declared` at 0 |

Error messages produced:

| Message | Stage |
| --- | --- |
| `Unterminated string` | lexer |
| `Unknown character '<c>'` | lexer |
| `Expected 'String' but found '<x>'` | parser |
| `Expected variable name but found '<x>'` | parser |
| `Expected '=' but found '<x>'` | parser |
| `Expected ';' but found '<x>'` | parser |
| `Expected a string or variable but found '<x>'` | parser |
| `Variable '<x>' is not declared` | checker |
| `Variable '<x>' is already declared` | checker |

## 9. Limitations

All of these are rejected with an error or are deliberate scope limits; none silently produce wrong output unless noted.

- **Only `String` variables with initialisers.** Not supported: `int`, `double`, `boolean`, `char`, arrays, `String a;` (no initialiser), assignment to an existing variable, multiple declarators (`String a, b;`), `final`/`var`, methods (`length()`, `substring()`), `+=`, `null`, `==`/`equals`, comments, `main` wrapper or classes. Input is a bare statement list.
- **No escape sequences.** `\n`, `\t`, `\"` and `\\` are not interpreted: a backslash is an ordinary character, and a literal cannot contain a double quote. A Java literal like `"a\nb"` would mean three characters in Java but four in this compiler's output.
- **Identifiers:** the lexer accepts any Unicode letter (`Character.isLetter`), but NASM symbols are ASCII, so a non-ASCII variable or non-ASCII text in a literal may not assemble correctly. `$` is not allowed in identifiers (Java allows it).
- **No size or depth limit.** `String b = a + a; String c = b + b; ...` doubles the text on each line, so the output grows as 2^n. A single expression with tens of thousands of `+` produces a deep left-nested tree that the checker and code generator walk recursively, which can overflow the JVM stack (`StackOverflowError`). The Boolean module caps expression depth and catches this; the String module does not yet.
- **Error positions are not uniform** (character index, token index, declaration index; see [section 8](#8-error-reporting)) and there is no line/column.
- **First error only;** no error recovery.
- **No optimisation** beyond the compile-time evaluation described above.
- `TypeCompiler.compileAndShow` catches `StrCompileException` by name, so the shared abstract class is currently tied to this module. Once all modules are merged, the exception should become a common base class (for example `CompileException`) that every type's exception extends.
- **Output targets Linux x86-64 / ELF.** Standalone mode uses Linux syscalls and both modes end with the ELF-only `.note.GNU-stack` section, so `nasm -f macho64` rejects the output.
- **The tests check the assembly *text* only;** the output is not assembled or executed by the test suite.

## 10. Testing

`StrTests` is a dependency-free runner: one `check(name, ok)` helper prints PASS/FAIL, two wrappers `good(name, src)` (must compile, returns the assembly) and `bad(name, src, part)` (must fail with a message containing `part`) cover whole programs. The process exits with code 0 only if nothing failed.

Run from `modules/strings`:

```bash
javac -d out src/java/compiler/str/*.java test/java/compiler/str/StrTests.java
java -cp out compiler.str.StrTests
```

One method per phase, **67 checks** in total:

| Group | Checks | What it covers |
| --- | --- | --- |
| Lexer | 13 | token count and types for one declaration; literal text has no quotes; empty string; `+`; `string`/`Strings` are `ID`s not the keyword; spaces, tabs and new lines skipped |
| Parser | 10 | one and two declarations; names; `StringLiteral`, `VarRef`, `Concat` node types; `show()` output; left-to-right chains; empty program |
| Invalid programs | 12 | 4 lexer errors (unterminated, new line in string, digit, single quotes); 7 parser errors (missing name, keyword as name, missing `=`, missing `;`, missing value, dangling `+`, missing `String`); error position of an unterminated string is 11 |
| Checker | 7 | 2 valid programs (variable reuse, variable inside `+`); 5 rejected (undeclared, undeclared inside `+`, use before declaration, self reference, declared twice) |
| Codegen | 22 | `bits 64`, both sections, `s_name: db "Ayush", 0`, `str_main`, no `_start`/`syscall` in library mode, GNU-stack note is the last line; concatenation, chained variables, empty string and empty program; standalone mode adds `_start`, `call str_main`, `d_name` line, write syscall and exit syscall 60 |
| Abstract classes | 3 | `typeName()` and `compile()` through a `TypeCompiler` variable; `show()` through an `Expr` variable |

Because error messages are matched by text, each invalid-program test confirms both that the program was rejected and that it was rejected for the right reason.

**Last run:** *(fill in after running)* e.g. `== RESULT: 67 passed, 0 failed ==` with your JDK version. The counts above come from reading the test file; the suite was not run when this report was written.
