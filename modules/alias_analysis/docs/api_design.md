# Public API and Diagnostics Design

## 1. Header vs. Library Separation

Including `#include "alias_analysis.h"` in a C++ program **does not** automatically inspect the C++ file that contains the `#include` directive. Instead:
- **Public Header (`include/alias_analysis.h`):** Declares stable C++17 types (`Analyzer`, `AnalysisOptions`, `AnalysisResult`, `Diagnostic`, `AliasKind`) without exposing internal AST, parser, or solver headers.
- **Compiled Library (`rkcc_alias_analysis`):** Implements the frontend, IR/TAC, and alias analysis passes; linked via CMake (`target_link_libraries(<consumer> PRIVATE rkcc_alias_analysis)`).
- **Consumer Program:** Calls `analyzer.analyzeFile(...)` or `analyzer.analyzeSource(...)` passing the target C/C++ source to analyze.

---

## 2. Proposed Public C++17 API Sketch (`#include "alias_analysis.h"`)

```cpp
#pragma once
#include <cstddef>
#include <iosfwd>
#include <string>
#include <string_view>
#include <vector>

namespace rkcc::alias {

enum class AliasKind { MustAlias, MayAlias, NoAlias };
enum class DiagnosticSeverity { Error, Warning, Note };
enum class CompilerPhase { Source, Lexer, Parser, Semantic, IR, CFG, PointsTo, Alias };
enum class AnalysisAlgorithm { StraightLineFlowSensitive /* Future: Andersen, Steensgaard, CfgFlowSensitive */ };

struct SourceLocation {
    std::string file;
    std::size_t line = 0;
    std::size_t column = 0;
};

struct Diagnostic {
    std::string code;               // e.g., "LEX-001", "SYN-002", "SEM-003", "AA-001"
    DiagnosticSeverity severity = DiagnosticSeverity::Error;
    CompilerPhase phase = CompilerPhase::Source;
    std::string message;
    SourceLocation location;
};

struct PointsToEntry {
    std::string pointerName;
    std::vector<std::string> targets; // Ordered target names or "<unknown>" / "<uninitialized>"
    bool mayBeUninitialized = false;
    bool mayBeUnknown = false;
};

struct AnalysisOptions {
    AnalysisAlgorithm algorithm = AnalysisAlgorithm::StraightLineFlowSensitive;
};

class AnalysisResult {
public:
    bool success() const noexcept;
    const std::vector<Diagnostic>& diagnostics() const noexcept;
    const std::vector<std::string>& tacLines() const noexcept;
    std::string formatTAC() const;

    const std::vector<PointsToEntry>& pointsToSets() const noexcept;
    AliasKind queryAlias(std::string_view ptrA, std::string_view ptrB) const;
    AliasKind queryAliasAt(std::string_view ptrA, std::string_view ptrB, std::size_t programPoint) const;
    std::string formatAliasReport() const;

    void printTAC(std::ostream& os) const;
    void printAliasReport(std::ostream& os) const;
};

class Analyzer {
public:
    AnalysisResult analyzeFile(const std::string& filePath, const AnalysisOptions& options = {}) const;
    AnalysisResult analyzeSource(std::string_view sourceCode,
                                 std::string_view virtualFileName = "<string>",
                                 const AnalysisOptions& options = {}) const;
};

} // namespace rkcc::alias
```

### 2.1 API Design Contracts
- **Separation of Concerns:** `AnalysisResult` exposes structured data (`tacLines()`, `pointsToSets()`, `queryAlias()`, `diagnostics()`) separately from formatting helpers (`formatTAC()`, `printAliasReport()`).
- **Ownership & Thread Safety:** `Analyzer` is stateless and safe to invoke concurrently across independent inputs; `AnalysisResult` owns all returned strings and vectors by value with safe move/copy semantics.
- **Query Semantics:** `queryAlias(ptrA, ptrB)` evaluates at the final program point of `main`. Querying an undeclared pointer returns conservative `AliasKind::MayAlias` (never unsound `NoAlias`).
- **First Delivery:** Introduced in **Phase 9** (not postponed to Phase 15); Phase 15 refines multi-function/program-point query ergonomics and CMake package export.

### 2.2 Consumer Usage Example
```cpp
#include "alias_analysis.h"
#include <iostream>

int main() {
    rkcc::alias::Analyzer analyzer;
    auto result = analyzer.analyzeFile("sample.cpp");

    if (!result.success()) {
        for (const auto& diag : result.diagnostics()) {
            std::cerr << diag.location.file << ":" << diag.location.line
                      << ":" << diag.location.column << " [" << diag.code << "] "
                      << diag.message << "\n";
        }
        return 1;
    }

    result.printTAC(std::cout);
    result.printAliasReport(std::cout);
    return 0;
}
```

---

## 3. Diagnostics Architecture

### 3.1 Diagnostic Model & RKCC Studio Alignment
Fields (`code`, `severity`, `phase`, `message`, `location.{file, line, column}`) align directly with RKCC Studio's Schema v1 diagnostic contract (`modules/studio/docs/M06B_INTEGRATION_PROTOCOL.md`) so future CLI/JSON integration requires no schema redesign.

### 3.2 Error Categories & Stop-Pipeline Rules

| Code Prefix | Phase | Examples | Pipeline Behavior |
| --- | --- | --- | --- |
| `SRC-*` | Source | Missing/unreadable file | `Error`: Stop immediately, `success() == false` |
| `LEX-*` | Lexer | Invalid char (`@`), unterminated `/*` | `Error`: Continue scanning remaining tokens for batch reporting, stop before Parser/or fail cleanly |
| `SYN-*` | Parser | Missing `;`, malformed decl, unsupported syntax (`class`, `if` in Tier 1) | `Error`: Stop before Semantic/IR/Analysis, `success() == false` |
| `SEM-*` | Semantic | Undeclared var, duplicate decl, `*x` on `int`, `&(a+1)` | `Error`: Stop before IR/Analysis, `success() == false` |
| `AA-*` | Points-to / Alias | Uninitialized pointer dereference/query | `Warning` or `Note`: Continue with conservative `MayAlias` |

- **Key Principle:** Never silently ignore unsupported C++ syntax, and never report `success() == true` when frontend validation failed.
