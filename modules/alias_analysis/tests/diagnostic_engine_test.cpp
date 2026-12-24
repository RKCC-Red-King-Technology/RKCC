#include "diagnostics/diagnostic_engine.h"

#include <iostream>
#include <string>

namespace {

int gFailures = 0;

void check(bool condition, const char* expr, int line) {
    if (!condition) {
        std::cerr << "FAIL line " << line << ": " << expr << '\n';
        ++gFailures;
    }
}

#define CHECK(cond) check((cond), #cond, __LINE__)

} // namespace

int main() {
    using namespace rkcc::alias;

    DiagnosticEngine engine;

    // DG-001: Empty state
    CHECK(engine.empty());
    CHECK(!engine.hasErrors());
    CHECK(engine.totalCount() == 0);
    CHECK(engine.errorCount() == 0);
    CHECK(engine.warningCount() == 0);
    CHECK(engine.noteCount() == 0);

    // DG-003, DG-004, DG-005: Warnings and notes do not mark analysis failed
    const SourceRange warnRange{{"input.cpp", 10, 2, 5}, {"input.cpp", 11, 2, 6}};
    engine.reportWarning("AA-001", CompilerPhase::Alias, "pointer may be uninitialized", warnRange);
    engine.reportNote("AA-002", CompilerPhase::Alias, "declared without initializer", warnRange);

    CHECK(!engine.empty());
    CHECK(!engine.hasErrors());
    CHECK(engine.warningCount() == 1);
    CHECK(engine.noteCount() == 1);
    CHECK(engine.errorCount() == 0);

    // DG-002, DG-006, DG-007, DG-008, DG-009: Error reporting, ordering, formatting
    const SourceRange errRange{{"input.cpp", 25, 3, 9}, {"input.cpp", 26, 3, 10}};
    engine.reportError("LEX-001", CompilerPhase::Lexer, "unsupported character '@'", errRange);

    CHECK(engine.hasErrors());
    CHECK(engine.errorCount() == 1);
    CHECK(engine.totalCount() == 3);

    const auto& diags = engine.diagnostics();
    CHECK(diags[0].severity == DiagnosticSeverity::Warning);
    CHECK(diags[1].severity == DiagnosticSeverity::Note);
    CHECK(diags[2].severity == DiagnosticSeverity::Error);
    CHECK(diags[2].location().line == 3);
    CHECK(diags[2].location().column == 9);

    const std::string formatted = formatDiagnostic(diags[2]);
    CHECK(formatted == "input.cpp:3:9: error: [LEX-001] unsupported character '@'");

    // DG-010: Lifecycle reset
    engine.clear();
    CHECK(engine.empty());
    CHECK(!engine.hasErrors());
    CHECK(engine.totalCount() == 0);
    CHECK(engine.errorCount() == 0);
    CHECK(engine.warningCount() == 0);
    CHECK(engine.noteCount() == 0);

    if (gFailures != 0) {
        std::cerr << "diagnostic_engine_test: " << gFailures << " failure(s)\n";
        return 1;
    }
    std::cout << "diagnostic_engine_test: all checks passed (10 cases)\n";
    return 0;
}
