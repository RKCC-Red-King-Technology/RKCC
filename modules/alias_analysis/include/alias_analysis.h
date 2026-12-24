#pragma once

#include <cstddef>
#include <cstdint>
#include <filesystem>
#include <iosfwd>
#include <memory>
#include <optional>
#include <string>
#include <string_view>
#include <vector>

namespace rkcc::alias {

namespace detail {
struct AnalysisResultData;
} // namespace detail

enum class AliasKind {
    NoAlias,
    MayAlias,
    MustAlias,
};

inline const char* toString(AliasKind kind) noexcept {
    switch (kind) {
        case AliasKind::NoAlias:
            return "NoAlias";
        case AliasKind::MayAlias:
            return "MayAlias";
        case AliasKind::MustAlias:
            return "MustAlias";
    }
    return "MayAlias";
}

enum class ProgramPointSelection {
    LastReachableState,
    BeforeInstruction,
    AfterInstruction,
};

inline const char* toString(ProgramPointSelection selection) noexcept {
    switch (selection) {
        case ProgramPointSelection::LastReachableState:
            return "LastReachableState";
        case ProgramPointSelection::BeforeInstruction:
            return "BeforeInstruction";
        case ProgramPointSelection::AfterInstruction:
            return "AfterInstruction";
    }
    return "LastReachableState";
}

enum class AnalysisAlgorithm {
    Sequential,
    Andersen,
    Steensgaard,
};

inline const char* toString(AnalysisAlgorithm algorithm) noexcept {
    switch (algorithm) {
        case AnalysisAlgorithm::Sequential:
            return "Sequential";
        case AnalysisAlgorithm::Andersen:
            return "Andersen";
        case AnalysisAlgorithm::Steensgaard:
            return "Steensgaard";
    }
    return "Sequential";
}

enum class AliasQueryStatus {
    Success,
    InvalidPointer,
    InvalidProgramPoint,
    UnreachableProgramPoint,
    UnsupportedQueryContext,
    InactivePointer,
    AmbiguousSymbol,
    UnknownFunction,
    AnalysisUnavailable,
};

inline const char* toString(AliasQueryStatus status) noexcept {
    switch (status) {
        case AliasQueryStatus::Success:
            return "Success";
        case AliasQueryStatus::InvalidPointer:
            return "InvalidPointer";
        case AliasQueryStatus::InvalidProgramPoint:
            return "InvalidProgramPoint";
        case AliasQueryStatus::UnreachableProgramPoint:
            return "UnreachableProgramPoint";
        case AliasQueryStatus::UnsupportedQueryContext:
            return "UnsupportedQueryContext";
        case AliasQueryStatus::InactivePointer:
            return "InactivePointer";
        case AliasQueryStatus::AmbiguousSymbol:
            return "AmbiguousSymbol";
        case AliasQueryStatus::UnknownFunction:
            return "UnknownFunction";
        case AliasQueryStatus::AnalysisUnavailable:
            return "AnalysisUnavailable";
    }
    return "AnalysisUnavailable";
}

enum class AliasDecisionReason {
    SameKnownSingleton,
    DisjointKnownSets,
    OverlappingTargetSets,
    IdenticalMultiTargetSets,
    FlowInsensitiveNoDefiniteProof,
    UninitializedPointer,
    UnknownTarget,
    ExpiredTarget,
    ReservedNullTarget,
    SummaryTarget,
    EmptyKnownSet,
    MissingOrInactivePointer,
    AmbiguousPointerName,
    InvalidQueryInput,
    UnreachablePoint,
    UnavailableAnalysis,
};

inline const char* toString(AliasDecisionReason reason) noexcept {
    switch (reason) {
        case AliasDecisionReason::SameKnownSingleton:
            return "SameKnownSingleton";
        case AliasDecisionReason::DisjointKnownSets:
            return "DisjointKnownSets";
        case AliasDecisionReason::OverlappingTargetSets:
            return "OverlappingTargetSets";
        case AliasDecisionReason::IdenticalMultiTargetSets:
            return "IdenticalMultiTargetSets";
        case AliasDecisionReason::FlowInsensitiveNoDefiniteProof:
            return "FlowInsensitiveNoDefiniteProof";
        case AliasDecisionReason::UninitializedPointer:
            return "UninitializedPointer";
        case AliasDecisionReason::UnknownTarget:
            return "UnknownTarget";
        case AliasDecisionReason::ExpiredTarget:
            return "ExpiredTarget";
        case AliasDecisionReason::ReservedNullTarget:
            return "ReservedNullTarget";
        case AliasDecisionReason::SummaryTarget:
            return "SummaryTarget";
        case AliasDecisionReason::EmptyKnownSet:
            return "EmptyKnownSet";
        case AliasDecisionReason::MissingOrInactivePointer:
            return "MissingOrInactivePointer";
        case AliasDecisionReason::AmbiguousPointerName:
            return "AmbiguousPointerName";
        case AliasDecisionReason::InvalidQueryInput:
            return "InvalidQueryInput";
        case AliasDecisionReason::UnreachablePoint:
            return "UnreachablePoint";
        case AliasDecisionReason::UnavailableAnalysis:
            return "UnavailableAnalysis";
    }
    return "UnavailableAnalysis";
}

enum class AnalysisDiagnosticSeverity {
    Error,
    Warning,
    Note,
};

struct AnalysisSourceLocation {
    std::string file;
    std::size_t line = 0;
    std::size_t column = 0;
};

struct AnalysisDiagnostic {
    std::string code;
    AnalysisDiagnosticSeverity severity = AnalysisDiagnosticSeverity::Error;
    std::string phase;
    std::string message;
    AnalysisSourceLocation location;
};

struct PublicPointerId {
    enum class Kind {
        Symbol,
        Temporary,
    };

    Kind kind = Kind::Symbol;
    std::uint32_t id = 0;

    constexpr bool isValid() const noexcept { return id != 0; }

    constexpr bool operator==(const PublicPointerId& other) const noexcept {
        return kind == other.kind && id == other.id;
    }

    constexpr bool operator!=(const PublicPointerId& other) const noexcept {
        return !(*this == other);
    }
};

struct PointsToEntry {
    std::string pointerName;
    PublicPointerId pointerId;
    std::string functionName = "main";
    std::vector<std::uint32_t> targetLocationIds;
    std::vector<std::string> targetNames;
    bool mayBeUninitialized = false;
    bool mayBeUnknown = false;
    bool mayBeNull = false;
    bool mayPointToExpired = false;
};

struct AliasQueryResult {
    AliasQueryStatus status = AliasQueryStatus::AnalysisUnavailable;
    std::optional<AliasKind> kind;
    AliasDecisionReason reason = AliasDecisionReason::UnavailableAnalysis;
    std::string explanation;
    std::string functionName;
    PublicPointerId lhs;
    PublicPointerId rhs;
    std::string lhsName;
    std::string rhsName;
    ProgramPointSelection selection = ProgramPointSelection::LastReachableState;
    std::uint32_t instructionId = 0;
    std::optional<std::size_t> programPoint;
    std::vector<AnalysisDiagnostic> diagnostics;

    bool succeeded() const noexcept {
        return status == AliasQueryStatus::Success && kind.has_value();
    }
};

struct EquivalenceClassEntry {
    std::uint32_t classId = 0;
    std::string functionName = "main";
    std::vector<std::string> pointerNames;
    std::vector<PublicPointerId> pointerIds;
    std::vector<std::uint32_t> targetLocationIds;
    std::vector<std::string> targetNames;
};

struct AnalysisStatistics {
    std::size_t pointerNodes = 0;
    std::size_t memoryObjects = 0;
    std::size_t concreteObjectNodes = 0;
    std::size_t addressOfConstraints = 0;
    std::size_t copyConstraints = 0;
    std::size_t uniqueEdges = 0;
    std::size_t unionAttempts = 0;
    std::size_t successfulUnions = 0;
    std::size_t redundantUnions = 0;
    std::size_t findOperations = 0;
    std::size_t equivalenceClassCount = 0;
    std::size_t maxClassSize = 0;
    std::size_t discoveredFacts = 0;
    std::size_t worklistPops = 0;
    std::size_t successfulPropagations = 0;
    std::size_t duplicatePropagations = 0;
};

struct AnalysisOptions {
    AnalysisAlgorithm algorithm = AnalysisAlgorithm::Sequential;
    std::string virtualFileName = "<string>";
    bool includeProgramPointSnapshots = false;
    bool includeExplanations = false;
    bool includeCfgReport = false;
    bool includeConstraintsReport = false;
};

// Immutable, value-safe handle owning the completed Tier-1 analysis artifacts
// independently of the Analyzer instance or caller source strings.
class AnalysisResult {
public:
    AnalysisResult();
    explicit AnalysisResult(std::shared_ptr<const detail::AnalysisResultData> data);

    bool ok() const noexcept;
    bool success() const noexcept { return ok(); }
    AnalysisAlgorithm algorithm() const noexcept;
    const AnalysisStatistics& statistics() const noexcept;

    const std::vector<AnalysisDiagnostic>& diagnostics() const noexcept;
    std::string formatDiagnostics() const;

    const std::vector<std::string>& tacLines() const noexcept;
    std::string formatTAC() const;
    void printTAC(std::ostream& os) const;

    std::vector<PointsToEntry> pointsToSets(std::string_view functionName = "main") const;
    std::vector<PointsToEntry> pointsToSetsAt(std::uint32_t instructionId,
                                              ProgramPointSelection selection,
                                              std::string_view functionName = "main") const;

    std::vector<EquivalenceClassEntry> equivalenceClasses(
        std::string_view functionName = "main") const;

    AliasQueryResult queryAlias(std::string_view lhs,
                                std::string_view rhs,
                                std::string_view functionName = "main") const;

    AliasQueryResult queryAlias(std::string_view lhs,
                                std::string_view rhs,
                                ProgramPointSelection selection,
                                std::uint32_t instructionId,
                                std::string_view functionName = "main") const;

    AliasQueryResult queryAlias(PublicPointerId lhs,
                                PublicPointerId rhs,
                                ProgramPointSelection selection =
                                    ProgramPointSelection::LastReachableState,
                                std::uint32_t instructionId = 0,
                                std::string_view functionName = "main") const;

    std::optional<PublicPointerId> findPointerId(
        std::string_view name,
        ProgramPointSelection selection = ProgramPointSelection::LastReachableState,
        std::uint32_t instructionId = 0,
        std::string_view functionName = "main") const;

    std::optional<std::uint32_t> instructionIdAtProgramPoint(
        std::size_t programPoint,
        std::string_view functionName = "main") const;

    std::vector<AliasQueryResult> pairwiseAliases(
        std::string_view functionName = "main",
        ProgramPointSelection selection = ProgramPointSelection::LastReachableState,
        std::uint32_t instructionId = 0) const;

    std::string formatPointsToReport() const;
    void printPointsToReport(std::ostream& os) const;

    std::string formatAliasReport() const;
    void printAliasReport(std::ostream& os) const;

    std::string formatCfgReport() const;
    std::string formatConstraintsReport() const;
    void printConstraintsReport(std::ostream& os) const;

private:
    std::shared_ptr<const detail::AnalysisResultData> data_;
};

// Public facade executing the full source -> TAC -> CFG -> PointsTo -> Alias
// pipeline over the supported Tier-1 C/C++ subset.
class Analyzer {
public:
    AnalysisResult analyzeSource(std::string_view sourceCode,
                                 const AnalysisOptions& options = {}) const;

    AnalysisResult analyzeFile(const std::filesystem::path& filePath,
                               const AnalysisOptions& options = {}) const;
};

} // namespace rkcc::alias
