# RKCC Studio — Performance Measurement & Benchmarking Guide

## 1. Two Distinct Timing Provenances

`CompilationMetrics` strictly separates two numbers that must never be conflated:
1. **`editorMeasuredTotalMs`**: End-to-end OS process spawn -> compilation exit wall-clock time measured in RKCC Studio using `System.nanoTime()`.
2. **`compilerReportedTotalMs` & `stageTimings`**: Optional internal stage breakdown (`LEXICAL`, `SYNTAX`, `SEMANTIC`, `IR`, `OPTIMIZATION`, `CODEGEN`) emitted verbatim by compilers implementing `--json` metrics. Shown as `Unavailable` when a backend does not emit stage timings (e.g., `javac`).

---

## 2. Benchmark Runner (`CompilerService.runBenchmarkAsync`)

| Parameter | Bound / Behavior |
|---|---|
| `warmUpIterations` | Bounded `0`–`20` unrecorded warm-up runs before measurement starts (labeled clearly in methodology string). |
| `measuredIterations` | Bounded `1`–`50` (`BenchmarkRequest.MAX_ITERATIONS`) recorded durations in ms. |
| `BenchmarkMode` | `COMPILE_BENCHMARK`, `EXECUTION_BENCHMARK`, `ACCELERATED_VS_BASELINE`, `OPTIMIZED_VS_BASELINE`. |
| Cancellation | Responsive via `Stop` (`Shift+F6`), marking `BenchmarkResult.cancelled() == true` and aborting cleanly between or during iterations. |
| Output Equivalence | Dual-mode execution checks compare stdout + exit code of baseline vs improved runs (`equivalentProgramOutput`). |

---

## 3. Statistical Formulas & Regression Honesty (`BenchmarkStatistics`)

- **Min, Max, Mean, Median, Sample Standard Deviation** (`n - 1` Bessel-corrected denominator when `n > 1`, `0.0` when `n == 1`) computed over finite non-negative durations only.
- **Speedup Ratio**: `baselineMeanMs / improvedMeanMs` (returns `Double.NaN` cleanly if either mean is `<= 0` or non-finite).
- **Percentage Improvement**: `((baselineMeanMs - improvedMeanMs) / baselineMeanMs) * 100.0` — **preserves negative percentages honestly** (e.g. `-50.0%` slowdown if an "optimization" slows execution or adds compile overhead!).

---

## 4. Persistence & Export (`PerformanceHistoryService`)

- Persisted locally under `%LOCALAPPDATA%\RKCCStudio\compiler\benchmark-history.json` (`~/.rkcc-studio/compiler/benchmark-history.json` fallback), capped cleanly at `100` recent build metrics and `100` benchmark suites.
- Exports full metadata (`id`, `timestamp`, `compilerId`, `compilerVersion`, `operatingSystem`, `architecture`, `target`, `source`, `mode`, `methodology`, `warmUp`, `iterations`, `min`, `max`, `mean`, `median`, `stdDev`, `speedupRatio`, `percentageImprovement`, `equivalentProgramOutput`) via **Export CSV...** and **Export JSON...** in the **Benchmarks** dock tab.
