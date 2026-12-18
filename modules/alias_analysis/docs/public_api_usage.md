# Public C++ API & Integration Guide — RKCC Alias Analysis Engine

## 1. Overview & Library Separation

External C++17 programs integrate the RKCC Alias Analysis Engine by including:

```cpp
#include "alias_analysis.h"
```

and linking against the compiled static library target **`rkcc_alias_analysis`** (or **`rkcc::alias_analysis`**). Consumers require **only** `modules/alias_analysis/include/` on their include path; all compiler frontend, IR, CFG, points-to, and alias internals under `src/` remain strictly `PRIVATE`.

`Analyzer` orchestrates the actual compiler pipeline (`SourceManager -> Lexer -> Parser -> SemanticAnalyzer -> IRGenerator -> IRValidator -> TACFormatter -> CFGBuilder -> CFGValidator -> PointsToAnalysis -> AnalysisResult`) on source strings or files, stopping immediately on fatal errors without fabricating partial output.

---

## 2. Core Public Types (`namespace rkcc::alias`)

- **`Analyzer`:** Stateless facade with `analyzeSource(std::string_view, AnalysisOptions = {})` and `analyzeFile(const std::filesystem::path&, AnalysisOptions = {})`.
- **`AnalysisOptions`:** `algorithm` (`AnalysisAlgorithm::Sequential` default, `AnalysisAlgorithm::Andersen`, or `AnalysisAlgorithm::Steensgaard`), `virtualFileName`, `includeProgramPointSnapshots`, `includeExplanations`, `includeCfgReport`, `includeConstraintsReport`.
- **`AnalysisResult`:** Value-copyable and movable handle owning immutable analysis state independently of `Analyzer` or caller string buffers:
  - Status & Metadata: `ok()`, `success()`, `algorithm()`, `statistics()`, `diagnostics()`, `formatDiagnostics()`
  - TAC Output: `tacLines()`, `formatTAC()`, `printTAC(std::ostream&)`
  - Points-to & Unification Data: `pointsToSets(functionName)`, `pointsToSetsAt(instructionId, selection, functionName)` (`Sequential` only), `equivalenceClasses(functionName)` (`Steensgaard` only)
  - Alias Queries: `queryAlias(lhs, rhs, ...)`, `queryAlias(lhsId, rhsId, ...)`, `findPointerId(...)`, `instructionIdAtProgramPoint(...)`, `pairwiseAliases(...)` (`BeforeInstruction`/`AfterInstruction` return `UnsupportedQueryContext` under `Andersen` and `Steensgaard`)
  - Reports: `formatPointsToReport()`, `printPointsToReport(os)`, `formatAliasReport()`, `printAliasReport(os)`, `formatCfgReport()`, `formatConstraintsReport()`, `printConstraintsReport(os)`

---

## 3. CMake Consumer Example

```cmake
cmake_minimum_required(VERSION 3.16)
project(my_alias_consumer LANGUAGES CXX)

add_subdirectory(path/to/RKCC/modules/alias_analysis alias_analysis_build)

add_executable(my_app main.cpp)
target_link_libraries(my_app PRIVATE rkcc::alias_analysis)
```

---

## 4. C++ Consumer Examples

### 4.1 Analyzing a Source String
```cpp
#include "alias_analysis.h"
#include <iostream>

int main() {
    rkcc::alias::Analyzer analyzer;
    const rkcc::alias::AnalysisResult result = analyzer.analyzeSource(R"(
        int main() {
            int a = 10;
            int b = 20;
            int *p = &a;
            int *q = p;
            int *r = &b;
            p = &b;
            return 0;
        }
    )");

    if (!result.ok()) {
        std::cerr << result.formatDiagnostics() << '\n';
        return 1;
    }

    result.printTAC(std::cout);
    result.printAliasReport(std::cout);

    const auto reassignId = result.instructionIdAtProgramPoint(5); // p = &b
    if (reassignId.has_value()) {
        const auto before = result.queryAlias(
            "p", "q", rkcc::alias::ProgramPointSelection::BeforeInstruction, *reassignId);
        const auto after = result.queryAlias(
            "p", "q", rkcc::alias::ProgramPointSelection::AfterInstruction, *reassignId);
        // before -> MustAlias, after -> NoAlias
        (void)before;
        (void)after;
    }
    return 0;
}
```

### 4.2 Analyzing a Source File & Algorithm Selection
See [examples/alias_analysis_demo.cpp](file:///D:/intership/RKCC-Alias-Analysis/RKCC/modules/alias_analysis/examples/alias_analysis_demo.cpp) and [examples/input.cpp](file:///D:/intership/RKCC-Alias-Analysis/RKCC/modules/alias_analysis/examples/input.cpp):
```bash
./alias_analysis_demo.exe path/to/input.cpp
./alias_analysis_demo.exe --andersen path/to/input.cpp
./alias_analysis_demo.exe --steensgaard path/to/input.cpp
./alias_analysis_demo.exe --compare-all path/to/input.cpp
```

---

## 5. Supported Subset Boundary

The public library currently supports Tier-1 straight-line C/C++: local `int` and `int*` variables, declarations, initialization, `&`, `*`, scalar arithmetic, nested `{ }` blocks, and `return`. Unsupported constructs (e.g., `int**`, `nullptr`, arrays, structs, heap allocation, branches, loops, and function calls) produce explicit frontend diagnostics with `result.ok() == false`.
