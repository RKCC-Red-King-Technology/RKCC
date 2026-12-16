# Three-Address Code Generation and Deterministic IR Formatting

## 1. Purpose in the Compiler Pipeline

Three-Address Code (TAC) is a readable, linear, instruction-by-instruction textual projection of the validated structured `IRProgram` — **not** a second executable intermediate representation:

`IRProgram -> IRValidator -> TACNamingResolver -> TACFormatter -> TACFormattingResult`

Downstream analyses (CFG construction, abstract memory modeling, Points-to Analysis, Alias Analysis) continue consuming structured `IRProgram` directly rather than reparsing TAC strings.

---

## 2. File Organization

| Component | Files | Responsibility |
| --- | --- | --- |
| **TAC Result & Line Mapping** | `src/tac/tac_result.h` | `TACLine` (`instructionId`, `programPoint`, `scopeId`, `functionName`, `text`, `sourceRange`) and `TACFormattingResult` |
| **Collision-Free Naming** | `src/tac/tac_naming.h`, `src/tac/tac_naming.cpp` | Deterministic `TACNamingResolver` for source symbols, shadowed variables, and temporaries |
| **TAC Formatter** | `src/tac/tac_formatter.h`, `src/tac/tac_formatter.cpp` | Validates IR via `IRValidator`, formats all 8 opcodes canonically, emits `TAC-*` diagnostics |

---

## 3. Architecture and Naming Algorithm

```mermaid
flowchart LR
    IR["IRProgram (const&)"] --> Val["IRValidator"]
    Val --> Name["TACNamingResolver (per function)"]
    Name --> Fmt["TACFormatter"]
    Fmt --> Res["TACFormattingResult (TACLine[] + InstructionId map)"]
```

### 3.1 Symbol & Shadowed-Variable Disambiguation
1. Symbols are sorted by `SymbolId` (`1..N`) so naming never depends on hash-map order.
2. Unambiguous names and the first declaration of a shadowed name keep their original source identifier (`a`, `p`, `t1`).
3. Subsequent shadowed declarations receive `<name>_s<scopeId>`, appending `_1`, `_2`, ... if that candidate already exists in `usedNames` (e.g., if the user explicitly declared `int a_s2;`, the inner `a` receives `a_s2_1`).

### 3.2 Collision-Free Temporary Naming
- Every `TempId` (`1..M`, sorted deterministically) defaults to `t<id>` (`t1`, `t2`, ...).
- If `t<id>` is already present in `usedNames` (e.g., source variable `t1`), `TACNamingResolver` falls back to `_t<id>` (`_t1`), and if that is also taken, appends `_1`, `_2`, ... (`_t1_1`).

---

## 4. Canonical Formatting Rules

| IR Opcode | Canonical TAC Format | Notes |
| --- | --- | --- |
| `Assign` | `<dst> = <value>` | Locale-independent signed 32-bit decimal (`-2147483648`–`2147483647`) |
| `AddressOf` | `<dst> = &<object>` | Preserves resolved object display name |
| `Copy` | `<dst> = <src>` | Pointer copies remain explicit (`q = p`), never folded |
| `Load` | `<dst> = *<pointer>` | Rvalue memory read |
| `Store` | `*<pointer> = <value>` | Lvalue memory write |
| `BinaryOp` | `<dst> = <lhs> <op> <rhs>` | `+`, `-`, `*`, `/`, `%` with single spaces |
| `UnaryOp` | `<dst> = +<op>` / `-<op>` | Negative constant operand formats as `t1 = -(-5)` |
| `Return` | `return <value>` | Explicit or implicit `return 0` |

- **Newline & Empty Output Policy:** `TACFormattingResult::formatText()` joins canonical lines with `'\n'` without decorative headers or trailing blank lines (`""` when empty).
- **Scope Events & Uninitialized Declarations:** `ScopeEnter`, `ScopeExit`, and `VariableDeclared` remain in `IRFunction::scopeEvents` and do **not** generate fake executable TAC lines.
- **Separation from `IRPrinter`:** `IRPrinter` prints internal compiler structure (`Instruction 3: AddressOf(SymbolId(3), ...)`), whereas `TACFormatter` projects user-readable TAC (`p = &a`).

---

## 5. Validation, Diagnostics, and Representative Output

`TACFormatter` validates IR before formatting and returns empty `TACFormattingResult{ok=false}` on failure:
- `TAC-001`: Failed upstream `IRGenerationResult`.
- `TAC-002` / `TAC-003`: Missing or invalid symbol / temporary metadata.
- `TAC-004` / `TAC-005`: Unsupported opcode, operand, or operator.

Representative program output (`tests/tac_integration_test.cpp`):
```text
a = 10
b = 20
p = &a
q = p
r = &b
*p = 50
t1 = *q
t2 = *r
t3 = t1 + t2
c = t3
return 0
```

---

## 6. Limitations and Future Integration

- **Current Limitations:** Straight-line `main` only (no branch labels/jumps yet); CFG, Points-to Analysis, Alias Analysis, and `include/alias_analysis.h` are not yet implemented.
- **Next Phases:** Phase 7 adds `CFGBuilder` over `IRProgram`; Phases 8–9 implement `AbstractMemoryModel`, `PointsToAnalysis`, `AliasAnalysis`, and expose `TACFormattingResult::textLines()` / `formatText()` through `#include "alias_analysis.h"`.
