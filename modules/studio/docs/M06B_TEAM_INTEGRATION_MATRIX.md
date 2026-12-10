# RKCC Studio — Team Integration Matrix (Milestone 06B)

Honest capability & readiness matrix following strict evidence classification:
- **Fully Functional**: Compiled, executed, and verified end-to-end right now in RKCC Studio.
- **Editor Infrastructure Ready**: Contract, parser, UI controls, and persistence complete; awaits compiler team branch flags/exports.
- **Partially Functional**: Core flow works locally while specific OS tools (`nasm`/WSL) are missing on host.
- **Blocked**: Environment lacks required external OS component.
- **Deferred**: Explicitly planned for later milestones (`M07+`).

| Component / Capability | Classification | Team Owner | Verification Evidence |
|---|---|---|---|
| Standard Java Compile (`javac`) & Run (`java`) | **Fully Functional** | Krishna / JDK 21 | `StandardJavaProvider`, `CompilerExecutionAndBenchmarkTest`, Screenshots `01`–`03` |
| RKCC Boolean Compiler (`modules/boolean` -> NASM) | **Fully Functional** | Ankit / Krishna | `RkccBooleanProvider`, `CompilerExecutionAndBenchmarkTest`, Screenshot `04` |
| Linux ELF64 Assembly Execution on Windows Host | **Blocked (Missing NASM / WSL Distro)** | Host Env | `ToolchainDetector` marks `nasm` & `wsl` unavailable honestly without fake pass |
| RKCC Java Compiler (`modules/javacompiler`) Host Integration | **Editor Infrastructure Ready** | Ayush / Krishna | Contract tested via compiled `CompilerCli` in `CompilerExecutionAndBenchmarkTest` & Screenshot `05` |
| Schema v1 Capability Probe (`--capabilities-json`) | **Fully Functional (Tested via Contract CLI)** | Krishna | `CompilerCapabilityContractParser`, `CompilerContractsAndParsersTest` |
| Compiler Explorer (`Assembly`, `Tokens`, `AST`, `Artifacts`) | **Fully Functional** | Krishna / Ayush | `CompilerExplorerPane`, `CompilerUiIntegrationTest`, Screenshots `04`–`05` |
| Extensible IR / Alias / Points-to View (`IR / Analysis` Tab) | **Editor Infrastructure Ready** | Jatin / Janesh | `ExportedIrArtifact`, `CompilerContractResultParser` |
| Compiler Acceleration UI, Cache Stats & Stage Timings | **Editor Infrastructure Ready** | Ankit | Disabled cleanly when unsupported (`Standard Java`), enabled on capability handshake (`CompilerUiIntegrationTest`) |
| Optimization Levels/Passes UI & Assembly Diff Comparison | **Editor Infrastructure Ready** | Janesh | `OptimizationConfiguration`, `AssemblyComparison`, `CompilerUiIntegrationTest` |
| Repeat Benchmark Suite (`Warm-up`, `Mean/Median/StdDev`, `CSV/JSON`) | **Fully Functional** | Riya / Krishna | `BenchmarkStatistics`, `PerformanceHistoryService`, `CompilerExecutionAndBenchmarkTest`, Screenshots `06`–`07` |
| Structured Diagnostics (`Problems`) & Source Navigation | **Fully Functional** | Ayush / Riya / Krishna | `CompilerContractResultParser`, `DeveloperDockCompilerTabs`, Screenshot `02` |
| Portable `.rkcc-compiler.json` vs Local Overrides & Safe Cleanup | **Fully Functional** | Krishna | `PortableCompilerConfigRepository`, `SafeBuildCleanupService`, `ToolchainAndConfigSecurityTest` |
| Interactive OS PTY Terminal / JGit / LSP4J / Multi-Cursor | **Deferred (`M07–M11`)** | Team / Future | Command Console clearly notes non-PTY scope; JGit/LSP4J stay disabled/planned |
