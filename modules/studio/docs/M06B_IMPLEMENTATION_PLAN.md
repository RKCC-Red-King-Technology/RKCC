# RKCC Studio — Milestone 06B Implementation Plan

**Milestone**: `M06B` — RKCC Java Compiler Integration, Acceleration & Optimization Infrastructure, Performance Benchmarking & Team Integration Readiness  
**Branch**: `krishna/editor-workspace` (incremental local commits; strict no-push policy)

---

## 1. Architecture Boundaries (`rkcc.studio.compiler.*`)

All compiler engine logic remains headless and JavaFX-independent inside `modules/studio/src/main/java/rkcc/studio/compiler/`:

```text
rkcc.studio.compiler/
├── capabilities/     # CompilerCapabilities, AccelerationCapabilities, OptimizationCapabilities, Schema v1 JSON parser
├── configuration/    # CompilerConfiguration, TargetPlatform, BuildCleanupService, PortableProjectCompilerConfig
├── diagnostics/      # CompilerDiagnostic, DiagnosticSeverity, CompilerStage, RkccJson & Textual Diagnostic Parsers
├── artifacts/        # CompilerArtifact, ArtifactType, ArtifactRegistry, SafeBuildCleaner
├── toolchain/        # ToolchainDetector, ToolStatus, ToolchainReport (java, javac, RKCC, boolean, nasm, gcc, ld, wsl)
├── provider/         # CompilerProvider, CompilerProviderRegistry, RkccJavaCompilerProvider, RkccBooleanProvider, StandardJavaProvider
├── execution/        # CompilationRequest, CompilationResult, ExecutionRequest, ExecutionResult, CompilerProcessManager, CompilerService
├── acceleration/     # AccelerationConfiguration, CacheStatistics, AccelerationReport, AccelerationService
├── optimization/     # OptimizationConfiguration, OptimizationLevel, OptimizationReport, AssemblyComparison, OptimizationService
└── benchmark/        # CompilationMetrics, PerformanceRecord, PerformanceHistoryService, BenchmarkRequest/Result/Statistics/Exporter
```

And headless-clean JavaFX presentation inside `rkcc.studio.ui.compiler/` wired into `MainShell`, `WorkspaceHeader`/`CompilerToolbar`, `EditorWorkspacePane`, `SidebarPane`, `DeveloperDock`, `WelcomeView`, `SettingsView`, `StatusBar`, and `StudioMenuBar`.

---

## 2. Implementation Phases (P0 -> P1)

1. **M06B.2 Compiler Provider & Capability Layer (P0)**:
   - Define `CompilerCapabilities`, `CompilationStage`, `TargetPlatform`, `CompilerConfiguration`, `CompilerProvider`, `CompilerProviderRegistry`.
   - Implement three distinct, honest providers:
     - `RkccJavaCompilerProvider`: Configures local `modules/javacompiler` (or custom CLI/JAR/classpath), probes `--help`/`--target`/`--capabilities`, invokes real `CompilerCli --input ... --json --output ...`, parses real tokens/AST/semantic/diagnostics/assembly + optional team acceleration/optimization schema fields cleanly. Auto-detects `modules/javacompiler` if present in workspace or local path; marks unavailable clearly when not configured.
     - `RkccBooleanProvider`: Directly compiles `.java`/boolean sources via `modules/boolean` (`compiler.bool.BoolCompiler`) right in this repository, producing real NASM `.asm` and structured lexical/syntax/semantic/limit diagnostics.
     - `StandardJavaProvider`: Invokes real `javac` and `java` for JVM bytecode `.class` compilation & execution (distinct from RKCC native x86-64).
2. **M06B.3 Compilation Lifecycle, Execution & Toolchain (P0)**:
   - Async `CompilerProcessManager` (`ProcessBuilder` arg lists, no shell string concatenation), bounded output buffers, `CompilationState` (`IDLE`, `VALIDATING`, `COMPILING`, `ASSEMBLING`, `LINKING`, `RUNNING`, `BENCHMARKING`, `COMPLETED`, `FAILED`, `CANCELLED`), reliable child process cancellation (`Stop`), stale artifact guard, safe build-directory cleanup (`Clean` / `Rebuild`), and `ToolchainDetector`.
3. **M06B.4 Compiler Explorer, Diagnostics & Artifact Explorer (P0/P1)**:
   - Docked/split `CompilerExplorerPane` (`Assembly Viewer` with search & side-by-side editor opening, `Token Viewer`, `AST Viewer`, extensible `IR / Analysis Ready` tab, `Artifacts Explorer`).
   - Upgraded `DeveloperDock` (`Problems` clickable source navigation, `Output` structured build logs, `Command Console` interactive bounded runner, `Performance` dashboard & charts, `Benchmarks` history & export).
4. **M06B.5–M06B.7 Acceleration, Optimization, Assembly Diff & Benchmarking (P0/P1)**:
   - Capability-gated Acceleration panel (caching/incremental/parallel/profiling controls disabled when backend lacks support; live `CacheStatistics` when provided).
   - Capability-gated Optimization panel (levels/passes/reports + real before-and-after `AssemblyComparison`).
   - Monotonic `System.nanoTime()` `CompilationMetrics`/`ExecutionMetrics`, JavaFX chart dashboard, repeatable warm-up + iteration `BenchmarkService` (min/max/mean/median/stddev, speedup, % improvement preserving negative deltas), persisted JSON history, CSV & JSON export.
5. **M06B.8–M06B.10 Dev Config, Onboarding, Contracts, Testing & Verification (P0)**:
   - `Compiler Developer Tools` panel in Sidebar + `SettingsView` compiler categories + portable `.rkcc-compiler.json` + safe Java project creation dialog & essential Welcome shortcuts.
   - Versioned Integration Protocol (`schemaVersion: 1`) + individual guides for Ankit, Janesh, Jatin, Ayush, Riya, Krishna + `M06B_TEAM_INTEGRATION_MATRIX.md` + comprehensive JUnit 5 suites + live desktop verification & screenshots (`docs/screenshots/milestone-06b/`).

---

## 3. Team Scope Discipline

- **No competing compiler algorithms** implemented inside Studio (no duplicate lexer/AST generator, no editor-side cache pretending to be Ankit's accelerator, no fake optimization passes).
- **No modifications** to `src/java/editor/` or `modules/boolean/` code; original M06 extension packages & tests stay intact.
