#pragma once

#include "diagnostics/diagnostic.h"

#include <cstddef>
#include <string>
#include <vector>

namespace rkcc::alias {

/**
 * @brief Collects, counts, and exposes compiler diagnostics in deterministic order.
 */
class DiagnosticEngine {
public:
    void report(std::string code,
                DiagnosticSeverity severity,
                CompilerPhase phase,
                std::string message,
                SourceRange range);

    void reportError(std::string code,
                     CompilerPhase phase,
                     std::string message,
                     SourceRange range);

    void reportWarning(std::string code,
                       CompilerPhase phase,
                       std::string message,
                       SourceRange range);

    void reportNote(std::string code,
                    CompilerPhase phase,
                    std::string message,
                    SourceRange range);

    bool hasErrors() const noexcept { return errorCount_ > 0; }
    bool empty() const noexcept { return diagnostics_.empty(); }

    std::size_t errorCount() const noexcept { return errorCount_; }
    std::size_t warningCount() const noexcept { return warningCount_; }
    std::size_t noteCount() const noexcept { return noteCount_; }
    std::size_t totalCount() const noexcept { return diagnostics_.size(); }

    const std::vector<Diagnostic>& diagnostics() const noexcept { return diagnostics_; }

    void clear() noexcept;

private:
    std::vector<Diagnostic> diagnostics_;
    std::size_t errorCount_ = 0;
    std::size_t warningCount_ = 0;
    std::size_t noteCount_ = 0;
};

} // namespace rkcc::alias
