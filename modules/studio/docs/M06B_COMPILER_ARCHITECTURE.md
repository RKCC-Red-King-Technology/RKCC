# RKCC Studio — Milestone 06B Compiler Architecture

**Author**: Krishna Israni (`krishna/editor-workspace`)  
**Scope**: Compiler workbench integration layer under `modules/studio/` without embedding compiler frontend/middle-end/codegen algorithms in the editor.

---

## 1. Architectural Separation Principle

RKCC Studio acts purely as a **host development environment** for compiler toolchains (`CompilerProvider`), preserving strict module boundaries across the RKCC ecosystem:

```
+-------------------------------------------------------------------------+
|                           RKCC Studio UI (JavaFX)                       |
|  CompilerToolbar | CompilerExplorerPane | DeveloperDockCompilerTabs     |
|  CompilerDeveloperToolsPane | NewJavaProjectDialog | SettingsView       |
+------------------------------------+------------------------------------+
                                     | async calls / immutable snapshots
                                     v
+-------------------------------------------------------------------------+
|                     Compiler Execution & Service Layer                  |
|  CompilerService | CompilerProcessManager | PerformanceHistoryService   |
|  PortableCompilerConfigRepository | SafeBuildCleanupService             |
+------------------+----------------------------------+-------------------+
                   |                                  |
                   v                                  v
+----------------------------------+  +-----------------------------------+
|  Capabilities & Diagnostics      |  |    CompilerProviderRegistry      |
|  - CompilerCapabilities (v1)     |  |  1. RkccJavaCompilerProvider      |
|  - CompilerCapabilityContract... |  |  2. RkccBooleanProvider           |
|  - CompilerContractResultParser  |  |  3. StandardJavaProvider          |
|  - ToolchainDetector             |  +-----------------------------------+
+----------------------------------+                  | ProcessBuilder
                                                      v
                                    [External Compiler / Runtime Processes]
```

### Core Boundaries
1. **No Duplicate Frontend Parsing**: Studio does not parse ASTs or tokenize Java source on behalf of a compiler inside `CompilerExplorerPane`; it renders only backend-exported JSON token streams and ASTs (`CompilerContractResultParser`) or displays an explicit availability message.
2. **Capability-Driven UI Gating**: UI controls in `CompilerToolbar` and `CompilerDeveloperToolsPane` inspect `CompilerCapabilities` (`acceleration().supported()`, `optimization().supported()`, `programExecution()`, etc.) and keep unsupported switches disabled with explicit reason tooltips rather than simulating fake cache hits or optimization speedups.
3. **Immutable Build-Bound Results**: Every `CompilationResult`, `CompilerArtifact`, `CompilerDiagnostic`, and `CompilationMetrics` instance carries a UUID `buildId`. Starting a new compilation invalidates runnable/fresh artifact flags (`CompilerArtifact.markStale()`) so failed rebuilds never run stale binaries silently.

---

## 2. Package Map (`rkcc.studio.compiler.*` & `rkcc.studio.ui.compiler`)

| Package | Responsibility |
|---|---|
| `rkcc.studio.compiler.capabilities` | `TargetPlatform`, `CompilationState`, `CompilationStage`, `AccelerationCapabilities`, `OptimizationLevel`, `OptimizationPass`, `OptimizationCapabilities`, `CompilerCapabilities`, `CompilerCapabilityContractParser` |
| `rkcc.studio.compiler.diagnostics` | `DiagnosticSeverity`, `CompilerDiagnostic`, `CompilerContractResultParser` (Schema v1 JSON + `javac` + `BoolCompiler` regex parsers) |
| `rkcc.studio.compiler.artifacts` | `ArtifactType`, `CompilerArtifact`, `ExportedToken`, `ExportedAstNode`, `ExportedIrArtifact` |
| `rkcc.studio.compiler.acceleration` | `AccelerationConfiguration`, `CacheStatistics`, `AccelerationReport` (Ankit integration contract) |
| `rkcc.studio.compiler.optimization` | `OptimizationConfiguration`, `OptimizationReport`, `AssemblyComparison` (Janesh integration contract) |
| `rkcc.studio.compiler.benchmark` | `CompilationMetrics`, `ExecutionMetrics`, `BenchmarkStatistics`, `BenchmarkRequest`, `BenchmarkResult`, `PerformanceHistoryService` |
| `rkcc.studio.compiler.configuration` | `CompilerConfiguration`, `PortableCompilerConfigRepository`, `SafeBuildCleanupService`, `JavaProjectTemplateService` |
| `rkcc.studio.compiler.toolchain` | `ToolStatus`, `ToolchainReport`, `ToolchainDetector` |
| `rkcc.studio.compiler.execution` | `CompilationRequest`, `CompilationResult`, `ExecutionRequest`, `ExecutionResult`, `CompilerProcessManager`, `CompilerService` |
| `rkcc.studio.compiler.provider` | `CompilerProvider`, `CompilerProviderRegistry`, `RkccJavaCompilerProvider`, `RkccBooleanProvider`, `StandardJavaProvider` |
| `rkcc.studio.ui.compiler` | `CompilerToolbar`, `CompilerExplorerPane`, `DeveloperDockCompilerTabs`, `CompilerDeveloperToolsPane`, `NewJavaProjectDialog` |

---

## 3. Process Lifecycle & Cancellation Safety

- **Bounded Process Execution (`CompilerProcessManager`)**: Runs compiler, runtime, and utility commands via `ProcessBuilder` with a single active tracked `Process`, `1 MB` stdout/stderr stream cap (`MAX_STREAM_BYTES`), `60s` timeout guard (`DEFAULT_TIMEOUT_SECONDS`), and full `ProcessHandle.descendants()` tree termination.
- **Pre-Launch Race Prevention**: `CompilerProcessManager.clearCancellation()` is invoked strictly when a top-level `CompilerService` async operation begins. If the user hits **Stop** (`cancelCurrentOperation()`, `Shift+F6`) while toolchain/validation prep is in flight, `runBlocking` observes `cancelRequested` both immediately before `pb.start()` and immediately after process registration and aborts without launching a runaway build.
- **Stale Toolchain Caching**: `CompilerService.compileBlocking` reuses `latestToolchain` once populated (refreshed on workspace change or explicit `Re-detect Toolchain`) so repeated builds do not waste ~1s spawning `java -version` / `wsl` / `gcc` probes on every compile click.

---

## 4. Security & Isolation Guarantees

1. **Argument Sanitization (`CompilerConfiguration`)**: Strips null bytes, newlines, and dangerous shell-chaining patterns (`&&`, `||`, `;`, `|`, `` ` ``, `$(`) from extra compiler args and program runtime args before passing literal argv arrays to `ProcessBuilder` (no `cmd /c` wrapper shell).
2. **Safe Build Isolation (`SafeBuildCleanupService`)**: Clean refuses paths outside an isolated build subdirectory (`relativeBuildDir`, default `.rkcc-build`), preventing accidental deletion of workspace root sources, user home folders, or OS roots (`C:\`, `/`), and verifies paths are not symlinks before walking bounded depth `<= 6`.
3. **Portable vs Private Split (`PortableCompilerConfigRepository`)**: Portable project builds commit only relative/non-machine settings to `<workspace>/.rkcc-compiler.json`, while local paths (`rkccCompilerLocation`, JDK/NASM/GCC/ld overrides) stay isolated under `~/.rkcc-studio/compiler-local.properties`.
