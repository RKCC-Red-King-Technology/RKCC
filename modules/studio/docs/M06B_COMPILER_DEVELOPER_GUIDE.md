# RKCC Studio — Compiler Developer Onboarding & Integration Guide

**Audience**: RKCC Team (**Ankit**, **Janesh**, **Jatin**, **Ayush**, **Riya**, **Krishna**)  
**Module**: `modules/studio` (Java 21 LTS + JavaFX 21 + Maven)

---

## 1. Launching RKCC Studio Locally

### Initial Setup (Once When Online)
```powershell
cd modules/studio
mvn dependency:go-offline
mvn clean verify
```

### Daily Offline Launch (No Internet Needed)
```powershell
cd modules/studio
mvn -o javafx:run
```
Optional flags:
- `mvn -o javafx:run "-Dexec.args=--compiler"` -> Opens Studio with **Compiler Developer Tools** + **Compiler Explorer** ready.
- `mvn -o javafx:run "-Dexec.args=--extensions"` -> Opens **Extensions Hub**.
- Pass any workspace folder or source file path on the command line to open directly.

---

## 2. Connecting Your Local RKCC Compiler Build

1. Click the **Compiler Tools** wrench icon on the left Activity Rail (or `Run > Open Compiler Tools...`).
2. In **Local Compiler & Paths**:
   - **RKCC Dir/JAR**: Point to your compiled compiler directory (`modules/javacompiler`, `target/classes`, or `.jar`).
   - **RKCC Main Class**: Defaults to `rkcc.compiler.integration.CompilerCli`.
   - **Capabilities Flag**: Set e.g. `--capabilities-json` if your branch implements Schema v1 capability discovery.
3. Click **Apply & Save Local**:
   - Your private filesystem paths save strictly under `~/.rkcc-studio/compiler-local.properties` and **never pollute Git commits**.
4. Only if you want team-wide shared defaults (provider ID, build folder `.rkcc-build`, shared non-path flags), click **Export Portable `.rkcc-compiler.json`**.

---

## 3. Team Member Integration Checklists

### **Ankit** (Compiler Acceleration & `modules/boolean`)
- **Boolean Module (`modules/boolean`)**: Already auto-detected and functional inside **RKCC Boolean Compiler** (`BoolCompiler`).
- **Compiler Acceleration**: When adding caching, incremental compilation, parallel workers, or stage profiling to `modules/javacompiler`:
  1. Emit `capabilities.acceleration` in Schema v1 `--capabilities-json`.
  2. Emit `acceleration: { supported, enabled, cacheHit, hitCount, missCount, hitRatePercent, cachedDurationMs, uncachedDurationMs, changedUnits, unchangedUnits }` and `metrics.stageTimings` in `--json`.
  3. Studio automatically unlocks **Accelerate**, cache controls, **Performance** tab metrics, and `ACCELERATED_VS_BASELINE` benchmarking.

### **Janesh** (Compiler Optimizations & Assembly Diffs)
- Emit `capabilities.optimization` (`supported`, `levels`, `levelFlags`, `passes[]`, `passFlagPrefix`, `reportFlag`) in `--capabilities-json`.
- Emit `optimization: { supported, enabled, level, appliedPasses, passSummaries, codeSizeBytesBefore, codeSizeBytesAfter, rawReportText }` + optimized `.asm` in `--json`.
- Studio automatically unlocks **Optimize**, pass selection toggles, **Diff Comparison**, and `OPTIMIZED_VS_BASELINE` regression benchmarking.

### **Jatin** (IR / Middle-End / Analysis Passes)
- Emit optional `"ir": [ { "id": "tac", "title": "Three-Address IR", "formatId": "tac", "content": "..." } ]` in `--json` snapshots.
- Studio immediately displays structured artifacts in the **IR / Analysis** tab of **Compiler Explorer** (`ExportedIrArtifact`) with zero Studio code changes.

### **Ayush** (Frontend / Lexer / Parser / Semantic Diagnostics)
- Keep emitting `CompilerStageJsonExporter` snapshots (`tokens[]`, `ast{}`, `diagnostics[]`, `assembly`, `failedStage`).
- Include `location: { line, column }` on diagnostics so clicking a row in Studio's **Problems** panel navigates directly to the buggy line and column.

### **Riya** (QA, Diagnostics Verification & Benchmarking)
- Use **Benchmarks** panel (**Run Active Benchmark**) with configured warm-up + measured iterations -> **Export CSV...** / **Export JSON...** for repeatable offline spreadsheets and regression checks (`speedupRatio`, negative `percentageImprovement`).
- Use **Compiler Output** **Errors/Stderr Only** filter + **Save Log...** for clean defect reports.

### **Krishna** (RKCC Studio Host Environment & Contracts)
- Maintains Schema v1 parser (`CompilerCapabilityContractParser`), result snapshot parser (`CompilerContractResultParser`), provider lifecycle, UI workbench, and desktop verification.
