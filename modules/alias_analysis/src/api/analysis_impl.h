#pragma once

#include "alias_analysis.h"
#include "alias/alias_engine.h"
#include "andersen/andersen_result.h"
#include "cfg/cfg_result.h"
#include "diagnostics/diagnostic_engine.h"
#include "ir/ir_generator.h"
#include "points_to/points_to_result.h"
#include "steensgaard/steensgaard_result.h"
#include "tac/tac_result.h"

#include <string>
#include <vector>

namespace rkcc::alias::detail {

// Immutable value-owned container backing rkcc::alias::AnalysisResult.
struct AnalysisResultData {
    bool ok = false;
    AnalysisOptions options;
    AnalysisStatistics statistics;
    std::vector<AnalysisDiagnostic> publicDiagnostics;
    std::string formattedDiagnostics;
    std::vector<std::string> tacLines;
    std::string formattedTac;
    IRGenerationResult irResult;
    TACFormattingResult tacResult;
    CFGBuildResult cfgResult;
    PointsToAnalysisResult pointsToResult;
    AndersenAnalysisResult andersenResult;
    SteensgaardAnalysisResult steensgaardResult;
};

inline AnalysisDiagnosticSeverity toPublicSeverity(DiagnosticSeverity severity) noexcept {
    switch (severity) {
        case DiagnosticSeverity::Error:
            return AnalysisDiagnosticSeverity::Error;
        case DiagnosticSeverity::Warning:
            return AnalysisDiagnosticSeverity::Warning;
        case DiagnosticSeverity::Note:
            return AnalysisDiagnosticSeverity::Note;
    }
    return AnalysisDiagnosticSeverity::Error;
}

inline AnalysisDiagnostic toPublicDiagnostic(const Diagnostic& diag) {
    AnalysisDiagnostic pub;
    pub.code = diag.code;
    pub.severity = toPublicSeverity(diag.severity);
    pub.phase = toString(diag.phase);
    pub.message = diag.message;
    pub.location.file = diag.range.begin.file;
    pub.location.line = diag.range.begin.line;
    pub.location.column = diag.range.begin.column;
    return pub;
}

inline PublicPointerId toPublicPointerId(PointerId ptr) noexcept {
    PublicPointerId pub;
    pub.kind = ptr.isTemporary() ? PublicPointerId::Kind::Temporary
                                 : PublicPointerId::Kind::Symbol;
    pub.id = ptr.rawId;
    return pub;
}

inline PointerId toInternalPointerId(PublicPointerId ptr) noexcept {
    return ptr.kind == PublicPointerId::Kind::Temporary
               ? PointerId::fromTemporary(ptr.id)
               : PointerId::fromSymbol(ptr.id);
}

inline AliasQueryResult toPublicAliasQueryResult(const InternalAliasQueryResult& internal) {
    AliasQueryResult pub;
    pub.status = internal.status;
    pub.kind = internal.kind;
    pub.reason = internal.reason;
    pub.explanation = internal.explanation;
    pub.functionName = internal.functionName;
    pub.lhs = toPublicPointerId(internal.lhs);
    pub.rhs = toPublicPointerId(internal.rhs);
    pub.lhsName = internal.lhsLabel;
    pub.rhsName = internal.rhsLabel;
    pub.selection = internal.selection;
    pub.instructionId = internal.instructionId;
    pub.programPoint = internal.programPoint;
    pub.diagnostics.reserve(internal.diagnostics.size());
    for (const Diagnostic& d : internal.diagnostics) {
        pub.diagnostics.push_back(toPublicDiagnostic(d));
    }
    return pub;
}

} // namespace rkcc::alias::detail
