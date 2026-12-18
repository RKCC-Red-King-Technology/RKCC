#pragma once

#include "alias/alias_result.h"
#include "andersen/andersen_result.h"
#include "diagnostics/diagnostic_engine.h"
#include "points_to/points_to_result.h"
#include "steensgaard/steensgaard_result.h"

#include <string>
#include <string_view>

namespace rkcc::alias {

// Consumes validated PointsToAnalysisResult or AndersenAnalysisResult snapshots
// without mutating them and performs conservative MustAlias / MayAlias / NoAlias classification.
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

    InternalAliasQueryResult queryAndersen(const AndersenAnalysisResult& andersenResult,
                                           const AliasQuery& query) const;

    InternalAliasQueryResult queryAndersenByName(
        const AndersenAnalysisResult& andersenResult,
        std::string_view lhsName,
        std::string_view rhsName,
        const std::string& functionName = "main",
        ProgramPointSelection selection = ProgramPointSelection::LastReachableState,
        InstructionId instructionId = kInvalidInstructionId) const;

    AliasReport buildAndersenPairwiseReport(const AndersenAnalysisResult& andersenResult,
                                            const std::string& functionName = "main") const;

    InternalAliasQueryResult querySteensgaard(const SteensgaardAnalysisResult& steensgaardResult,
                                              const AliasQuery& query) const;

    InternalAliasQueryResult querySteensgaardByName(
        const SteensgaardAnalysisResult& steensgaardResult,
        std::string_view lhsName,
        std::string_view rhsName,
        const std::string& functionName = "main",
        ProgramPointSelection selection = ProgramPointSelection::LastReachableState,
        InstructionId instructionId = kInvalidInstructionId) const;

    AliasReport buildSteensgaardPairwiseReport(
        const SteensgaardAnalysisResult& steensgaardResult,
        const std::string& functionName = "main") const;

private:
    DiagnosticEngine* diagnostics_ = nullptr;

    void emitQueryDiagnostic(std::vector<Diagnostic>& queryDiagnostics,
                             const std::string& code,
                             DiagnosticSeverity severity,
                             const std::string& message,
                             SourceRange range = SourceRange{}) const;
};

} // namespace rkcc::alias
