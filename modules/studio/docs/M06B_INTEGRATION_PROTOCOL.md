# RKCC Studio — Versioned Compiler Integration Protocol (Schema v1)

This document defines the exact stable CLI & JSON interface contract between any external RKCC compiler backend and **RKCC Studio**. Backends adhering to Schema v1 plug cleanly into RKCC Studio without modifying editor source files.

---

## 1. Capability Probe Contract (`rkccCapabilitiesFlag`, e.g. `--capabilities-json`)

When configured, Studio executes `<compilerCmd> <rkccCapabilitiesFlag>` with a `5s` timeout and parses stdout via `CompilerCapabilityContractParser` (`schemaVersion == 1`):

```json
{
  "schemaVersion": 1,
  "compilerName": "RKCC Java Compiler",
  "compilerVersion": "0.9.0",
  "supportedTargets": ["linux-x86_64"],
  "supportedLanguageFeatures": ["byte", "short", "char", "int", "long", "float", "double"],
  "capabilities": {
    "sourceCompilation": true,
    "tokenExport": true,
    "astExport": true,
    "semanticExport": true,
    "irExport": false,
    "assemblyGeneration": true,
    "objectGeneration": false,
    "nativeExecutableGeneration": false,
    "programExecution": false,
    "structuredDiagnostics": true,
    "stageProfiling": true,
    "acceleration": {
      "supported": true,
      "caching": true,
      "incrementalCompilation": true,
      "parallelCompilation": false,
      "stageProfiling": true,
      "flags": {
        "cache": "--cache",
        "cacheDir": "--cache-dir",
        "incremental": "--incremental",
        "parallel": "--parallel",
        "workers": "--workers",
        "profile": "--profile"
      },
      "extraFlags": []
    },
    "optimization": {
      "supported": true,
      "levels": ["NONE", "BASIC", "STANDARD", "AGGRESSIVE"],
      "levelFlags": {
        "NONE": "-O0",
        "BASIC": "-O1",
        "STANDARD": "-O2",
        "AGGRESSIVE": "-O3"
      },
      "passes": [
        {
          "id": "const-fold",
          "name": "Constant Folding",
          "description": "Evaluate pure constant expressions at compile time",
          "category": "Scalar",
          "defaultEnabled": true
        }
      ],
      "passSelectionSupported": true,
      "optimizationReportSupported": true,
      "passFlagPrefix": "-fpass=",
      "reportFlag": "--opt-report"
    }
  }
}
```

### Rules
- Missing fields default strictly to `false` / `disabled`.
- Unsupported `schemaVersion` values fail validation cleanly rather than silently guessing.
- Unrecognized target strings add a non-fatal warning rather than crashing capability detection.

---

## 2. Compilation JSON Snapshot Contract (`--input <file> --output <asm> --json`)

Aligned directly with upstream `CompilerStageJsonExporter` plus additive optional blocks parsed by `CompilerContractResultParser`:

```json
{
  "success": true,
  "sourceName": "Main.java",
  "targetArchitecture": "linux-x86_64",
  "failedStage": "UNKNOWN",
  "diagnostics": [
    {
      "code": "SEM-102",
      "severity": "ERROR",
      "phase": "SEMANTIC",
      "message": "Incompatible operand types",
      "file": "Main.java",
      "location": { "line": 4, "column": 12 }
    }
  ],
  "tokens": [
    { "type": "KEYWORD", "lexeme": "int", "location": { "line": 2, "column": 5, "offset": 18 } }
  ],
  "ast": {
    "nodeKind": "CompilationUnit",
    "value": "Main",
    "resolvedType": "",
    "constantValue": "",
    "location": { "line": 1, "column": 1 },
    "children": []
  },
  "ir": [
    {
      "id": "tac-ir",
      "title": "Three-Address IR",
      "formatId": "tac",
      "content": "t0 = 10 + 20\nreturn t0"
    }
  ],
  "assembly": "section .text\nglobal _start\n_start:\n    ret\n",
  "metrics": {
    "compilationTimeMs": 12.4,
    "stageTimings": {
      "LEXICAL": 1.8,
      "SYNTAX": 2.9,
      "SEMANTIC": 3.6,
      "CODEGEN": 4.1
    }
  },
  "acceleration": {
    "supported": true,
    "enabled": true,
    "cacheHit": true,
    "hitCount": 4,
    "missCount": 1,
    "hitRatePercent": 80.0,
    "cachedArtifactCount": 4,
    "cacheSizeBytes": 2048,
    "reusedArtifacts": ["Helper.o"],
    "recompiledArtifacts": ["Main.asm"],
    "cachedDurationMs": 4.1,
    "uncachedDurationMs": 12.4,
    "summary": "Cache hit on 4 unit(s)"
  },
  "optimization": {
    "supported": true,
    "enabled": true,
    "level": "STANDARD",
    "appliedPasses": ["const-fold", "dce"],
    "passSummaries": {
      "const-fold": "Folded 3 expressions",
      "dce": "Removed 2 unreachable instructions"
    },
    "codeSizeBytesBefore": 142,
    "codeSizeBytesAfter": 88,
    "rawReportText": "Reduced text section by 38%"
  }
}
```
