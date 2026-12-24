#include "alias_analysis.h"
#include "tests/end_to_end/expected_results.h"

#include <algorithm>
#include <filesystem>
#include <iostream>
#include <map>
#include <set>
#include <string>
#include <vector>

#ifndef RKCC_E2E_CASES_DIR
#define RKCC_E2E_CASES_DIR "tests/end_to_end/cases"
#endif

namespace {

using namespace rkcc::alias;
using namespace rkcc::alias::e2e;

int gTotalAssertions = 0;
int gFailedAssertions = 0;

void checkImpl(bool cond, const std::string& context, const char* expr, int line) {
    ++gTotalAssertions;
    if (!cond) {
        std::cerr << "FAIL [" << context << "] line " << line << ": " << expr << '\n';
        ++gFailedAssertions;
    }
}

#define CHECK_CTX(ctx, cond) checkImpl((cond), (ctx), #cond, __LINE__)

const PointsToEntry* findEntry(const std::vector<PointsToEntry>& entries,
                               const std::string& ptrName) {
    for (const auto& entry : entries) {
        if (entry.pointerName == ptrName) {
            return &entry;
        }
    }
    return nullptr;
}

const PointsToEntry* findEntry(std::vector<PointsToEntry>&&, const std::string&) = delete;

std::vector<std::string> sortedCopy(std::vector<std::string> v) {
    std::sort(v.begin(), v.end());
    return v;
}

void verifyAlgorithmExpectation(const std::string& ctx,
                                AnalysisAlgorithm algo,
                                const AnalysisResult& result,
                                const AlgorithmExpectation& exp) {
    CHECK_CTX(ctx, result.ok());
    CHECK_CTX(ctx, result.algorithm() == algo);
    const auto entries = result.pointsToSets("main");

    // Verify expected pointer points-to sets & metadata
    for (const auto& pExp : exp.pointers) {
        const PointsToEntry* entry = findEntry(entries, pExp.pointerName);
        CHECK_CTX(ctx + ":" + pExp.pointerName, entry != nullptr);
        if (entry == nullptr) {
            continue;
        }
        CHECK_CTX(ctx + ":" + pExp.pointerName, entry->pointerId.isValid());
        CHECK_CTX(ctx + ":" + pExp.pointerName,
                  sortedCopy(entry->targetNames) == sortedCopy(pExp.targetNames));
        CHECK_CTX(ctx + ":" + pExp.pointerName,
                  entry->targetLocationIds.size() == entry->targetNames.size());
        CHECK_CTX(ctx + ":" + pExp.pointerName,
                  entry->mayBeUninitialized == pExp.expectUninitialized);
        CHECK_CTX(ctx + ":" + pExp.pointerName,
                  entry->mayPointToExpired == pExp.expectExpired);

        // No duplicate targetLocationIds
        std::set<std::uint32_t> uniqueLocs(entry->targetLocationIds.begin(),
                                           entry->targetLocationIds.end());
        CHECK_CTX(ctx + ":" + pExp.pointerName,
                  uniqueLocs.size() == entry->targetLocationIds.size());
    }

    // Verify expected alias queries in both directions (symmetry)
    for (const auto& aExp : exp.aliases) {
        const AliasQueryResult fwd = result.queryAlias(aExp.lhs, aExp.rhs, "main");
        const AliasQueryResult rev = result.queryAlias(aExp.rhs, aExp.lhs, "main");
        const std::string pCtx = ctx + ":alias(" + aExp.lhs + "," + aExp.rhs + ")";
        CHECK_CTX(pCtx, fwd.succeeded());
        CHECK_CTX(pCtx, rev.succeeded());
        if (fwd.succeeded() && rev.succeeded()) {
            CHECK_CTX(pCtx, *fwd.kind == aExp.expectedKind);
            CHECK_CTX(pCtx, *rev.kind == *fwd.kind);
            if (aExp.checkReason) {
                CHECK_CTX(pCtx, fwd.reason == aExp.expectedReason);
                CHECK_CTX(pCtx, rev.reason == aExp.expectedReason);
            }
        }
    }

    // Verify Steensgaard equivalence classes when expected
    if (algo == AnalysisAlgorithm::Steensgaard && !exp.equivClasses.empty()) {
        const auto classes = result.equivalenceClasses("main");
        CHECK_CTX(ctx + ":equivCount", classes.size() == exp.equivClasses.size());
        for (const auto& expCls : exp.equivClasses) {
            bool matched = false;
            const auto expPtrs = sortedCopy(expCls.pointerNames);
            const auto expTargets = sortedCopy(expCls.targetNames);
            for (const auto& actualCls : classes) {
                if (sortedCopy(actualCls.pointerNames) == expPtrs &&
                    sortedCopy(actualCls.targetNames) == expTargets) {
                    matched = true;
                    break;
                }
            }
            CHECK_CTX(ctx + ":equivClassMatch", matched);
        }
    } else if (algo != AnalysisAlgorithm::Steensgaard) {
        CHECK_CTX(ctx + ":nonSteensEquivEmpty", result.equivalenceClasses("main").empty());
    }
}

void verifyCaseSpecialChecks(const PrimaryCaseSpec& spec,
                             const AnalysisResult& seqRes,
                             const AnalysisResult& andRes,
                             const AnalysisResult& stRes) {
    const std::string ctx = spec.testId;

    if (spec.testId == "CASE-01") {
        // No unexpected diagnostics & valid abstract object ID
        CHECK_CTX(ctx, seqRes.diagnostics().empty());
        CHECK_CTX(ctx, andRes.diagnostics().empty());
        CHECK_CTX(ctx, stRes.diagnostics().empty());
        const auto entries = seqRes.pointsToSets("main");
        CHECK_CTX(ctx, entries.size() == 1 && entries[0].targetLocationIds[0] != 0);
        // Pointer slot id vs target location id distinct check: findPointerId exists
        CHECK_CTX(ctx, seqRes.findPointerId("p").has_value());
        CHECK_CTX(ctx, seqRes.queryAlias("p", "p").succeeded());
        CHECK_CTX(ctx, *seqRes.queryAlias("p", "p").kind == AliasKind::MustAlias);
    } else if (spec.testId == "CASE-03") {
        // Verify concrete object IDs for a and b are distinct
        const auto entries = seqRes.pointsToSets("main");
        const auto* ep = findEntry(entries, "p");
        const auto* eq = findEntry(entries, "q");
        if (ep != nullptr && eq != nullptr && !ep->targetLocationIds.empty() &&
            !eq->targetLocationIds.empty()) {
            CHECK_CTX(ctx, ep->targetLocationIds[0] != eq->targetLocationIds[0]);
        }
    } else if (spec.testId == "CASE-06") {
        // Verify Sequential Before/After queries at p = &b and rejection on Andersen/Steensgaard
        std::optional<std::size_t> reassignPp;
        const auto& tac = seqRes.tacLines();
        for (std::size_t i = 0; i < tac.size(); ++i) {
            if (tac[i] == "p = &b") {
                reassignPp = i;
                break;
            }
        }
        CHECK_CTX(ctx, reassignPp.has_value());
        if (reassignPp.has_value()) {
            const auto instId = seqRes.instructionIdAtProgramPoint(*reassignPp);
            CHECK_CTX(ctx, instId.has_value());
            if (instId.has_value()) {
                const auto before = seqRes.queryAlias(
                    "p", "q", ProgramPointSelection::BeforeInstruction, *instId);
                const auto after = seqRes.queryAlias(
                    "p", "q", ProgramPointSelection::AfterInstruction, *instId);
                CHECK_CTX(ctx, before.succeeded() && *before.kind == AliasKind::MustAlias);
                CHECK_CTX(ctx, after.succeeded() && *after.kind == AliasKind::NoAlias);

                const auto andPp = andRes.queryAlias(
                    "p", "q", ProgramPointSelection::BeforeInstruction, *instId);
                const auto stPp = stRes.queryAlias(
                    "p", "q", ProgramPointSelection::AfterInstruction, *instId);
                CHECK_CTX(ctx, !andPp.succeeded() &&
                                   andPp.status == AliasQueryStatus::UnsupportedQueryContext);
                CHECK_CTX(ctx, !stPp.succeeded() &&
                                   stPp.status == AliasQueryStatus::UnsupportedQueryContext);
            }
        }
    } else if (spec.testId == "CASE-07") {
        CHECK_CTX(ctx, seqRes.pairwiseAliases("main").size() == 6);
        CHECK_CTX(ctx, andRes.pairwiseAliases("main").size() == 6);
        CHECK_CTX(ctx, stRes.pairwiseAliases("main").size() == 6);
    } else if (spec.testId == "CASE-09") {
        // Flow-insensitive overlay marks q uninitialized & emits conservative warning/reason
        for (const AnalysisResult* res : {&seqRes, &andRes, &stRes}) {
            const auto pq = res->queryAlias("p", "q", "main");
            CHECK_CTX(ctx, pq.succeeded() && *pq.kind == AliasKind::MayAlias);
            CHECK_CTX(ctx, !pq.diagnostics.empty());
        }
    } else if (spec.testId == "CASE-10") {
        // Outer 'a' and inner 'a' must have distinct concrete MemoryLocationIds.
        // At LastReachableState, Sequential only keeps active 'p', while Andersen and
        // Steensgaard retain both 'p' and 'q' function-wide with distinct targetLocationIds.
        const auto andEntries = andRes.pointsToSets("main");
        const auto stEntries = stRes.pointsToSets("main");
        const auto* andP = findEntry(andEntries, "p");
        const auto* andQ = findEntry(andEntries, "q");
        const auto* stP = findEntry(stEntries, "p");
        const auto* stQ = findEntry(stEntries, "q");
        CHECK_CTX(ctx, andP != nullptr && andQ != nullptr);
        CHECK_CTX(ctx, stP != nullptr && stQ != nullptr);
        if (andP && andQ && !andP->targetLocationIds.empty() && !andQ->targetLocationIds.empty()) {
            CHECK_CTX(ctx, andP->targetLocationIds[0] != andQ->targetLocationIds[0]);
        }
        if (stP && stQ && !stP->targetLocationIds.empty() && !stQ->targetLocationIds.empty()) {
            CHECK_CTX(ctx, stP->targetLocationIds[0] != stQ->targetLocationIds[0]);
        }
        // Inactive pointer q at LastReachableState
        for (const AnalysisResult* res : {&seqRes, &andRes, &stRes}) {
            const auto pq = res->queryAlias("p", "q", "main");
            CHECK_CTX(ctx, !pq.succeeded());
            CHECK_CTX(ctx, pq.status == AliasQueryStatus::InactivePointer);
        }
        // Verify Sequential program-point snapshot inside inner scope where q is active
        std::optional<std::size_t> qAssignPp;
        const auto& tac = seqRes.tacLines();
        for (std::size_t i = 0; i < tac.size(); ++i) {
            if (tac[i].find("q = &") != std::string::npos) {
                qAssignPp = i;
                break;
            }
        }
        CHECK_CTX(ctx, qAssignPp.has_value());
        if (qAssignPp.has_value()) {
            const auto instId = seqRes.instructionIdAtProgramPoint(*qAssignPp);
            CHECK_CTX(ctx, instId.has_value());
            if (instId.has_value()) {
                const auto innerEntries =
                    seqRes.pointsToSetsAt(*instId, ProgramPointSelection::AfterInstruction);
                const auto* innerP = findEntry(innerEntries, "p");
                const auto* innerQ = findEntry(innerEntries, "q");
                CHECK_CTX(ctx, innerP != nullptr && innerQ != nullptr);
                if (innerP && innerQ && !innerP->targetLocationIds.empty() &&
                    !innerQ->targetLocationIds.empty()) {
                    CHECK_CTX(ctx, innerP->targetLocationIds[0] != innerQ->targetLocationIds[0]);
                }
                const auto inside = seqRes.queryAlias(
                    "p", "q", ProgramPointSelection::AfterInstruction, *instId);
                CHECK_CTX(ctx, inside.succeeded() && *inside.kind == AliasKind::NoAlias);
                // Advanced algorithms still reject point queries on inner scope
                const auto andInside = andRes.queryAlias(
                    "p", "q", ProgramPointSelection::AfterInstruction, *instId);
                CHECK_CTX(ctx, andInside.status == AliasQueryStatus::UnsupportedQueryContext);
            }
        }
    } else if (spec.testId == "CASE-11") {
        // Distinct target location IDs (a vs b) remain preserved even when unified in Steensgaard
        const auto stEntries = stRes.pointsToSets("main");
        const auto* stP = findEntry(stEntries, "p");
        CHECK_CTX(ctx, stP != nullptr && stP->targetLocationIds.size() == 2 &&
                           stP->targetLocationIds[0] != stP->targetLocationIds[1]);
        CHECK_CTX(ctx, seqRes.queryAlias("p", "q").kind == AliasKind::MayAlias);
        CHECK_CTX(ctx, andRes.queryAlias("p", "q").kind == AliasKind::MayAlias);
        CHECK_CTX(ctx, stRes.queryAlias("p", "q").kind == AliasKind::MayAlias);
    } else if (spec.testId == "CASE-12") {
        // Post-return instruction p = &b must yield UnreachableProgramPoint in Sequential mode
        std::optional<std::size_t> unreachablePp;
        const auto& tac = seqRes.tacLines();
        for (std::size_t i = 0; i < tac.size(); ++i) {
            if (tac[i] == "p = &b") {
                unreachablePp = i;
                break;
            }
        }
        CHECK_CTX(ctx, unreachablePp.has_value());
        if (unreachablePp.has_value()) {
            const auto instId = seqRes.instructionIdAtProgramPoint(*unreachablePp);
            CHECK_CTX(ctx, instId.has_value());
            if (instId.has_value()) {
                const auto unreachQuery = seqRes.queryAlias(
                    "p", "p", ProgramPointSelection::AfterInstruction, *instId);
                CHECK_CTX(ctx, !unreachQuery.succeeded() &&
                                   unreachQuery.status == AliasQueryStatus::UnreachableProgramPoint);
            }
        }
    }
}

void verifyCrossAlgorithmProperties(const PrimaryCaseSpec& spec,
                                      const AnalysisResult& seqRes,
                                      const AnalysisResult& andRes,
                                      const AnalysisResult& stRes) {
    const std::string ctx = spec.testId + ":XAlgo";

    // 1. Identical deterministic TAC across all 3 algorithms
    CHECK_CTX(ctx, seqRes.tacLines() == andRes.tacLines());
    CHECK_CTX(ctx, andRes.tacLines() == stRes.tacLines());
    CHECK_CTX(ctx, seqRes.formatTAC() == stRes.formatTAC());

    // 2. Consistent targetLocationIds for shared object names & Andersen(p) <= Steensgaard(p)
    const auto seqEntries = seqRes.pointsToSets("main");
    const auto andEntries = andRes.pointsToSets("main");
    const auto stEntries = stRes.pointsToSets("main");
    CHECK_CTX(ctx, andEntries.size() == stEntries.size());

    for (const auto& ae : andEntries) {
        const auto* se = findEntry(stEntries, ae.pointerName);
        // Note: lookup by pointerId when shadowed names differ, or unique pointerId match
        const PointsToEntry* seById = nullptr;
        for (const auto& candidate : stEntries) {
            if (candidate.pointerId == ae.pointerId) {
                seById = &candidate;
                break;
            }
        }
        if (seById == nullptr) {
            seById = se;
        }
        CHECK_CTX(ctx, seById != nullptr);
        if (seById != nullptr) {
            std::set<std::uint32_t> stLocs(seById->targetLocationIds.begin(),
                                           seById->targetLocationIds.end());
            for (const std::uint32_t locId : ae.targetLocationIds) {
                CHECK_CTX(ctx + ":and<=st:" + ae.pointerName, stLocs.count(locId) == 1);
            }
        }
    }

    // Active concrete Sequential target containment inside Andersen & Steensgaard
    for (const auto& qe : seqEntries) {
        if (!qe.mayBeUninitialized && !qe.mayBeUnknown && !qe.targetLocationIds.empty()) {
            const PointsToEntry* andMatch = nullptr;
            const PointsToEntry* stMatch = nullptr;
            for (const auto& candidate : andEntries) {
                if (candidate.pointerId == qe.pointerId) {
                    andMatch = &candidate;
                    break;
                }
            }
            for (const auto& candidate : stEntries) {
                if (candidate.pointerId == qe.pointerId) {
                    stMatch = &candidate;
                    break;
                }
            }
            CHECK_CTX(ctx, andMatch != nullptr && stMatch != nullptr);
            if (andMatch != nullptr && stMatch != nullptr) {
                std::set<std::uint32_t> andLocs(andMatch->targetLocationIds.begin(),
                                                andMatch->targetLocationIds.end());
                std::set<std::uint32_t> stLocs(stMatch->targetLocationIds.begin(),
                                               stMatch->targetLocationIds.end());
                for (const std::uint32_t locId : qe.targetLocationIds) {
                    CHECK_CTX(ctx + ":seq<=and:" + qe.pointerName, andLocs.count(locId) == 1);
                    CHECK_CTX(ctx + ":seq<=st:" + qe.pointerName, stLocs.count(locId) == 1);
                }
            }
        }
    }
}

void verifyInvalidCase(const PrimaryCaseSpec& spec,
                       AnalysisAlgorithm algo,
                       const AnalysisResult& res) {
    const std::string ctx = spec.testId + ":" + toString(algo);
    CHECK_CTX(ctx, !res.ok());
    CHECK_CTX(ctx, !res.success());
    CHECK_CTX(ctx, res.algorithm() == algo);
    CHECK_CTX(ctx, res.tacLines().empty());
    CHECK_CTX(ctx, res.pointsToSets().empty());
    CHECK_CTX(ctx, res.equivalenceClasses().empty());
    CHECK_CTX(ctx, !res.diagnostics().empty());
    if (!spec.expectedErrorPrefix.empty() && !res.diagnostics().empty()) {
        CHECK_CTX(ctx,
                  res.diagnostics().front().code.rfind(spec.expectedErrorPrefix, 0) == 0);
    }
    const auto q = res.queryAlias("p", "q");
    CHECK_CTX(ctx, !q.succeeded());
    CHECK_CTX(ctx, q.status == AliasQueryStatus::AnalysisUnavailable);
}

void verifyDeterminism(const std::filesystem::path& fixture,
                       AnalysisAlgorithm algo,
                       const AnalysisResult& first) {
    Analyzer analyzer;
    AnalysisOptions opts;
    opts.algorithm = algo;
    opts.includeExplanations = true;
    opts.includeConstraintsReport = true;
    opts.includeProgramPointSnapshots = (algo == AnalysisAlgorithm::Sequential);
    const AnalysisResult second = analyzer.analyzeFile(fixture, opts);
    const std::string ctx = fixture.filename().string() + ":" + toString(algo) + ":det";
    CHECK_CTX(ctx, first.ok() == second.ok());
    CHECK_CTX(ctx, first.formatTAC() == second.formatTAC());
    CHECK_CTX(ctx, first.formatPointsToReport() == second.formatPointsToReport());
    CHECK_CTX(ctx, first.formatAliasReport() == second.formatAliasReport());
    CHECK_CTX(ctx, first.formatConstraintsReport() == second.formatConstraintsReport());
}

} // namespace

int main() {
    const std::filesystem::path casesDir(RKCC_E2E_CASES_DIR);
    const std::vector<PrimaryCaseSpec> specs = buildPrimaryCaseSpecs();

    Analyzer analyzer;
    int primaryCasesExecuted = 0;
    int primaryExecutions = 0;
    int passedExecutions = 0;
    int failedExecutions = 0;

    for (const PrimaryCaseSpec& spec : specs) {
        const std::filesystem::path fixturePath = casesDir / spec.filename;
        CHECK_CTX(spec.testId, std::filesystem::exists(fixturePath));
        ++primaryCasesExecuted;

        auto runAlgo = [&](AnalysisAlgorithm algo) -> AnalysisResult {
            AnalysisOptions opts;
            opts.algorithm = algo;
            opts.includeExplanations = true;
            opts.includeConstraintsReport = true;
            opts.includeProgramPointSnapshots = (algo == AnalysisAlgorithm::Sequential);
            return analyzer.analyzeFile(fixturePath, opts);
        };

        const int beforeSeq = gFailedAssertions;
        const AnalysisResult seqRes = runAlgo(AnalysisAlgorithm::Sequential);
        ++primaryExecutions;
        if (spec.shouldSucceed) {
            if (!spec.expectedExactTacLines.empty()) {
                CHECK_CTX(spec.testId + ":TAC", seqRes.tacLines() == spec.expectedExactTacLines);
            }
            const std::string tacText = seqRes.formatTAC();
            for (const auto& sub : spec.expectedTacSubstrings) {
                CHECK_CTX(spec.testId + ":TACsub:" + sub, tacText.find(sub) != std::string::npos);
            }
            verifyAlgorithmExpectation(spec.testId + ":Sequential",
                                       AnalysisAlgorithm::Sequential,
                                       seqRes,
                                       spec.sequential);
        } else {
            verifyInvalidCase(spec, AnalysisAlgorithm::Sequential, seqRes);
        }
        verifyDeterminism(fixturePath, AnalysisAlgorithm::Sequential, seqRes);
        if (gFailedAssertions == beforeSeq) {
            ++passedExecutions;
        } else {
            ++failedExecutions;
        }

        const int beforeAnd = gFailedAssertions;
        const AnalysisResult andRes = runAlgo(AnalysisAlgorithm::Andersen);
        ++primaryExecutions;
        if (spec.shouldSucceed) {
            verifyAlgorithmExpectation(spec.testId + ":Andersen",
                                       AnalysisAlgorithm::Andersen,
                                       andRes,
                                       spec.andersen);
            CHECK_CTX(spec.testId + ":AndersenReport",
                      !andRes.formatConstraintsReport().empty());
        } else {
            verifyInvalidCase(spec, AnalysisAlgorithm::Andersen, andRes);
        }
        verifyDeterminism(fixturePath, AnalysisAlgorithm::Andersen, andRes);
        if (gFailedAssertions == beforeAnd) {
            ++passedExecutions;
        } else {
            ++failedExecutions;
        }

        const int beforeSt = gFailedAssertions;
        const AnalysisResult stRes = runAlgo(AnalysisAlgorithm::Steensgaard);
        ++primaryExecutions;
        if (spec.shouldSucceed) {
            verifyAlgorithmExpectation(spec.testId + ":Steensgaard",
                                       AnalysisAlgorithm::Steensgaard,
                                       stRes,
                                       spec.steensgaard);
            CHECK_CTX(spec.testId + ":SteensgaardReport",
                      !stRes.formatConstraintsReport().empty());
        } else {
            verifyInvalidCase(spec, AnalysisAlgorithm::Steensgaard, stRes);
        }
        verifyDeterminism(fixturePath, AnalysisAlgorithm::Steensgaard, stRes);
        if (gFailedAssertions == beforeSt) {
            ++passedExecutions;
        } else {
            ++failedExecutions;
        }

        if (spec.shouldSucceed) {
            verifyCaseSpecialChecks(spec, seqRes, andRes, stRes);
            verifyCrossAlgorithmProperties(spec, seqRes, andRes, stRes);
        }
    }

    std::cout << "cross_algorithm_test summary: primary_cases=" << primaryCasesExecuted
              << ", primary_executions=" << primaryExecutions
              << ", passed_executions=" << passedExecutions
              << ", failed_executions=" << failedExecutions
              << ", total_assertions=" << gTotalAssertions
              << ", failed_assertions=" << gFailedAssertions << '\n';

    if (gFailedAssertions != 0 || primaryCasesExecuted != 15 || primaryExecutions != 45) {
        std::cerr << "cross_algorithm_test FAILED\n";
        return 1;
    }
    std::cout << "cross_algorithm_test PASSED (15 primary cases / 45 algorithm executions)\n";
    return 0;
}
