# RKCC Studio — Milestone 06B Known Limitations & Honest Scope Boundaries

1. **`modules/javacompiler` Not Present in Active Local Branch (`krishna/editor-workspace`)**:
   - Upstream compiler source lives on `upstream/main` and was not force-merged into `krishna/editor-workspace`. Therefore `RKCC Java Compiler` defaults to unavailable until a developer either points `RKCC Dir/JAR` in **Compiler Tools** to their local build or merges `modules/javacompiler`.
2. **Linux x86-64 Native Execution on This Windows Host**:
   - Windows host has JDK 21 and MinGW `gcc`/`ld`, but **no `nasm` binary on `PATH` and no installed WSL Linux distribution**. Consequently, `RkccBooleanProvider` and `RkccJavaCompilerProvider` produce verified x86-64 NASM `.asm` assemblies, while ELF64 assembly/linking execution remains cleanly disabled with setup guidance.
3. **Acceleration & Optimization Runtime Backends**:
   - Studio's acceleration (`AccelerationConfiguration`, `CacheStatistics`, `AccelerationReport`) and optimization (`OptimizationConfiguration`, `OptimizationReport`, `AssemblyComparison`) controls remain disabled cleanly whenever the active compiler omits capability flags (`Ankit` and `Janesh` compiler PRs pending merge).
4. **Non-PTY Command Console**:
   - **Command Console** executes one-shot sanitized `ProcessBuilder` commands (no shell chaining, no interactive TTY/curses/vim). Full PTY terminal (`Pty4J`) remains cleanly scheduled for Milestone 10.
5. **Test Clipboard Host Dependency & Minor CSS Log Warnings**:
   - Existing `StudioUiSurfaceTest` exercises OS clipboard (`Clipboard.getSystemClipboard()`), which returns `null` inside restricted Windows sandboxes and passes cleanly (`78/78`) on normal host sessions (`BypassSandbox: true` / standard terminal).
   - Pre-existing RichTextFX gutter rule `*.editor-gutter-row` emits one JavaFX CSS lookup warning during headless CSS passes with no visual artifact.
6. **Deferred Roadmap Items**:
   - Interactive Source Control (`JGit`), Language Server (`LSP4J`), Debug Adapter (`DAP`), Neovim RPC, TextMate runtime execution, and Multi-Cursor editing remain intentionally deferred.
