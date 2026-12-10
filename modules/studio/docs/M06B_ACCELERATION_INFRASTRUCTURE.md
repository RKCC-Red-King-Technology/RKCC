# RKCC Studio — Acceleration Infrastructure & Ankit Integration Readiness

**Classification**: **Editor Infrastructure Ready** (Honest Boundary: Ankit's compiler-side caching, incremental dependency graph, and parallel workers live in compiler modules and are **not** duplicated inside Studio).

---

## 1. Strict Honesty & Ownership Boundary

- RKCC Studio does **not** run fake editor-side AST/artifact caches pretending to be compiler acceleration.
- In `CompilerToolbar` and `CompilerDeveloperToolsPane`, acceleration controls (`Accelerate` button, caching checkbox, incremental checkbox, parallel workers spinner, stage profiling toggle) **remain disabled with explicit unavailability tooltips** until the active `CompilerProvider` advertises `"acceleration": { "supported": true, ... }` via Schema v1 capabilities.
- Cache Hit Rate, Reused Artifacts, Changed/Unchanged Units, and Parallel Worker counts are **rendered solely from JSON fields emitted by the backend** (`AccelerationReport` / `CacheStatistics`), displaying `"Unavailable"` whenever the backend omits them.

---

## 2. Models & Controls Wired in Studio

| Component | Package / Class | Purpose |
|---|---|---|
| Capability Contract | `rkcc.studio.compiler.capabilities.AccelerationCapabilities` | Parses `supported`, `caching`, `incrementalCompilation`, `parallelCompilation`, `stageProfiling`, and CLI flag names (`cache`, `cacheDir`, `incremental`, `parallel`, `workers`, `profile`). |
| User Configuration | `rkcc.studio.compiler.acceleration.AccelerationConfiguration` | Holds `enabled`, `cachingEnabled`, `incrementalEnabled`, `parallelEnabled`, `workerCount`, optional `cacheDirectory`, and `stageProfilingEnabled`. |
| Telemetry & Cache Data | `rkcc.studio.compiler.acceleration.CacheStatistics` & `AccelerationReport` | Captures backend-reported `cacheHit`, `hitCount`, `missCount`, `hitRatePercent`, `cachedArtifactCount`, `cacheSizeBytes`, `invalidationReason`, `reusedArtifacts`, `recompiledArtifacts`, `changedUnits`, `unchangedUnits`, worker counts, and phase durations. |
| Provider CLI Mapping | `RkccJavaCompilerProvider` | Maps enabled settings strictly to flags declared by the active capability handshake (`flags.cache`, `flags.cacheDir`, `flags.incremental`, `flags.parallel`, `flags.workers`, `flags.profile`). |

---

## 3. Enabling Acceleration Once Ankit's Compiler Flags Are Merged

Ankit needs **zero** changes to RKCC Studio source code:
1. Expose a capability probe flag (for example `--capabilities-json`) returning Schema v1 JSON with `capabilities.acceleration.supported = true` and exact CLI flags under `flags`.
2. When compiling with `--json`, emit an `"acceleration": { ... }` object containing real `cacheHit`, `hitCount`, `missCount`, `cachedDurationMs`, `uncachedDurationMs`, and optional `"metrics": { "stageTimings": { ... } }`.
3. Configure `--capabilities-json` (or save into `<workspace>/.rkcc-compiler.json`), click **Re-detect Toolchain**, and Studio immediately activates Acceleration toggles, CLI invocation, and Performance Dashboard cache readouts.
