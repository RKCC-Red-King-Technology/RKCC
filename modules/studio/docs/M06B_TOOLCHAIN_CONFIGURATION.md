# RKCC Studio — Toolchain Detection & Portable Configuration

## 1. Local Toolchain Detection (`ToolchainDetector`)

`ToolchainDetector` probes actual binaries and module directories without guessing or fabricating versions:

| Tool ID | Detection Logic | Status on Dev Host (`2026-12-07`) |
|---|---|---|
| `java` | Configured `javaExecutablePath` override -> `java.home/bin/java(.exe)` -> `PATH` | **Available** (`java version "21.0.10" 2026-01-20 LTS`) |
| `javac` | Configured `javacExecutablePath` override -> `java.home/bin/javac(.exe)` -> `PATH` | **Available** (`javac 21.0.10`) |
| `rkcc-java` | Configured executable -> `rkccCompilerLocation` -> workspace/cwd `modules/javacompiler` (`target/classes` or JAR) -> `JavaCompiler` | **Not Present Locally** (`modules/javacompiler` on `upstream/main`; configurable via Compiler Developer Tools) |
| `rkcc-boolean` | Workspace/cwd `modules/boolean/src/java/compiler/bool/BoolCompiler.java` | **Available** (`modules/boolean` detected cleanly) |
| `nasm` | Configured override -> `nasm` on `PATH` | **Unavailable** (`nasm` not installed locally; needed only to assemble `.asm` -> `.o` on Linux/WSL) |
| `gcc` | Configured override -> `gcc` on `PATH` (`C:\MinGW\bin\gcc.exe`) | **Available** |
| `ld` | Configured override -> `ld` on `PATH` (`C:\MinGW\bin\ld.exe`) | **Available** |
| `wsl` | Windows `C:\Windows\System32\wsl.exe -l -q` check (2s bounded probe) | **Unavailable** (`wsl.exe` installed, no Linux distro installed) |

---

## 2. Two-Tier Configuration Architecture

RKCC Studio deliberately separates shared team build settings from private local paths so team members never commit `C:\Users\<name>\...` machine paths to Git:

### Tier 1 — Portable Project Config (`<workspace>/.rkcc-compiler.json`)
Saved only when the developer explicitly clicks **Export Portable `.rkcc-compiler.json`** (`PortableCompilerConfigRepository.savePortableProjectConfig`):
- `activeProviderId` (`rkcc-java`, `rkcc-boolean`, `standard-java`)
- `targetPlatform` (`linux-x86_64`, `jvm-bytecode`)
- `relativeBuildDir` (sanitized to stay strictly inside workspace root, default `.rkcc-build`)
- `rkccMainClass` (default `rkcc.compiler.integration.CompilerCli`)
- `rkccCapabilitiesFlag` (e.g. `--capabilities-json`)
- `extraCompilerArgs`, `programArgs` (sanitized against null bytes, newlines, shell metacharacters)
- `acceleration` & `optimization` capability preferences

### Tier 2 — Local Developer Overrides (`~/.rkcc-studio/compiler-local.properties`)
Saved automatically when clicking **Apply & Save Local** in **Compiler Tools**:
- `rkccCompilerLocation` (local path to `modules/javacompiler`, `target/classes`, or `.jar`)
- `rkccExecutablePath` (custom launcher script/binary if not running via `java -cp`)
- `javaExecutablePath`, `javacExecutablePath`, `nasmExecutablePath`, `gccExecutablePath`, `linkerExecutablePath`

**Precedence Rule (`PortableCompilerConfigRepository.loadMerged`)**:
Starts from defaults -> overlays portable `<workspace>/.rkcc-compiler.json` (if present) -> applies local machine tool paths from `~/.rkcc-studio/compiler-local.properties`.

---

## 3. Project Templates (`JavaProjectTemplateService` / `NewJavaProjectDialog`)

Accessible via **Welcome > New Java / RKCC Project...**, **File > New Java / RKCC Project...**, or **Command Palette**:
- `Basic Arithmetic (RKCC & Standard Java)`
- `Primitive Data Types & Explicit Casts`
- `Conditional Statements & Loops (Standard Java)`
- `Basic Program Output (Standard Java)`
- `Boolean Logic Expressions (modules/boolean)`

Creates `<projectDir>/src/<ClassName>.java` and portable `<projectDir>/.rkcc-compiler.json` cleanly while **refusing to overwrite an existing project directory** and sanitizing folder/file names against `..`, `/`, and `\`.
