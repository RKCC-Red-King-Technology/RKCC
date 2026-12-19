# Public C++ API & External Integration Guide

## 1. Header vs. Compiled Library Architecture

Including `#include "alias_analysis.h"` provides the stable public C++17 interface to the compiled static library target **`rkcc_alias_analysis`** (CMake alias **`rkcc::alias_analysis`**). It is **not** a standalone header-only library, and including the header does **not** self-analyze the calling file; external consumers link against `rkcc::alias_analysis` and invoke `Analyzer::analyzeFile(...)` or `Analyzer::analyzeSource(...)` on Tier-1 C/C++ input. Internal headers under `src/` remain strictly `PRIVATE`.

---

## 2. Public Types & Verified Signatures (`namespace rkcc::alias`)

Verified against [include/alias_analysis.h](../include/alias_analysis.h):

- **Enums:**
  - `AnalysisAlgorithm`: `Sequential` (default), `Andersen`, `Steensgaard`
  - `AliasKind`: `NoAlias`, `MayAlias`, `MustAlias`
  - `ProgramPointSelection`: `LastReachableState`, `BeforeInstruction`, `AfterInstruction`
  - `AliasQueryStatus`: `Success`, `InvalidPointer`, `InvalidProgramPoint`, `UnreachableProgramPoint`, `UnsupportedQueryContext`, `InactivePointer`, `AmbiguousSymbol`, `UnknownFunction`, `AnalysisUnavailable`
  - `AliasDecisionReason`: `SameKnownSingleton`, `DisjointKnownSets`, `OverlappingTargetSets`, `IdenticalMultiTargetSets`, `FlowInsensitiveNoDefiniteProof`, `UninitializedPointer`, `UnknownTarget`, `ExpiredTarget`, `ReservedNullTarget`, `SummaryTarget`, `EmptyKnownSet`, `MissingOrInactivePointer`, `AmbiguousPointerName`, `InvalidQueryInput`, `UnreachablePoint`, `UnavailableAnalysis`
  - `AnalysisDiagnosticSeverity`: `Error`, `Warning`, `Note`
- **Core Structs:**
  - `PublicPointerId` (`Kind::Symbol` / `Kind::Temporary`, `id`, `isValid()`)
  - `PointsToEntry` (`pointerName`, `pointerId`, `functionName`, `targetLocationIds`, `targetNames`, `mayBeUninitialized`, `mayBeUnknown`, `mayBeNull`, `mayPointToExpired`)
  - `EquivalenceClassEntry` (`classId`, `functionName`, `pointerNames`, `pointerIds`, `targetLocationIds`, `targetNames`)
  - `AnalysisStatistics` (`pointerNodes`, `memoryObjects`, `concreteObjectNodes`, `addressOfConstraints`, `copyConstraints`, `uniqueEdges`, `unionAttempts`, `successfulUnions`, `redundantUnions`, `findOperations`, `equivalenceClassCount`, `maxClassSize`, `discoveredFacts`, `worklistPops`, `successfulPropagations`, `duplicatePropagations`)
  - `AliasQueryResult` (`status`, `kind`, `reason`, `explanation`, `functionName`, `lhs`, `rhs`, `lhsName`, `rhsName`, `selection`, `instructionId`, `programPoint`, `diagnostics`, `succeeded()`)
  - `AnalysisOptions` (`algorithm = AnalysisAlgorithm::Sequential`, `virtualFileName = "<string>"`, `includeProgramPointSnapshots = false`, `includeExplanations = false`, `includeCfgReport = false`, `includeConstraintsReport = false`)
- **Facade & Result Handle:**
  - `Analyzer`: Stateless facade with `analyzeSource(std::string_view, const AnalysisOptions& = {})` and `analyzeFile(const std::filesystem::path&, const AnalysisOptions& = {})`.
  - `AnalysisResult`: Copyable/movable immutable `std::shared_ptr`-backed handle outliving `Analyzer` and caller string buffers:
    - Status & Diagnostics: `ok()`, `success()`, `algorithm()`, `statistics()`, `diagnostics()`, `formatDiagnostics()`
    - TAC Output: `tacLines()`, `formatTAC()`, `printTAC(std::ostream&)`
    - Points-to & Classes: `pointsToSets(functionName = "main")`, `pointsToSetsAt(instructionId, selection, functionName = "main")` (`Sequential` only), `equivalenceClasses(functionName = "main")` (`Steensgaard` only)
    - Alias Queries: `queryAlias(lhs, rhs, ...)`, `queryAlias(PublicPointerId, PublicPointerId, ...)`, `findPointerId(...)`, `instructionIdAtProgramPoint(...)`, `pairwiseAliases(...)`
    - Reports: `formatPointsToReport()`, `printPointsToReport(os)`, `formatAliasReport()`, `printAliasReport(os)`, `formatCfgReport()`, `formatConstraintsReport()`, `printConstraintsReport(os)`

### Query Context & Ownership Contracts
- Under `Andersen` and `Steensgaard`, `BeforeInstruction` / `AfterInstruction` alias queries return `AliasQueryStatus::UnsupportedQueryContext` (`kind == std::nullopt`), and `pointsToSetsAt(...)` returns `{}`.
- Invalid `AnalysisAlgorithm` enum values fail cleanly with `API-002`; empty/directory/missing file paths emit `API-001` or `SRC-*`. Failed compilation sets `ok() == false` with empty TAC/points-to data and `AliasQueryStatus::AnalysisUnavailable` on queries.

---

## 3. External CMake Integration

Consumer projects include only `modules/alias_analysis/include/` (transitively propagated via `PUBLIC` target properties) and link `rkcc::alias_analysis` across multiple translation units safely:

```cmake
cmake_minimum_required(VERSION 3.16)
project(my_alias_consumer LANGUAGES CXX)

add_subdirectory(path/to/RKCC/modules/alias_analysis alias_analysis_build)

add_executable(my_app main.cpp)
target_link_libraries(my_app PRIVATE rkcc::alias_analysis)
```

See [examples/CMakeLists.txt](../examples/CMakeLists.txt) and [tests/external_consumer_test.cpp](../tests/external_consumer_test.cpp).

---

## 4. Compilable C++ Usage Examples

### 4.1 Source-String Analysis, Diagnostics & Program-Point Queries (`Sequential`)
```cpp
#include "alias_analysis.h"
#include <iostream>

int main() {
    rkcc::alias::Analyzer analyzer;
    const rkcc::alias::AnalysisResult res = analyzer.analyzeSource(R"(
        int main() {
            int a = 10; int b = 20;
            int *p = &a; int *q = p; int *r = &b;
            p = &b;
            return 0;
        }
    )");
    if (!res.ok()) {
        std::cerr << res.formatDiagnostics() << '\n';
        return 1;
    }

    res.printTAC(std::cout);
    res.printAliasReport(std::cout);

    const auto instId = res.instructionIdAtProgramPoint(5); // p = &b
    if (instId.has_value()) {
        const auto before = res.queryAlias(
            "p", "q", rkcc::alias::ProgramPointSelection::BeforeInstruction, *instId);
        const auto after = res.queryAlias(
            "p", "q", rkcc::alias::ProgramPointSelection::AfterInstruction, *instId);
        // before: MustAlias, after: NoAlias
        (void)before;
        (void)after;
    }
    return 0;
}
```

### 4.2 Algorithm Selection & Reports (`Andersen` / `Steensgaard`)
```cpp
rkcc::alias::Analyzer analyzer;
rkcc::alias::AnalysisOptions opts;
opts.algorithm = rkcc::alias::AnalysisAlgorithm::Steensgaard; // or Andersen
opts.includeExplanations = true;
opts.includeConstraintsReport = true;

const rkcc::alias::AnalysisResult res = analyzer.analyzeFile("path/to/input.cpp", opts);
if (res.ok()) {
    res.printConstraintsReport(std::cout); // constraints & equivalence classes C1..Ck
    for (const auto& cls : res.equivalenceClasses()) {
        std::cout << "C" << cls.classId << ": ptrs=" << cls.pointerNames.size()
                  << ", targets=" << cls.targetNames.size() << '\n';
    }
    std::cout << "unions=" << res.statistics().successfulUnions << '\n';
}
```
