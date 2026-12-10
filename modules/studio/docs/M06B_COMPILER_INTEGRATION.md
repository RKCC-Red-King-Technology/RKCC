# RKCC Studio — Compiler Integration Reference

This document details all active `CompilerProvider` backends wired into `CompilerProviderRegistry` and how RKCC Studio executes and renders each backend honestly.

---

## 1. Registered Compiler Backends

| Provider ID | Display Name | Class | Active Status on `krishna/editor-workspace` |
|---|---|---|---|
| `rkcc-java` | `RKCC Java Compiler` | `RkccJavaCompilerProvider` | **Editor Infrastructure Ready** (`modules/javacompiler` lives on `upstream/main`; works immediately once local classes/JAR/script path is supplied) |
| `rkcc-boolean` | `RKCC Boolean Compiler (modules/boolean)` | `RkccBooleanProvider` | **Fully Functional** (Compiles real `.bool` boolean programs using checked-out `modules/boolean` `BoolCompiler` to Linux x86-64 NASM; ELF64 execution gated on Linux/WSL + NASM + `ld`) |
| `standard-java` | `Standard Java (javac / JVM)` | `StandardJavaProvider` | **Fully Functional** (Compiles `.java` into `.rkcc-build/classes/*.class` and runs bytecode via active JDK 21 `javac`/`java` with structured diagnostics & stdout/stderr capture) |

---

## 2. Backend Behaviors & Verified Outputs

### A. RKCC Java Compiler (`RkccJavaCompilerProvider`)
- **Invocation**: `java -cp <resolved classes/JAR> <rkccMainClass> --input <source> --output <buildDir>/<name>.asm --json [extra args]`, or `<rkccExecutablePath>` when configured as a custom executable.
- **Capability Handshake**: If `rkccCapabilitiesFlag` is configured (for example `--capabilities-json`), Studio executes a `5s`-bounded capability probe and validates the response via `CompilerCapabilityContractParser` (`schemaVersion == 1`). Otherwise, it advertises the verified baseline `CompilerCli` capabilities (`sourceCompilation`, `tokenExport`, `astExport`, `semanticExport`, `assemblyGeneration`, `structuredDiagnostics`, `target = linux-x86_64`) while leaving `acceleration` and `optimization` marked unsupported (`false`).
- **Stage Snapshot Parsing (`CompilerContractResultParser`)**: Reads `CompilerStageJsonExporter` JSON stdout (`success`, `failedStage`, `diagnostics[]`, `tokens[]`, `ast{}`, `assembly`, plus optional v1 `metrics`, `acceleration`, `optimization`, and `ir[]`), falling back to the emitted `.asm` file if stdout `assembly` is omitted.
- **Honest Behavior When Absent**: When neither `modules/javacompiler` nor a configured path exists, Studio reports `RKCC Java Compiler is not configured or detected locally` and refuses to simulate compilation.

### B. RKCC Boolean Compiler (`RkccBooleanProvider`)
- **On-Demand Module Compile**: Inspects `modules/boolean/src/java/compiler/bool/BoolCompiler.java`. If `modules/boolean/out/` has not been compiled yet, Studio automatically compiles `modules/boolean` `.java` sources into `<buildDir>/bool-compiler-classes/` using JDK `javac` (preserving `modules/boolean/` untouched).
- **Execution**: Invokes `compiler.bool.BoolCompiler <source> [--standalone]` capturing the emitted Linux x86-64 NASM `.asm` into `<buildDir>/<name>.asm` and parses phase-specific errors (`lexical error at L:C`, `syntax error`, `semantic error`, `limit error`) via `parseBoolCompilerOutput`.

### C. Standard Java Toolchain (`StandardJavaProvider`)
- **Compilation**: Runs `javac -d <buildDir>/classes <safeExtraArgs> <sourceFile>` using the active JDK `21.0.10` (or configured `javac` override).
- **Execution**: Runs `java -cp <buildDir>/classes <fqcnOrMainClass> <programArgs...>` capturing real program stdout, stderr, exit code, and `System.nanoTime()` elapsed milliseconds.
- **Diagnostics**: Parses exact `file:line:col: error|warning|note: msg` entries into clickable rows inside the **Problems** panel.

---

## 3. Target Compatibility Matrix

| Target (`TargetPlatform`) | Compatible Providers | Native Windows Execution |
|---|---|---|
| `linux-x86_64` (`TargetPlatform.LINUX_X86_64`) | `rkcc-java`, `rkcc-boolean` | Assembly generation (`✓`); Execution requires WSL + `nasm` + `ld`/`gcc` (marked unavailable when missing on host) |
| `jvm-bytecode` (`TargetPlatform.JVM_BYTECODE`) | `standard-java` | Direct local execution (`✓`) via Windows JDK 21 `java.exe` |
