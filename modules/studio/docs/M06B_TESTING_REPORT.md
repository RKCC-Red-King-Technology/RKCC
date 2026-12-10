# RKCC Studio — Milestone 06B Testing & Verification Report

**Test Timestamp**: `2026-12-07T16:41:23+05:30` (Full Maven Suite) & `2026-12-07T19:13:32+05:30` (Post-Polish Live Desktop Verification)  
**Branch**: `krishna/editor-workspace` (Local unpushed commits)

---

## 1. Automated Verification Summary

| Suite | Command | Result | Scope Covered |
|---|---|---|---|
| **Java / JUnit 5 + JavaFX UI (`mvn -o clean verify`)** | `mvn -o -f modules/studio/pom.xml clean verify` *(host desktop)* | **78 tests run, 0 failures, 0 errors, 0 skipped** | All M01–M06 regression tests (`63`) + M06B compiler tests (`15`) across `30` test classes |
| **Python Extension Capture (`unittest`)** | `python -m unittest discover -s modules/studio/scripts -v` | **6 tests run, 0 failures, 0 errors** (`0.375s`) | Extension capture CLI, manifest parsing, NLS resolution, CSV/JSON emission |

### M06B Compiler Test Classes Added
1. **`CompilerContractsAndParsersTest`** (`5` tests):
   - Schema v1 capability parsing & strict false-by-default fallback
   - Unsupported `schemaVersion` & malformed JSON rejection
   - `CompilerStageJsonExporter` tokens, AST, semantic diagnostics, assembly, metrics parsing
   - `javac` & `BoolCompiler` diagnostic regex parsing without fabricated line numbers
   - `ArtifactType` classification & `CompilerArtifact.markStale()`
2. **`ToolchainAndConfigSecurityTest`** (`5` tests):
   - Host `java`/`javac`/`gcc`/`ld`/`nasm`/`wsl`/`rkcc-java` detection
   - Traversal (`../../etc/passwd`) and shell metacharacter (`&&`, `;`, `$(...)`, `|`) sanitization in `CompilerConfiguration`
   - `SafeBuildCleanupService` isolation refusing workspace root and `user.home` while cleaning `.rkcc-build`
   - Portable `.rkcc-compiler.json` vs local developer properties separation
   - `JavaProjectTemplateService` template filtering & no-overwrite protection
3. **`CompilerExecutionAndBenchmarkTest`** (`4` tests):
   - Real JDK 21 compilation & execution + invalid rebuild runnable artifact invalidation
   - Real `modules/boolean` (`BoolCompiler`) x86-64 NASM compilation + semantic error detection
   - Contract `CompilerCli` `--capabilities-json`, `--json` token/AST/accel/opt snapshot, and live process cancellation (`Stop`)
   - `BenchmarkStatistics` (min/max/mean/median/stddev/speedup/negative regression/div-by-zero), `AssemblyComparison`, real `CompilerService.runBenchmarkAsync`, and CSV/JSON export
4. **`CompilerUiIntegrationTest`** (`1` JavaFX integration test):
   - `CompilerToolbar` button disablement for unsupported accel/opt backends
   - `CompilerExplorerPane` 5-tab update & `AssemblyComparison` diff tab trigger
   - `DeveloperDockCompilerTabs` compilation & benchmark UI ingestion

---

## 2. Live Desktop Verification & Visual Audit (`docs/screenshots/milestone-06b/`)

Executed via live `Stage` (`M06bLiveDesktopVerifier`, `scene.snapshot(null)`) across `1440x900` and `1000x650`:
1. `01-compiler-tools-and-toolchain.png`: Midnight Violet workbench, `Standard Java`, `Compiler Tools` sidebar, `Detected Toolchain`.
2. `02-diagnostics-and-problems-panel.png`: Real `javac` diagnostic row inside `Problems` tab.
3. `03-compile-and-run-output.png`: Real `java` execution (`Exit : 0`), `Compiler Output`, Status Bar timing.
4. `04-boolean-compiler-assembly-explorer.png`: Real `BoolCompiler` compiling `.bool` to NASM in `Compiler Explorer > Assembly`.
5. `05-contract-cli-ast-and-accel-opt.png`: Schema v1 Contract CLI activating `Accelerate`/`Optimize` + expanded `AST` tree.
6. `06-performance-dashboard.png`: `Performance` dashboard with wall-clock vs compiler timing + `BarChart`.
7. `07-benchmarks-history-and-export.png`: Persisted `Benchmarks` history table & CSV/JSON export toolbar.
8. `08-extensions-hub-regression.png`: M06 `Extensions Hub` preserved (`50 captured extensions`) cleanly alongside compiler chrome.
9. `09-responsive-1000x650.png`: Responsive toolbar wrapping at `1000x650` minimum size.

### Defects Discovered & Fixed During Verification
1. **Cancellation Race Condition**: `CompilerProcessManager.runBlocking` reset `cancelRequested` at entry, and `CompilerService.compileBlocking` re-probed `ToolchainDetector` synchronously before launching the compiler process. Fixed by moving `clearCancellation()` strictly to top-level async initiation, checking `cancelRequested` pre/post `pb.start()`, and reusing cached `latestToolchain`.
2. **Table Filler White Gradient**: Inspected `02` & `07` screenshots and styled `.studio-table .filler`, `.column-header-background .filler`, `.show-hide-columns-button`, plus constrained column resize policy (`CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN`).
3. **AST Initial Collapse & Dock Chart Clipping**: Auto-expanded parsed AST items in `CompilerExplorerPane.rebuildAstTree()`, tightened `CompilerToolbar` combo widths/padding, widened dock default split (`0.68`), and tightened `CompilerDeveloperToolsPane` label width (`84px`).
