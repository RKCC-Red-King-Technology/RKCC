# Type System & Registry — RKCC JavaCompiler

## 1. TypeRegistry & `AbstractTypeParser` Architecture

```mermaid
flowchart LR
    TR["TypeRegistry (rkcc.compiler.core)"] -->|"maps type names"| ATP["AbstractTypeParser (rkcc.compiler.core)"]
    ITP["IntegralTypeParser (rkcc.compiler.parser)"] -->|"extends"| ATP
    FTP["FloatingPointTypeParser (rkcc.compiler.parser)"] -->|"extends"| ATP
    ITP -->|"uses"| IT["IntegerType (implements NumericType)"]
    FTP -->|"uses"| FT["FloatingPointType (implements NumericType)"]
    BTP["BooleanTypeParser"] -->|"extends"| ATP
    BTP -->|"uses"| BT["BooleanType (implements TypeDescriptor)"]
    TR -->|"registers"| BTP
    TR -.->|"future registration"| STR["String Type Module (Ayush - Pending)"]
```

---

## 2. Supported Primitive Numeric Types (`NumericType`)

All seven Java primitive numeric types (`byte`, `short`, `char`, `int`, `long`, `float`, `double`) implement `NumericType` (`sealed interface ... permits IntegerType, FloatingPointType`), register in `TypeRegistry`, parse in `Parser`, validate in `SemanticAnalyzer`, and lower via `X86AssemblyGenerator`:

| Type | Category | Width | Signed | Range / IEEE 754 Spec | BSS Allocation |
| --- | --- | --- | --- | --- | --- |
| `byte` | `INTEGRAL` | 8-bit (1 byte) | Yes | `-128` to `127` | `resb 1` |
| `short` | `INTEGRAL` | 16-bit (2 bytes) | Yes | `-32,768` to `32,767` | `resw 1` |
| `char` | `CHAR` | 16-bit (2 bytes) | **No** (unsigned) | `0` to `65,535` | `resw 1` (`movzx`) |
| `int` | `INTEGRAL` | 32-bit (4 bytes) | Yes | `-2,147,483,648` to `2,147,483,647` | `resd 1` |
| `long` | `INTEGRAL` | 64-bit (8 bytes) | Yes | `-9,223,372,036,854,775,808` to `9,223,372,036,854,775,807` | `resq 1` |
| `float` | `FLOATING_POINT` | 32-bit (4 bytes) | Yes | IEEE 754 binary32 (24-bit significand) | `resd 1` (SSE) |
| `double` | `FLOATING_POINT` | 64-bit (8 bytes) | Yes | IEEE 754 binary64 (53-bit significand) | `resq 1` (SSE2) |

### Java Semantics Verified
- **Unsigned `char`:** Zero-extended (`movzx`) on load and printing, never sign-extended.
- **Numeric Promotion (`NumericTypePromotion`):** Unary promotes `byte`/`short`/`char` to `int`; binary promotes `double -> float -> long -> int` per JLS 5.6.
- **Conversions & Explicit Casts (`NumericConversion`):** Widening allows `byte -> short -> int -> long -> float -> double` and `char -> int -> long -> float -> double`; compile-time integer constants narrow in range; all floating-point narrowing and cross-type explicit casts `(type)` follow JLS 5.1.3 (`NaN -> 0`, positive/negative overflow saturation).
- **Floating-Point Literals & Arithmetic:** Decimal, scientific (`1.25e2f`), and hexadecimal (`0x1.8p2f`, `0xA_B.C_Dp+2`) literals are validated per JLS 3.10.2 (`SEM006` on overflow or non-zero underflow). Bitwise/shift operators on `float`/`double` fail with `SEM003`. See [FLOATING_POINT_ARCHITECTURE.md](FLOATING_POINT_ARCHITECTURE.md).

---

## 3. Boolean Value Type

`boolean` implements `TypeDescriptor` rather than `NumericType`, occupies one byte, and is parsed through `BooleanTypeParser`. The integrated subset supports `true`/`false`, declarations, assignments, initialization checks, logical `!`, `&&`, `||`, numeric relational/equality comparisons, boolean equality, and 0/1 NASM storage and loads. These operators produce canonical boolean values; numeric arithmetic with booleans is rejected.

## 4. Unsupported / Pending Types

- **String (`String` — Ayush):** Not present in repository; pending integration.
- **Arrays & General Reference Types:** Not implemented; pending future milestones.
