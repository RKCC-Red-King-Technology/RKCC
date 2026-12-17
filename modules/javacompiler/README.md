# JavaCompiler

Modular Java-to-x86 assembly compiler infrastructure for RKCC.

## Project Introduction

`JavaCompiler` (`rkcc.compiler:javacompiler`) is a modular compiler project built in Java for RKCC. Its core design centers on an extensible `AbstractTypeParser` and contract-driven pipeline architecture that maps Java language constructs and data types to x86 assembly output:

```text
Java Source Code -> Lexer -> Token Stream -> Parser -> AST -> Semantic Analyzer -> Typed AST -> Assembly Generator
```

## Project Objective

- Establish a clean, modular compiler pipeline encompassing lexical analysis, extensible type parsing, syntactic AST construction, semantic validation, and x86 assembly generation.
- Enable four developers (**Krishna**, **Jatin**, **Janesh**, and **Riya**) to build their modules independently against shared contracts.
- Support reliable automated unit testing with JUnit 5 and reproducible builds with Maven.

## Documentation

- [AGENTS.md](AGENTS.md) — Project context, development workflow, Git rules, and module ownership boundaries (read before implementing any milestone).
- [docs/DEVELOPER_GUIDE.md](docs/DEVELOPER_GUIDE.md) — Setup, build/test commands, module onboarding guide, and Git/PR workflow.
- [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) — Compiler pipeline diagram, finalized contracts, dependency graph, and type extensibility roadmap.
- [docs/TEAM_CONTRACT.md](docs/TEAM_CONTRACT.md) — Team responsibilities (Krishna, Jatin, Janesh, Riya, Ayush, Ankit), actual shared APIs, and integration rules.
- [docs/TEAM_INTEGRATION_AUDIT.md](docs/TEAM_INTEGRATION_AUDIT.md) — Detailed audit of merged team deliverables on `main` and integration gap resolution.
- [docs/COMPILER_PIPELINE.md](docs/COMPILER_PIPELINE.md) — End-to-end compilation stages, data flow, Mermaid diagrams, and diagnostic propagation.
- [docs/TYPE_SYSTEM.md](docs/TYPE_SYSTEM.md) — `TypeRegistry`, `AbstractTypeParser`, the 7 numeric primitive types, and the boolean value subset.
- [docs/FLOATING_POINT_ARCHITECTURE.md](docs/FLOATING_POINT_ARCHITECTURE.md) — IEEE 754 `float`/`double` type system, decimal & hexadecimal float literals, JLS promotions, and explicit casts.
- [docs/SSE2_BACKEND.md](docs/SSE2_BACKEND.md) — XMM scratch register allocator, `.rodata` bit-exact constants, `fmod`/`fmodf`, JLS narrowing guards, and `gcc -lm` linking.
- [docs/BACKEND_TARGET.md](docs/BACKEND_TARGET.md) — Linux x86-64 NASM backend target details and Windows host toolchain status.
- [docs/BUILD_AND_RUN.md](docs/BUILD_AND_RUN.md) — Maven build verification, `CompilerCli` usage (including `--run`), JSON stage exports, and exit codes.
- [docs/FEATURE_MATRIX.md](docs/FEATURE_MATRIX.md) — Exact per-stage support matrix for Java types and operations.
- [docs/NATIVE_EXECUTION_GUIDE.md](docs/NATIVE_EXECUTION_GUIDE.md) — Linux ELF64 NASM + GNU `ld` workflow, Windows toolchain audit, and prerequisite setup.
- [docs/DIFFERENTIAL_TESTING.md](docs/DIFFERENTIAL_TESTING.md) — Differential verification against `javac`/JVM and seeded randomized arithmetic tests.
- [docs/BUG_FIX_REPORT.md](docs/BUG_FIX_REPORT.md) — Root-cause fixes and regression tests for compiler defects discovered during validation.
- [docs/COMPILER_TEST_REPORT.md](docs/COMPILER_TEST_REPORT.md) — Windows verification (`162` tests), passing Linux & Windows CI run [`46621560452`](https://github.com/Krishna2132/JavaCompiler/actions/runs/46621560452), and JaCoCo coverage (`85.9%` instr, `75.9%` branch).
- [docs/INTEGRATION_TEST_REPORT.md](docs/INTEGRATION_TEST_REPORT.md) — Integration test and live CLI demonstration summary.
- [docs/CI_WORKFLOW.md](docs/CI_WORKFLOW.md) — Cross-platform GitHub Actions CI (`windows-verification` + `linux-native-verification`).
- [docs/PROGRESS.md](docs/PROGRESS.md) — Foundation readiness checklist, completed/pending milestones, verified test results, and open TODOs.
- [docs/WORK_LOG.md](docs/WORK_LOG.md) — Chronological engineering integration and validation work log.

## Package Structure & Ownership

| Package | Responsibility | Owner |
| --- | --- | --- |
| `rkcc.compiler.core` | Core stage contracts, `AbstractTypeParser`, and type registry | Krishna |
| `rkcc.compiler.lexer` | Lexical analysis and token stream generation | Krishna |
| `rkcc.compiler.diagnostics` | Shared diagnostics, severities, and source spans | Krishna |
| `rkcc.compiler.integration` | End-to-end compiler pipeline (`CompilerPipeline`), AST-semantic adapter, JSON stage exporter, and CLI | Krishna |
| `rkcc.compiler.parser` | Syntactic analysis, `IntegralTypeParser` (`TypeRegistry` dispatch), and AST construction | Jatin & Krishna |
| `rkcc.compiler.ast` | AST node contracts and structural representations | Jatin |
| `rkcc.compiler.semantic` | Symbol tables, semantic validation, and typed AST | Janesh |
| `rkcc.compiler.types` | Extensible type system (initial integral subset first) | Janesh *(with Krishna on shared descriptors)* |
| `rkcc.compiler.codegen` | Target x86 assembly generation *(Linux x86-64 NASM proposed)* | Riya |

## Development Prerequisites

- **Java Development Kit (JDK):** Java 17 or newer (built with Java 17 release compatibility)
- **Build Tool:** Apache Maven 3.9+
- **Version Control:** Git

## Build & Test Instructions

From the repository root (`JavaCompiler`):

```bash
mvn clean compile
mvn clean verify
java -cp target/classes rkcc.compiler.integration.CompilerCli --input examples/01_basic_arithmetic.java -o examples/output/01_basic_arithmetic.asm --verbose
```

## Current Project Status

- **Milestone 01 — Maven Project Initialization:** Completed (`e3d16e0`).
- **Milestone 02 — Common Compiler Architecture:** Completed (`c0f0a5f`).
- **Milestone 03 — Abstract Type Parser & Essential Shared Contracts:** Completed (`2d6148f`, `87509dd`, `c16fe87`, `9057086`).
- **Milestone 04 — Token Model & Source Location:** Completed (`bfbd94f`).
- **Milestone 05 — Token Stream Implementation:** Completed (`5e95aae`).
- **Milestone 06 — Java Lexer Implementation:** Completed (`4448d80`).
- **Milestone 07 — Compiler Diagnostics & Error Handling:** Completed (`d6e6ea9`).
- **Milestone 08 — Type Registry & Type Parser Management:** Completed (`7680364`).
- **Milestone 09A — Shared Compiler Contracts & Foundation Integration Testing:** Completed (`62` passing tests).
- **Milestone 09B & Hardening — Team Integration, Native Execution Framework, Differential Validation & JaCoCo (`krishna/compiler-integration`):** Completed.
  - Integrated Jatin's `Parser`/AST (with `IntegralTypeParser` via `TypeRegistry`, `CharacterLiteralNode`, and bounded nesting depth), Janesh's `SemanticAnalyzer` & integer type system (`byte`, `short`, `char`, `int`, `long` via `AstSemanticAdapter`), and Riya's `X86AssemblyGenerator` (`x86_64-nasm-proposed`, hardened with stack spilling & NASM-safe labels) into `CompilerPipeline`, `CompilerStageJsonExporter`, and `CompilerCli`.
  - Built `NativeToolchainDetector`, `NativeExecutionService`, `NativeTestPreconditions` (strict mode for Linux CI), differential `javac`/JVM verification, seeded randomized arithmetic validation, JaCoCo reporting (`85.9%` instructions, `75.9%` branches across `79` classes), and `.github/workflows/ci.yml`.
  - Verified locally with `mvn clean verify`: `162` tests (`154` executed & passing, `0` failures, `0` errors, `8` skipped Linux `nasm`/`ld` checks on Windows). GitHub Actions run [`46621560452`](https://github.com/Krishna2132/JavaCompiler/actions/runs/46621560452) (`6dbbfce`) **passed both Windows CI and strict Linux x86-64 NASM native CI** (`0` skipped tests, native sample CLI execution passed).
- **Floating-Point (`float`, `double`), Explicit Primitive Casts & SSE/SSE2 Backend (`krishna/floating-point`):** Completed (`184` tests, `173` passing + `11` skipped native checks on Windows, `87.3%` instruction / `76.6%` branch JaCoCo coverage across `94` classes; awaiting Linux CI execution after push).
- **Module 3 Diagnostics:** Structured diagnostics include stable codes/severity/phases, exact locations and source spans, actionable details, caret/source snippets, JSON ranges, and IDE-style CLI formatting.
- **Pending Future Work:** `String` type integration (Ayush), Studio problem-navigation wiring, classes/methods, and Linux native execution verification of boolean/control-flow backends. Module 2 control flow is integrated end to end: boolean expressions, `if`/`else`, `while`, `for`, `break`, `continue`, and integral prefix/postfix `++`/`--`.
