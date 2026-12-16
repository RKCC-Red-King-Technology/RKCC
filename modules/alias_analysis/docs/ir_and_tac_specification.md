# Intermediate Representation and Three-Address Code Specification

## 1. Typed Structured IR Design

Analysis passes must operate on structured, strongly typed IR instructions rather than parsing formatted TAC strings.

### 1.1 Operand Representation
Each `Operand` carries `TypeInfo` and a variant kind:

| Operand Kind | Fields | Example Meaning |
| --- | --- | --- |
| `SymbolOperand` | `SymbolId id`, `std::string debugName`, `TypeInfo type` | Named source variable (`a`, `p`) |
| `TempOperand` | `TempId id`, `TypeInfo type` | Compiler-generated temporary (`t1`) |
| `ConstantOperand` | `int64_t value`, `TypeInfo type` | Integer literal (`10`, `50`, `0`) |

### 1.2 Instruction Categories

| Opcode | Operands | Semantic Meaning | Program Point Effect |
| --- | --- | --- | --- |
| `Assign` | `dst`, `src` (`Constant` / `Symbol` / `Temp`) | Scalar copy or constant initialization (`a = 10`, `c = t3`) | Scalar value transfer |
| `AddressOf` | `dst`, `target` (`Symbol`) | Stores abstract address of `target` into pointer `dst` (`p = &a`) | `PointsTo(dst) = {target}` |
| `Copy` | `dst`, `src` (`Symbol` / `Temp` of pointer type) | Pointer-to-pointer value copy (`q = p`) | `PointsTo(dst) = PointsTo(src)` |
| `Load` | `dst`, `ptr` | Reads value stored at `*ptr` into `dst` (`t1 = *q`) | Reads through `PointsTo(ptr)` |
| `Store` | `ptr`, `value` | Writes `value` into memory addressed by `*ptr` (`*p = 50`) | Modifies pointee memory; does not alter `PointsTo(ptr)` |
| `BinaryOp` | `dst`, `op` (`Add`/`Sub`/`Mul`/`Div`/`Mod`), `lhs`, `rhs` | Arithmetic over scalars/temps (`t3 = t1 + t2`) | Produces scalar temp |
| `UnaryOp` | `dst`, `op` (`Neg`/`Pos`), `src` | Unary arithmetic (`t1 = -a`) | Produces scalar temp |
| `Return` | `value` (optional) | Function return (`return 0`) | Terminates function |

*Future Control-Flow Opcodes (Phase 7/12):* `Label(id)`, `Jump(label)`, `CondJump(cond, trueLabel, falseLabel)`.

### 1.3 Instruction Metadata & Program Points
Each `IRInstruction` records:
- `InstructionId id` (sequential 0-based program point index within basic block / function).
- `SourceLocation loc` (originating source line/column for diagnostics and alias query reporting).
- `Opcode opcode` and typed `dst`, `arg1`, `arg2`.

---

## 2. Temporary Variable Naming Rules

- Internally, temporaries are identified by integer `TempId` (`1, 2, 3, ...`), never by string matching.
- When `TACFormatter` renders a `TempId`, it formats `t1`, `t2`, `t3`, ... unless that identifier already exists in the function's `SymbolTable` — in which case the formatter disambiguates with an internal prefix (e.g., `_t1`) so generated temporaries can **never** be confused with source-level variables.

---

## 3. Three-Address Code Formatting Rules

| IR Opcode | TAC Output Format |
| --- | --- |
| `Assign` | `<dst> = <src>` |
| `AddressOf` | `<dst> = &<target>` |
| `Copy` | `<dst> = <src>` |
| `Load` | `<dst> = *<ptr>` |
| `Store` | `*<ptr> = <value>` |
| `BinaryOp` | `<dst> = <lhs> <op> <rhs>` |
| `UnaryOp` | `<dst> = <op><src>` |
| `Return` | `return <value>` |

- **Determinism:** Evaluation order is strictly left-to-right for binary expressions (`lhs` lowered before `rhs`), emitting one instruction per line in exact execution order.
- **No chained dereference in single instruction:** Expressions like `*p + *q` always lower each dereference into a temporary before the arithmetic instruction.

---

## 4. Representative Walkthrough

**Input Source:**
```cpp
int main() {
    int a = 10;
    int b = 20;

    int *p = &a;
    int *q = p;
    int *r = &b;

    *p = 50;

    int c = *q + *r;

    return 0;
}
```

**Lowered IR & Expected TAC Output:**

| Program Point | Structured IR | Formatted TAC | Semantic Effect |
| --- | --- | --- | --- |
| `0` | `Assign(a, Const(10))` | `a = 10` | Initialize scalar `a` |
| `1` | `Assign(b, Const(20))` | `b = 20` | Initialize scalar `b` |
| `2` | `AddressOf(p, a)` | `p = &a` | `p` receives abstract address of `a` |
| `3` | `Copy(q, p)` | `q = p` | Pointer copy: `q` gets `p`'s pointer value |
| `4` | `AddressOf(r, b)` | `r = &b` | `r` receives abstract address of `b` |
| `5` | `Store(p, Const(50))` | `*p = 50` | Store `50` into object(s) pointed to by `p` (`a`) |
| `6` | `Load(t1, q)` | `t1 = *q` | Load scalar from `*q` into temporary `t1` |
| `7` | `Load(t2, r)` | `t2 = *r` | Load scalar from `*r` into temporary `t2` |
| `8` | `BinaryOp(t3, Add, t1, t2)` | `t3 = t1 + t2` | Add temporaries into `t3` |
| `9` | `Assign(c, t3)` | `c = t3` | Assign result to `c` |
| `10` | `Return(Const(0))` | `return 0` | Return exit code `0` |
