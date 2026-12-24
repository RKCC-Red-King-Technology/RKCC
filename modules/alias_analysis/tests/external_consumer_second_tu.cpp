#include "alias_analysis.h"

#include <string>

// Second translation unit including ONLY public alias_analysis.h to verify
// zero ODR violations or multiple-definition linker errors.
rkcc::alias::AliasKind runSecondaryTuAnalysis(const std::string& source) {
    rkcc::alias::Analyzer analyzer;
    const rkcc::alias::AnalysisResult res = analyzer.analyzeSource(source);
    if (!res.ok()) {
        return rkcc::alias::AliasKind::MayAlias;
    }
    const auto qr = res.queryAlias("p", "q");
    return qr.succeeded() ? *qr.kind : rkcc::alias::AliasKind::MayAlias;
}
