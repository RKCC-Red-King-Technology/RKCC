#pragma once

#include "source/source_location.h"

#include <string>

namespace rkcc::alias {

enum class DiagnosticSeverity {
    Error,
    Warning,
    Note
};

enum class CompilerPhase {
    Source,
    Lexer,
    Parser,
    Semantic,
    IR,
    CFG,
    PointsTo,
    Alias
};

/**
 * @brief Structured compiler diagnostic with code, severity, phase, and source span.
 */
struct Diagnostic {
    std::string code;
    DiagnosticSeverity severity = DiagnosticSeverity::Error;
    CompilerPhase phase = CompilerPhase::Source;
    std::string message;
    SourceRange range;

    const SourceLocation& location() const noexcept { return range.begin; }
};

std::string toString(DiagnosticSeverity severity);
std::string toString(CompilerPhase phase);
std::string formatDiagnostic(const Diagnostic& diagnostic);

} // namespace rkcc::alias
