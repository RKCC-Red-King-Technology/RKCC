#include "alias_analysis.h"

#include <iostream>
#include <string>

int main(int argc, char** argv) {
    rkcc::alias::Analyzer analyzer;
    rkcc::alias::AnalysisOptions options;
    options.includeExplanations = true;

    rkcc::alias::AnalysisResult result;
    if (argc > 1) {
        result = analyzer.analyzeFile(argv[1], options);
    } else {
        const std::string sampleCode = R"(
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
        options.virtualFileName = "sample.cpp";
        result = analyzer.analyzeSource(sampleCode, options);
    }

    if (!result.ok()) {
        std::cerr << "Analysis failed:\n" << result.formatDiagnostics() << '\n';
        return 1;
    }

    std::cout << "=== Three-Address Code ===\n";
    result.printTAC(std::cout);

    std::cout << "\n=== Points-to Sets ===\n";
    for (const rkcc::alias::PointsToEntry& entry : result.pointsToSets()) {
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
    result.printAliasReport(std::cout);

    return 0;
}
