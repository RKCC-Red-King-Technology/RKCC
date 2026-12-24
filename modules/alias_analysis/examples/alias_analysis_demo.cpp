#include "alias_analysis.h"

#include <iostream>
#include <string>

namespace {

void printAlgorithmOutput(const std::string& label, const rkcc::alias::AnalysisResult& result) {
    std::cout << "=== [" << label << " (" << rkcc::alias::toString(result.algorithm())
              << ")] ===\n";

    std::cout << "\n-- Three-Address Code --\n";
    result.printTAC(std::cout);

    if (result.algorithm() != rkcc::alias::AnalysisAlgorithm::Sequential) {
        std::cout << "\n-- Constraints / Classes --\n";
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
              << ", concreteObjects=" << s.concreteObjectNodes
              << ", addressOf=" << s.addressOfConstraints << ", copy=" << s.copyConstraints;
    if (result.algorithm() == rkcc::alias::AnalysisAlgorithm::Andersen) {
        std::cout << ", uniqueEdges=" << s.uniqueEdges << ", facts=" << s.discoveredFacts
                  << ", worklistPops=" << s.worklistPops
                  << ", propagations=" << s.successfulPropagations;
    } else if (result.algorithm() == rkcc::alias::AnalysisAlgorithm::Steensgaard) {
        std::cout << ", unionAttempts=" << s.unionAttempts
                  << ", successfulUnions=" << s.successfulUnions
                  << ", redundantUnions=" << s.redundantUnions
                  << ", findOps=" << s.findOperations
                  << ", equivClasses=" << s.equivalenceClassCount
                  << ", maxClassSize=" << s.maxClassSize << ", facts=" << s.discoveredFacts;
    }
    std::cout << "\n\n";
}

} // namespace

int main(int argc, char** argv) {
    rkcc::alias::Analyzer analyzer;
    bool compareMode = false;
    bool compareAllMode = false;
    bool useAndersen = false;
    bool useSteensgaard = false;
    std::string inputPath;

    for (int i = 1; i < argc; ++i) {
        const std::string arg = argv[i];
        if (arg == "--compare-all") {
            compareAllMode = true;
        } else if (arg == "--compare") {
            compareMode = true;
        } else if (arg == "--andersen") {
            useAndersen = true;
        } else if (arg == "--steensgaard") {
            useSteensgaard = true;
        } else if (inputPath.empty()) {
            inputPath = arg;
        }
    }

    const std::string twoWaySource = R"(
int main() {
    int a = 10;
    int b = 20;

    int *p = &a;
    int *q = p;

    p = &b;

    return 0;
}
)";

    const std::string threeWaySource = R"(
int main() {
    int a = 10;
    int b = 20;

    int *p = &a;
    int *q = &b;
    int *r = p;

    r = q;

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

    auto runWithOptions = [&](rkcc::alias::AnalysisAlgorithm algo, const std::string& fallbackSource, const char* vName) {
        rkcc::alias::AnalysisOptions opts;
        opts.algorithm = algo;
        opts.includeExplanations = true;
        opts.includeConstraintsReport = (algo != rkcc::alias::AnalysisAlgorithm::Sequential);
        if (!inputPath.empty()) {
            return analyzer.analyzeFile(inputPath, opts);
        }
        opts.virtualFileName = vName;
        return analyzer.analyzeSource(fallbackSource, opts);
    };

    if (compareAllMode) {
        const auto seqRes = runWithOptions(rkcc::alias::AnalysisAlgorithm::Sequential, threeWaySource, "three_way.cpp");
        const auto andRes = runWithOptions(rkcc::alias::AnalysisAlgorithm::Andersen, threeWaySource, "three_way.cpp");
        const auto steRes = runWithOptions(rkcc::alias::AnalysisAlgorithm::Steensgaard, threeWaySource, "three_way.cpp");
        if (!seqRes.ok() || !andRes.ok() || !steRes.ok()) {
            std::cerr << "Analysis failed\n";
            return 1;
        }
        printAlgorithmOutput("Sequential", seqRes);
        printAlgorithmOutput("Andersen", andRes);
        printAlgorithmOutput("Steensgaard", steRes);
        return 0;
    }

    if (compareMode) {
        const auto seqRes = runWithOptions(rkcc::alias::AnalysisAlgorithm::Sequential, twoWaySource, "comparison.cpp");
        const auto andRes = runWithOptions(rkcc::alias::AnalysisAlgorithm::Andersen, twoWaySource, "comparison.cpp");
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

    const auto algo = useSteensgaard
                          ? rkcc::alias::AnalysisAlgorithm::Steensgaard
                          : (useAndersen ? rkcc::alias::AnalysisAlgorithm::Andersen
                                         : rkcc::alias::AnalysisAlgorithm::Sequential);
    const auto res = runWithOptions(algo, defaultSource, "sample.cpp");
    if (!res.ok()) {
        std::cerr << "Analysis failed:\n" << res.formatDiagnostics() << '\n';
        return 1;
    }

    if (algo == rkcc::alias::AnalysisAlgorithm::Sequential) {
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
        printAlgorithmOutput(rkcc::alias::toString(algo), res);
    }

    return 0;
}
