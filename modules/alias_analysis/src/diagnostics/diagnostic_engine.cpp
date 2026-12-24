#include "diagnostics/diagnostic_engine.h"

#include <sstream>
#include <utility>

namespace rkcc::alias {

std::string toString(DiagnosticSeverity severity) {
    switch (severity) {
        case DiagnosticSeverity::Error:
            return "error";
        case DiagnosticSeverity::Warning:
            return "warning";
        case DiagnosticSeverity::Note:
            return "note";
    }
    return "error";
}

std::string toString(CompilerPhase phase) {
    switch (phase) {
        case CompilerPhase::Source:
            return "Source";
        case CompilerPhase::Lexer:
            return "Lexer";
        case CompilerPhase::Parser:
            return "Parser";
        case CompilerPhase::Semantic:
            return "Semantic";
        case CompilerPhase::IR:
            return "IR";
        case CompilerPhase::CFG:
            return "CFG";
        case CompilerPhase::PointsTo:
            return "PointsTo";
        case CompilerPhase::Alias:
            return "Alias";
    }
    return "Source";
}

std::string formatDiagnostic(const Diagnostic& diagnostic) {
    std::ostringstream oss;
    const SourceLocation& loc = diagnostic.range.begin;
    const std::string& fileName = loc.file.empty() ? std::string("<unknown>") : loc.file;
    oss << fileName << ':' << loc.line << ':' << loc.column << ": "
        << toString(diagnostic.severity) << ':';
    if (!diagnostic.code.empty()) {
        oss << " [" << diagnostic.code << ']';
    }
    oss << ' ' << diagnostic.message;
    return oss.str();
}

void DiagnosticEngine::report(std::string code,
                              DiagnosticSeverity severity,
                              CompilerPhase phase,
                              std::string message,
                              SourceRange range) {
    switch (severity) {
        case DiagnosticSeverity::Error:
            ++errorCount_;
            break;
        case DiagnosticSeverity::Warning:
            ++warningCount_;
            break;
        case DiagnosticSeverity::Note:
            ++noteCount_;
            break;
    }

    diagnostics_.push_back(Diagnostic{
        std::move(code),
        severity,
        phase,
        std::move(message),
        std::move(range)
    });
}

void DiagnosticEngine::reportError(std::string code,
                                   CompilerPhase phase,
                                   std::string message,
                                   SourceRange range) {
    report(std::move(code), DiagnosticSeverity::Error, phase, std::move(message), std::move(range));
}

void DiagnosticEngine::reportWarning(std::string code,
                                     CompilerPhase phase,
                                     std::string message,
                                     SourceRange range) {
    report(std::move(code), DiagnosticSeverity::Warning, phase, std::move(message), std::move(range));
}

void DiagnosticEngine::reportNote(std::string code,
                                  CompilerPhase phase,
                                  std::string message,
                                  SourceRange range) {
    report(std::move(code), DiagnosticSeverity::Note, phase, std::move(message), std::move(range));
}

void DiagnosticEngine::clear() noexcept {
    diagnostics_.clear();
    errorCount_ = 0;
    warningCount_ = 0;
    noteCount_ = 0;
}

} // namespace rkcc::alias
