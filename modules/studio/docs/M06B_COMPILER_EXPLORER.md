# RKCC Studio — Compiler Explorer & Developer Dock Architecture

## 1. Compiler Explorer (`CompilerExplorerPane`)

Opened via toolbar **Explorer** (`Ctrl+Shift+E`), **View > Toggle Compiler Explorer**, or automatically upon compilation output containing assembly, tokens, or AST nodes.

### Five Read-Only Inspection Tabs
1. **Assembly**:
   - Displays emitted x86-64 NASM assembly with numbered lines (`1 | section .text`).
   - Live text search filter (`Filter/search assembly lines...`), **Copy** clipboard export, **Save...** `.asm` file export, **Open Side-by-Side** read-only editor tab (`MainShell.openTextInspectionTab`), and **Diff Comparison** (opens computed baseline-vs-optimized `AssemblyComparison` report).
   - Displays honest availability note when Standard JDK (`jvm-bytecode`) is active rather than an x86-64 compiler.
2. **Tokens**:
   - Table (`#`, `Type`, `Lexeme`, `Line`, `Col`, `Offset`) populated exclusively from backend `--json` `tokens[]` arrays (`ExportedToken`).
   - Search filter by token type/lexeme and click-to-jump directly to source line/column in the active editor!
   - Explicitly notes when active backend does not export tokens (zero duplicate frontend lexer).
3. **AST**:
   - Expandable `TreeView` of `ExportedAstNode` hierarchies (`nodeKind (value) : resolvedType [const=...] @ line:col`) with auto-expanded children, **Expand All** / **Collapse All**, search filter, and click-to-navigate source location.
4. **IR / Analysis**:
   - Clean, extensible inspection surface (`ExportedIrArtifact`) ready for future Three-Address IR, CFG, SSA, or Alias/Points-to analysis JSON dumps from Jatin / Ayush / Janesh without requiring UI rewrites.
5. **Artifacts**:
   - Lists actual verified build artifacts (`ArtifactType`, path, size in bytes, stale indicator `[STALE]`) with **Open**, **Copy Path**, **Reveal**, and **Clean Build** (`SafeBuildCleanupService`).

---

## 2. Developer Dock Compiler Tabs (`DeveloperDockCompilerTabs`)

All compiler dock views integrate seamlessly alongside M01–M06 tabs in `DeveloperDock`:
- **Problems**: Structured diagnostic table (`Severity | Stage | Code | Location | Message`) with click-to-jump navigation to exact source file, line, and column.
- **Compiler Output**: Filterable chronological build & runtime stdout/stderr log, **Errors/Stderr Only** toggle, **Copy**, **Save Log...**, and **Clear**.
- **Command Console**: Safe non-PTY process runner (`CompilerService.runCommandInWorkspaceAsync`) executing tokenized commands via `ProcessBuilder` with live **Stop** cancellation and clean note deferring full interactive PTY terminal to M10.
- **Performance**: Summary metrics contrasting `Editor Elapsed` wall-clock time (`System.nanoTime()`) against `Backend Reported` internal time, acceleration cache readout, and JavaFX `BarChart` comparing recent builds and stage timings.
- **Benchmarks**: Repeatable benchmark runner (`Run Active Benchmark`), statistical table (`Source | Compiler | Mode | Runs | Mean (ms) | Min / Max | Speedup / Δ%`), **Export CSV...**, **Export JSON...**, and **Clear History** confirmation.
