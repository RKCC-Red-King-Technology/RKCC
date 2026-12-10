# RKCC Studio — Optimization Infrastructure & Janesh Integration Readiness

**Classification**: **Editor Infrastructure Ready** (Honest Boundary: compiler optimization passes remain inside the compiler modules; Studio supplies capability-gated UI controls, pass configuration, assembly diffing, and benchmark regression measurement).

---

## 1. Strict Honesty & Flag Safety

- Studio **never** hardcodes blind GCC/LLVM `-O0`–`-O3` flags onto compilers that do not support them.
- In `CompilerToolbar` and `CompilerDeveloperToolsPane`, optimization controls (`Optimize` button, Level dropdown, individual pass checkboxes, optimization report toggle) **stay disabled until the backend advertises `capabilities.optimization.supported = true`** and explicitly declares `supportedLevels`, `levelFlags`, and optional `passes`.

---

## 2. Models & Controls Wired in Studio

| Component | Package / Class | Purpose |
|---|---|---|
| Capability Contract | `rkcc.studio.compiler.capabilities.OptimizationCapabilities`, `OptimizationLevel`, `OptimizationPass` | Represents backend-declared optimization levels (`NONE`, `BASIC`, `STANDARD`, `AGGRESSIVE`), exact flag mapping (`levelFlags`), and pass descriptors (`id`, `name`, `description`, `defaultEnabled`). |
| User Configuration | `rkcc.studio.compiler.optimization.OptimizationConfiguration` | Holds `enabled`, `level`, `selectedPassIds`, and `requestReport`. |
| Optimization Report | `rkcc.studio.compiler.optimization.OptimizationReport` | Captures `appliedPasses`, `passSummaries`, `codeSizeBytesBefore`, `codeSizeBytesAfter`, and `rawReportText`. |
| Assembly Diff Engine | `rkcc.studio.compiler.optimization.AssemblyComparison` | Computes deterministic line-by-line assembly differences (`addedLines`, `removedLines`, `changedLines`), byte count delta, and heuristic instruction line count delta between baseline and optimized `.asm` outputs. |
| Side-by-Side / Diff View | `CompilerExplorerPane.showAssemblyDiff(...)` & `CompilerService.compareOptimizationAssemblyAsync(...)` | Compiles baseline vs optimized builds cleanly inside the isolated `.rkcc-build` directory and opens the diff summary tab inside the editor workspace, explicitly noting that fewer assembly instructions do not automatically guarantee faster execution without runtime benchmarking. |

---

## 3. Enabling Optimization Passes Once Janesh's Compiler Passes Are Merged

Janesh needs **zero** Studio code edits:
1. Return `capabilities.optimization` in Schema v1 `--capabilities-json` listing supported levels (`levelFlags`), pass IDs (`passes[]`), `passSelectionSupported`, and `passFlagPrefix` (e.g. `-fpass=`).
2. During `--json` compilation, populate `"optimization": { "supported": true, "enabled": true, "level": "STANDARD", "appliedPasses": [...], "passSummaries": { ... }, "codeSizeBytesBefore": ..., "codeSizeBytesAfter": ... }` and emit optimized NASM assembly.
3. Studio immediately unlocks Optimization level selection, pass toggles, `Diff Comparison`, and `OPTIMIZED_VS_BASELINE` benchmark comparison suites.
