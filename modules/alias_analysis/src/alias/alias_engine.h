#pragma once

#include "alias/alias_result.h"
#include "diagnostics/diagnostic_engine.h"
#include "points_to/points_to_result.h"

#include <string>
#include <string_view>

namespace rkcc::alias {

// Consumes validated PointsToAnalysisResult snapshots without mutating them and
// performs conservative object-level MustAlias / MayAlias / NoAlias classification.
class AliasAnalysis {
public:
    AliasAnalysis() noexcept = default;
    explicit AliasAnalysis(DiagnosticEngine& diagnostics) noexcept;

    InternalAliasQueryResult classifyPair(const PointerState& lhsState,
                                          const PointerState& rhsState,
                                          const AbstractMemoryModel& model,
                                          const PointsToState& contextState) const;

    InternalAliasQueryResult query(const PointsToAnalysisResult& ptaResult,
                                   const AliasQuery& query) const;

    InternalAliasQueryResult queryByName(const PointsToAnalysisResult& ptaResult,
                                         std::string_view lhsName,
                                         std::string_view rhsName,
                                         const std::string& functionName = "main",
                                         ProgramPointSelection selection =
                                             ProgramPointSelection::LastReachableState,
                                         InstructionId instructionId = kInvalidInstructionId) const;

    AliasReport buildPairwiseReport(const PointsToAnalysisResult& ptaResult,
                                    const std::string& functionName = "main",
                                    ProgramPointSelection selection =
                                        ProgramPointSelection::LastReachableState,
                                    InstructionId instructionId = kInvalidInstructionId) const;

private:
    DiagnosticEngine* diagnostics_ = nullptr;

    void emitQueryDiagnostic(std::vector<Diagnostic>& queryDiagnostics,
                             const std::string& code,
                             DiagnosticSeverity severity,
                             const std::string& message,
                             SourceRange range = SourceRange{}) const;
};

} // namespace rkcc::alias
