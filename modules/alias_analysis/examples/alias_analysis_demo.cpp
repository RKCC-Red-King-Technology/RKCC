#include "alias_analysis.h"

#include <iostream>
#include <string>

namespace {

void printAlgorithmOutput(const std::string& label, const rkcc::alias::AnalysisResult& result) {
    std::cout << "=== [" << label << " (" << rkcc::alias::toString(result.algorithm())
              << ")] ===\n";

    std::cout << "\n-- Three-Address Code --\n";
    result.printTAC(std::cout);

    if (result.algorithm() == rkcc::alias::AnalysisAlgorithm::Andersen) {
        std::cout << "\n-- Constraints & Graph --\n";
        result.printConstraintsReport(std::cout);
    }

    std::cout << "\n-- Points-to Sets --\n";
    for (const rkcc::alias::PointsToEntry& entry : result.pointsToSets()) {
        std::cout << "  " << entry.pointerName << " -> {";
        for (std::size_t i = 0; i < entry.targetNames.size(); ++i) {
            if (i > 0) {
                std::cout << ", ";
            }
            std::cout << "L" << entry.targetLocationIds[i] << ": " << entry.targetNames[i];
        }
        std::cout << "}";
        if (entry.mayBeUninitialized) {
            std::cout << " [uninitialized]";
        }
        if (entry.mayPointToExpired) {
            std::cout << " [expired]";
        }
        std::cout << '\n';
    }

    std::cout << "\n-- Alias Report --\n";
    result.printAliasReport(std::cout);

    const auto& s = result.statistics();
    std::cout << "\n-- Statistics --\n"
              << "  pointerNodes=" << s.pointerNodes << ", memoryObjects=" << s.memoryObjects
              << ", addressOf=" << s.addressOfConstraints << ", copy=" << s.copyConstraints
              << ", uniqueEdges=" << s.uniqueEdges << ", facts=" << s.discoveredFacts
              << ", worklistPops=" << s.worklistPops
              << ", propagations=" << s.successfulPropagations << "\n\n";
}

} // namespace

int main(int argc, char** argv) {
    rkcc::alias::Analyzer analyzer;
    bool compareMode = false;
    bool useAndersen = false;
    std::string inputPath;

    for (int i = 1; i < argc; ++i) {
        const std::string arg = argv[i];
        if (arg == "--compare") {
            compareMode = true;
        } else if (arg == "--andersen") {
            useAndersen = true;
        } else if (inputPath.empty()) {
            inputPath = arg;
        }
    }

    const std::string comparisonSource = R"(
int main() {
    int a = 10;
    int b = 20;

    int *p = &a;
    int *q = p;

    p = &b;

    return 0;
}
)";

    const std::string defaultSource = R"(
int main() {
    int a = 10;
    int b = 20;

    int *p = &a;
    int *q = p;
    int *r = &b;

    *p = 50;

    int c = *q + *r;

    return 0;
}
)";

    auto runWithOptions = [&](rkcc::alias::AnalysisAlgorithm algo) {
        rkcc::alias::AnalysisOptions opts;
        opts.algorithm = algo;
        opts.includeExplanations = true;
        opts.includeConstraintsReport = (algo == rkcc::alias::AnalysisAlgorithm::Andersen);
        if (!inputPath.empty()) {
            return analyzer.analyzeFile(inputPath, opts);
        }
        opts.virtualFileName = compareMode ? "comparison.cpp" : "sample.cpp";
        return analyzer.analyzeSource(compareMode ? comparisonSource : defaultSource, opts);
    };

    if (compareMode) {
        const auto seqRes = runWithOptions(rkcc::alias::AnalysisAlgorithm::Sequential);
        const auto andRes = runWithOptions(rkcc::alias::AnalysisAlgorithm::Andersen);
        if (!seqRes.ok() || !andRes.ok()) {
            std::cerr << "Analysis failed:\n"
                      << (!seqRes.ok() ? seqRes.formatDiagnostics() : andRes.formatDiagnostics())
                      << '\n';
            return 1;
        }
        printAlgorithmOutput("Sequential", seqRes);
        printAlgorithmOutput("Andersen", andRes);
        return 0;
    }

    const auto algo = useAndersen ? rkcc::alias::AnalysisAlgorithm::Andersen
                                  : rkcc::alias::AnalysisAlgorithm::Sequential;
    const auto res = runWithOptions(algo);
    if (!res.ok()) {
        std::cerr << "Analysis failed:\n" << res.formatDiagnostics() << '\n';
        return 1;
    }

    if (!useAndersen) {
        // Keep exact concise Phase 9 format for default mode
        std::cout << "=== Three-Address Code ===\n";
        res.printTAC(std::cout);

        std::cout << "\n=== Points-to Sets ===\n";
        for (const rkcc::alias::PointsToEntry& entry : res.pointsToSets()) {
            std::cout << "  " << entry.pointerName << " -> {";
            for (std::size_t i = 0; i < entry.targetNames.size(); ++i) {
                if (i > 0) {
                    std::cout << ", ";
                }
                std::cout << "L" << entry.targetLocationIds[i] << ": " << entry.targetNames[i];
            }
            std::cout << "}\n";
        }

        std::cout << "\n=== Alias Report ===\n";
        res.printAliasReport(std::cout);
    } else {
        printAlgorithmOutput("Andersen", res);
    }

    return 0;
}
