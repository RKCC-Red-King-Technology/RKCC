#pragma once

#include "alias/alias_result.h"
#include "diagnostics/diagnostic_engine.h"
#include "points_to/points_to_result.h"

namespace rkcc::alias {

// Verifies consistency between AliasQueryResult / AliasReport and the backing
// PointsToAnalysisResult snapshots (status/kind coherence, proof obligations,
// and symmetry).
class AliasValidator {
public:
    explicit AliasValidator(DiagnosticEngine& diagnostics) noexcept;

    bool validateQueryResult(const InternalAliasQueryResult& result,
                             const PointsToAnalysisResult* ptaResult = nullptr);

    bool validatePairwiseReport(const AliasReport& report,
                                const PointsToAnalysisResult& ptaResult);

private:
    DiagnosticEngine& diagnostics_;

    void reportError(const std::string& code, const std::string& message);
};

} // namespace rkcc::alias
