# SSE / SSE2 Floating-Point x86-64 Backend — RKCC JavaCompiler

## 1. Register & Memory Model

- **XMM Scratch Pool (`XmmRegisterAllocator`):** Manages `xmm4`–`xmm15` (`12` registers), keeping `xmm0`–`xmm3` reserved for System V AMD64 ABI calls (`fmod`, `fmodf`, `printf`), conversion temporaries, and comparisons. Deep expressions exceeding scratch capacity spill intermediates cleanly onto the stack.
- **General-Purpose Allocator (`RegisterAllocator`):** Manages `rbx`, `rsi`, `rdi`, `r8`–`r15` and exposes active caller-saved GP scratch registers (`rsi`, `rdi`, `r8`–`r11`) so `fmod`/`fmodf` calls save/restore all live temporaries safely.
- **Memory Allocation (`MemoryAllocator`):**
  - `.bss`: `alignb 4` + `resd 1` (`float`), `alignb 8` + `resq 1` (`double`), alongside scoped integral slots.
  - `.rodata`: Deduplicated constant pool emitting exact IEEE 754 bit patterns (`dd 0xXXXXXXXX` for binary32, `dq 0xXXXXXXXXXXXXXXXX` for binary64) plus 16-byte aligned sign masks (`__f32_sign_mask`, `__f64_sign_mask`).

## 2. Instruction Lowering (`FloatingPointInstructionGenerator`)

| Java Operation | `float` (Binary32) | `double` (Binary64) | Notes |
| --- | --- | --- | --- |
| Load / Store | `movss` | `movsd` | Exact bit representation in `.rodata`/`.bss` |
| Unary Negation (`-x`) | `movss xmm0, [__f32_sign_mask]` + `xorps` | `movsd xmm0, [__f64_sign_mask]` + `xorpd` | Preserves `-0.0` and NaN sign flip |
| Addition (`+`) | `addss` | `addsd` | Single-precision vs double-precision |
| Subtraction (`-`) | `subss` | `subsd` | Single-precision vs double-precision |
| Multiplication (`*`) | `mulss` | `mulsd` | Single-precision vs double-precision |
| Division (`/`) | `divss` | `divsd` | Native IEEE 754 `+/-Infinity` and `NaN` |
| Remainder (`%`) | `call fmodf` | `call fmod` | Aligned 16-byte stack frame; preserves live caller-saved GP & XMM regs |
| Int/Long -> Float/Double | `cvtsi2ss` | `cvtsi2sd` | 32-bit for `byte`/`short`/`char`/`int`; 64-bit for `long` |
| Float <-> Double | `cvtss2sd` | `cvtsd2ss` | Exact JLS 5.1.2 / 5.1.3 rounding |
| Float/Double -> Int/Long | `cvttss2si` + JLS guard | `cvttsd2si` + JLS guard | Maps `NaN` -> `0`, positive overflow -> `MAX_VALUE`, negative overflow -> `MIN_VALUE`; followed by `movsx`/`movzx` for `byte`/`short`/`char` |

## 3. Runtime Formatting, Raw Bits Mode & Linking

- **Dual Linking Strategy (`X86AssemblyGenerator` + `NativeExecutionService`):**
  - **Integer-only programs (`OutputMode.DEFAULT`):** Continue emitting pure syscall `_start` binaries linked via GNU `ld` with zero libc dependency.
  - **Floating-point / `OutputMode.RAW_BITS` programs:** Emit `global main`, `extern printf`, `extern fflush`, `extern fmod`, `extern fmodf` with SysV stack-aligned prologue/epilogue (`push rbp; mov rbp, rsp ... pop rbp; ret`) and automatically link with `gcc -no-pie <obj> -lm -o <exe>`.
- **Runtime Output Modes:**
  - `OutputMode.DEFAULT`: Inspects IEEE 754 bit patterns to format `"0.0"`, `"-0.0"`, `"Infinity"`, `"-Infinity"`, and `"NaN"` identically to Java before calling `printf("%.9g")` (`float`) or `printf("%.17g")` (`double`) and `fflush(0)`.
  - `OutputMode.RAW_BITS`: Emits `%s=0x%08x` (`float`) and `%s=0x%016llx` (`double`) for exact bit-level differential verification against `javac`/JVM (`Float.floatToIntBits` / `Double.doubleToLongBits`).
