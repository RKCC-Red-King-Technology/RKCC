# Typed Intermediate Representation and AST-to-IR Lowering

## 1. Purpose in the Compiler Pipeline

The Intermediate Representation (IR) bridges high-level AST syntax and downstream analyses. `IRGenerator` lowers a validated `ProgramNode` + `SemanticResult` into a self-contained, strongly typed, non-SSA `IRProgram`:

`AST + SemanticResult -> IRGenerator -> IRValidator -> IRProgram`

`IRProgram` is the single authoritative representation for future Three-Address Code formatting (Phase 6), CFG construction (Phase 7), abstract memory modeling and points-to analysis (Phase 8), and Alias Analysis (Phase 9). TAC is strictly a textual projection of `IRProgram`; downstream passes consume structured instructions rather than parsing TAC strings.

---

## 2. File Organization

| Component | Files | Responsibility |
| --- | --- | --- |
| **IR Types & Events** | `src/ir/ir_types.h` | `TempId`, `InstructionId`, `ProgramPoint`, `IRSymbolInfo`, `IRTempInfo`, `IRScopeEvent` |
| **Typed Operands** | `src/ir/ir_operand.h` | `IROperand` (`std::variant<IRSymbolRef, IRTempRef, IRIntConstant>`) with `SemanticType` |
| **Instructions** | `src/ir/ir_instruction.h` | `IROpcode` (`Assign`, `AddressOf`, `Copy`, `Load`, `Store`, `BinaryOp`, `UnaryOp`, `Return`) + typed payloads |
| **Program & Function** | `src/ir/ir_program.h`, `src/ir/ir_program.cpp` | Self-contained `IRProgram` & `IRFunction` owning symbols, temps, instructions, and scope events |
| **IR Builder** | `src/ir/ir_builder.h`, `src/ir/ir_builder.cpp` | Allocates monotonic `TempId` / `InstructionId`, records scope events, appends instructions |
| **IR Generator** | `src/ir/ir_generator.h`, `src/ir/ir_generator.cpp` | AST-to-IR lowering (lvalue/rvalue distinction, iterative binary spines, implicit `main` return) |
| **IR Validator** | `src/ir/ir_validator.h`, `src/ir/ir_validator.cpp` | Enforces operand kinds, type matching, unique `InstructionId`, temp def-before-use, balanced scopes (`IR-*`) |
| **Structural Printer** | `src/ir/ir_printer.h`, `src/ir/ir_printer.cpp` | Deterministic structural IR dump (`formatIrProgram`, distinct from Phase 6 TAC output) |

---

## 3. Architecture and Ownership

```mermaid
flowchart LR
    AST["ProgramNode + SemanticResult"] --> Gen["IRGenerator"]
    Gen --> Bld["IRBuilder"]
    Bld --> Prog["IRProgram (self-contained)"]
    Prog --> Val["IRValidator (IR-*)"]
    Val -->|valid| Out["IRGenerationResult"]
    Prog -.->|debug| Prt["IRPrinter"]
```

- **Self-Contained Ownership:** `IRFunction` copies resolved `IRSymbolInfo` records from `SymbolTable` by value. Once `IRGenerator::generate()` returns, `IRProgram` contains zero references into `ProgramNode`, `SemanticResult`, or `SourceBuffer`.
- **Non-SSA Design:** Source variables retain their stable `SymbolId` across reassignments (`p = &a; p = &b;` writes `SymbolId(3)` at two distinct `InstructionId` program points), while compiler temporaries (`TempId 1..N`) follow single-definition-before-use invariants.
- **Collision Isolation:** Source variables named `t1`, `t2` remain `IROperandKind::Symbol` (`SymbolId`), completely separate from `IROperandKind::Temporary` (`TempId`). Collision-free textual formatting belongs to Phase 6.

---

## 4. Instruction Semantics and LValue / RValue Lowering

| Opcode | Payload | Lowering Rule |
| --- | --- | --- |
| `Assign` | `(dst: Symbol\|Temp(int), value: int32_t)` | Integer constant initialization/assignment (`a = 10`, including `INT32_MIN` `-2147483648` without positive overflow) |
| `AddressOf` | `(dst: Symbol\|Temp(int*), object: Symbol(int))` | `&a` acquires abstract identity `SymbolId` of `a` (`p = &a`) |
| `Copy` | `(dst: Symbol\|Temp, src: Symbol\|Temp)` | Compatible scalar or pointer copy (`q = p`, `c = t3`) without folding `q = p` into `&a` |
| `Load` | `(dst: Symbol\|Temp(int), pointer: Symbol\|Temp(int*))` | Rvalue dereference `*p` (`t1 = *q`) |
| `Store` | `(pointer: Symbol\|Temp(int*), value: IROperand(int))` | Lvalue dereference assignment target `*p = expr` (`*p = 50`); preserves pointer identity |
| `BinaryOp` | `(dst, op: +-\*/%, lhs: int, rhs: int)` | Arithmetic over left-associative chains walked iteratively; no constant folding |
| `UnaryOp` | `(dst, op: +\|-, operand: int)` | Unary arithmetic (`-10`, `+a`, `-a`) |
| `Return` | `(value: int)` | Explicit return or implicit `return 0` if `main` has no top-level `return` statement |

- **Uninitialized Declarations:** `int a;` and `int *p;` emit `IRScopeEventKind::VariableDeclared` without fabricating default zero/`nullptr` assignments.
- **Scope & Lifetime Events:** `ScopeEnter`, `ScopeExit`, and `VariableDeclared` carry `instructionIndex` (`0..instructions.size()`) so Phase 8 memory analysis can detect pointer targets whose enclosing block has exited.

---

## 5. Validation, Diagnostics, and Representative Output

`IRGenerator` invokes `IRValidator` automatically and resets `IRGenerationResult::program` to `nullptr` on any failure:
- `IR-001`–`IR-004`: Invalid semantic input, missing `SymbolId` / `ExpressionMetadata`, unsupported AST node.
- `IR-005`–`IR-009`: Invalid operand kind, type mismatch, undefined/redefined `TempId`, duplicate `InstructionId`, out-of-order/unbalanced `IRScopeEvent`.

For the representative 14-line program (`int a = 10; int b = 20; int *p = &a; int *q = p; int *r = &b; *p = 50; int c = *q + *r; return 0;`), `formatIrProgram()` outputs:
```text
IRProgram
  Function: main -> int
  Symbols:
    SymbolId(1) name=a type=int scope=1
    SymbolId(2) name=b type=int scope=1
    SymbolId(3) name=p type=int* scope=1
    SymbolId(4) name=q type=int* scope=1
    SymbolId(5) name=r type=int* scope=1
    SymbolId(6) name=c type=int scope=1
  Temporaries:
    TempId(1) type=int
    TempId(2) type=int
    TempId(3) type=int
  Instructions:
  Instruction 1 [Scope=1, Loc=2:5]: Assign(SymbolId(1, int), IntConstant(10))
  Instruction 2 [Scope=1, Loc=3:5]: Assign(SymbolId(2, int), IntConstant(20))
  Instruction 3 [Scope=1, Loc=5:5]: AddressOf(SymbolId(3, int*), SymbolId(1, int))
  Instruction 4 [Scope=1, Loc=6:5]: Copy(SymbolId(4, int*), SymbolId(3, int*))
  Instruction 5 [Scope=1, Loc=7:5]: AddressOf(SymbolId(5, int*), SymbolId(2, int))
  Instruction 6 [Scope=1, Loc=9:5]: Store(SymbolId(3, int*), IntConstant(50))
  Instruction 7 [Scope=1, Loc=11:13]: Load(TempId(1, int), SymbolId(4, int*))
  Instruction 8 [Scope=1, Loc=11:18]: Load(TempId(2, int), SymbolId(5, int*))
  Instruction 9 [Scope=1, Loc=11:13]: BinaryOp(TempId(3, int), Add, TempId(1, int), TempId(2, int))
  Instruction 10 [Scope=1, Loc=11:5]: Copy(SymbolId(6, int), TempId(3, int))
  Instruction 11 [Scope=1, Loc=13:5]: Return(IntConstant(0))
```

---

## 6. Limitations and Phase 6 / Phase 7 Interface

- **Current Limitations:** Straight-line `main` only (no control-flow jumps/labels yet); no user-facing TAC string output or alias queries yet.
- **Phase 6 Interface:** `TACFormatter` will consume `const IRProgram&`, projecting `IRInstruction`s deterministically into Three-Address Code strings while resolving `TempId` names against `IRFunction::symbols` so `t1` never collides with source variable `t1`.
- **Phase 7–9 Interface:** `CFGBuilder` will partition `IRFunction::instructions` into `BasicBlock`s, and `PointsToAnalysis` will interpret `AddressOf`, `Copy`, `Store`, and `IRScopeEvent` boundaries sequentially.
