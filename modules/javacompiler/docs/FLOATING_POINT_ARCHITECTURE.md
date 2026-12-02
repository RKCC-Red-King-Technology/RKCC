# Floating-Point Type System Architecture — RKCC JavaCompiler

## 1. Numeric Type Hierarchy (`rkcc.compiler.types`)

All Java primitive numeric types share a sealed contract extending `TypeDescriptor`:

```text
TypeDescriptor
 └── NumericType (sealed interface)
      ├── IntegerType (enum: BYTE, SHORT, CHAR, INT, LONG)
      └── FloatingPointType (enum: FLOAT, DOUBLE)
```

| Type | IEEE 754 Format | Bit Width | Significand Precision | Minimum Subnormal | Maximum Finite Value |
| --- | --- | --- | --- | --- | --- |
| `float` | Binary32 | 32-bit | 24 bits | `1.4E-45f` | `3.4028235E38f` |
| `double` | Binary64 | 64-bit | 53 bits | `4.9E-324` | `1.7976931348623157E308` |

## 2. Lexical & Literal Support (`rkcc.compiler.lexer` + `FloatingPointLiteralParser`)

- **Decimal Floating Literals:** Standard forms (`1.5`, `.5`, `2.`, `1.25e2`, `3e-4f`, underscored digits `1_000.5_0d`).
- **Hexadecimal Floating Literals:** `0x1.0p3`, `0x1.8p2f`, `0x.8p0`, `0x1.p-1`, `0xA_B.C_Dp+2` (`p`/`P` binary exponent required per JLS 3.10.2; missing exponent fails with `LEX002`).
- **JLS 3.10.2 Compile-Time Validation:**
  - Overflow to `Infinity` (e.g., `1.0e50f`, `1.0e400`) fails with `SEM006`.
  - Non-zero underflow rounding to `0.0` (e.g., `1.0e-50f`, `1.0e-400`) fails with `SEM006`.
  - Exact zero literals (`0.0`, `0x0.0p0`) succeed cleanly.

## 3. TypeRegistry & Parser Dispatch (`rkcc.compiler.parser`)

- [FloatingPointTypeParser.java](../src/main/java/rkcc/compiler/parser/FloatingPointTypeParser.java) extends `AbstractTypeParser<AstNode>` for `float` and `double` and registers alongside [IntegralTypeParser.java](../src/main/java/rkcc/compiler/parser/IntegralTypeParser.java) inside `Parser` and `CompilerPipeline`.
- **AST Extensions (`rkcc.compiler.ast`):**
  - `FloatingPointLiteralNode`: Stores source lexeme and location.
  - `CastExpressionNode`: Parses unary prefix primitive numeric casts `(byte)`, `(short)`, `(char)`, `(int)`, `(long)`, `(float)`, `(double)` dispatched dynamically via `TypeRegistry`.

## 4. Numeric Promotion, Conversions & Semantic Rules

- **Unary Promotion (`NumericTypePromotion.unary`):** `byte`/`short`/`char` -> `int`; `int`, `long`, `float`, `double` retain their type.
- **Binary Promotion (`NumericTypePromotion.binary`):** If either operand is `double` -> `double`; else if either is `float` -> `float`; else if either is `long` -> `long`; else `int`.
- **Assignment Compatibility (`NumericConversion`):** Widening follows `int -> float`, `long -> float`, `long -> double`, `float -> double`, while narrowing requires an explicit cast (`SEM004` if omitted).
- **Operator Restrictions:** Arithmetic (`+`, `-`, `*`, `/`, `%`, unary `+`/`-`) is supported in IEEE 754 single/double precision; floating-point `/ 0.0` and `% 0.0` yield `Infinity`/`NaN` without triggering integer `SEM009` warnings. Bitwise (`&`, `|`, `^`, `~`) and shift (`<<`, `>>`, `>>>`) operators on `float`/`double` fail with `SEM003`.
- **Constant Folding:** `SemanticAnalyzer` computes and records IEEE 754 values in `TypedAst.floatingConstantOf(AstNode)`, preserving `float` vs `double` rounding precision, `-0.0`, `Infinity`, `-Infinity`, and `NaN` (serialized safely as quoted JSON strings in `CompilerStageJsonExporter`).
