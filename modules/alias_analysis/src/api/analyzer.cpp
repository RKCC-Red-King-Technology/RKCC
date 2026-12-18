#include "api/analysis_impl.h"

#include "alias/alias_validator.h"
#include "andersen/andersen_analysis.h"
#include "cfg/cfg_builder.h"
#include "ir/ir_generator.h"
#include "ir/ir_validator.h"
#include "lexer/lexer.h"
#include "parser/parser.h"
#include "points_to/points_to_analysis.h"
#include "semantic/semantic_analyzer.h"
#include "source/source_manager.h"
#include "steensgaard/steensgaard_analysis.h"
#include "tac/tac_formatter.h"

#include <sstream>
#include <system_error>

namespace rkcc::alias {

namespace {

void populateDiagnostics(const DiagnosticEngine& diagEngine,
                         detail::AnalysisResultData& outData) {
    outData.publicDiagnostics.clear();
    outData.publicDiagnostics.reserve(diagEngine.diagnostics().size());
    std::ostringstream oss;
    for (std::size_t i = 0; i < diagEngine.diagnostics().size(); ++i) {
        const Diagnostic& d = diagEngine.diagnostics()[i];
        outData.publicDiagnostics.push_back(detail::toPublicDiagnostic(d));
        if (i > 0) {
            oss << '\n';
        }
        oss << formatDiagnostic(d);
    }
    outData.formattedDiagnostics = oss.str();
}

AnalysisResult runBufferPipeline(const SourceBuffer& buffer,
                                 DiagnosticEngine& diagEngine,
                                 const AnalysisOptions& options) {
    auto data = std::make_shared<detail::AnalysisResultData>();
    data->options = options;

    if (options.algorithm != AnalysisAlgorithm::Sequential &&
        options.algorithm != AnalysisAlgorithm::Andersen &&
        options.algorithm != AnalysisAlgorithm::Steensgaard) {
        diagEngine.reportError("API-002",
                               CompilerPhase::Source,
                               "Unsupported AnalysisAlgorithm option",
                               SourceRange{});
        populateDiagnostics(diagEngine, *data);
        return AnalysisResult(data);
    }

    Lexer lexer(buffer, diagEngine);
    const std::vector<Token> tokens = lexer.tokenize();
    if (diagEngine.hasErrors()) {
        populateDiagnostics(diagEngine, *data);
        return AnalysisResult(data);
    }

    Parser parser(tokens, diagEngine);
    const ParseResult parsed = parser.parse();
    if (diagEngine.hasErrors() || !parsed.success()) {
        populateDiagnostics(diagEngine, *data);
        return AnalysisResult(data);
    }

    SemanticAnalyzer semanticAnalyzer(diagEngine);
    const SemanticResult semantic = semanticAnalyzer.analyze(parsed);
    if (diagEngine.hasErrors() || !semantic.success()) {
        populateDiagnostics(diagEngine, *data);
        return AnalysisResult(data);
    }

    IRGenerator irGenerator(diagEngine);
    data->irResult = irGenerator.generate(parsed, semantic);
    if (diagEngine.hasErrors() || !data->irResult.success()) {
        data->irResult = IRGenerationResult{};
        populateDiagnostics(diagEngine, *data);
        return AnalysisResult(data);
    }

    IRValidator irValidator(diagEngine);
    if (!irValidator.validate(*data->irResult.program) || diagEngine.hasErrors()) {
        data->irResult = IRGenerationResult{};
        populateDiagnostics(diagEngine, *data);
        return AnalysisResult(data);
    }

    TACFormatter tacFormatter(diagEngine);
    data->tacResult = tacFormatter.format(data->irResult);
    if (!data->tacResult.success() || diagEngine.hasErrors()) {
        data->irResult = IRGenerationResult{};
        data->tacResult = TACFormattingResult{};
        populateDiagnostics(diagEngine, *data);
        return AnalysisResult(data);
    }

    CFGBuilder cfgBuilder(diagEngine);
    data->cfgResult = cfgBuilder.build(*data->irResult.program);
    if (!data->cfgResult.success() || diagEngine.hasErrors()) {
        data->irResult = IRGenerationResult{};
        data->tacResult = TACFormattingResult{};
        data->cfgResult = CFGBuildResult{};
        populateDiagnostics(diagEngine, *data);
        return AnalysisResult(data);
    }

    if (options.algorithm == AnalysisAlgorithm::Andersen) {
        AndersenAnalysis andersenEngine(diagEngine);
        data->andersenResult = andersenEngine.analyze(*data->irResult.program, data->cfgResult);
        if (!data->andersenResult.success() || diagEngine.hasErrors()) {
            data->irResult = IRGenerationResult{};
            data->tacResult = TACFormattingResult{};
            data->cfgResult = CFGBuildResult{};
            data->andersenResult = AndersenAnalysisResult{};
            populateDiagnostics(diagEngine, *data);
            return AnalysisResult(data);
        }
        const AndersenSolverStats& s = data->andersenResult.totalStats;
        data->statistics.pointerNodes = s.pointerNodes;
        data->statistics.memoryObjects = s.memoryObjects;
        data->statistics.addressOfConstraints = s.addressOfConstraints;
        data->statistics.copyConstraints = s.copyConstraints;
        data->statistics.uniqueEdges = s.uniqueEdges;
        data->statistics.discoveredFacts = s.discoveredFacts;
        data->statistics.worklistPops = s.worklistPops;
        data->statistics.successfulPropagations = s.successfulPropagations;
        data->statistics.duplicatePropagations = s.duplicatePropagations;
    } else if (options.algorithm == AnalysisAlgorithm::Steensgaard) {
        SteensgaardAnalysis steensEngine(diagEngine);
        data->steensgaardResult = steensEngine.analyze(*data->irResult.program, data->cfgResult);
        if (!data->steensgaardResult.success() || diagEngine.hasErrors()) {
            data->irResult = IRGenerationResult{};
            data->tacResult = TACFormattingResult{};
            data->cfgResult = CFGBuildResult{};
            data->steensgaardResult = SteensgaardAnalysisResult{};
            populateDiagnostics(diagEngine, *data);
            return AnalysisResult(data);
        }
        const SteensgaardSolverStats& s = data->steensgaardResult.totalStats;
        data->statistics.pointerNodes = s.pointerTargetNodes;
        for (const FunctionSteensgaardResult& fn : data->steensgaardResult.functions) {
            data->statistics.memoryObjects += fn.memoryModel.size();
        }
        data->statistics.concreteObjectNodes = s.concreteObjectNodes;
        data->statistics.addressOfConstraints = s.addressOfConstraints;
        data->statistics.copyConstraints = s.copyConstraints;
        data->statistics.unionAttempts = s.unionAttempts;
        data->statistics.successfulUnions = s.successfulUnions;
        data->statistics.redundantUnions = s.redundantUnions;
        data->statistics.findOperations = s.findOperations;
        data->statistics.equivalenceClassCount = s.equivalenceClassCount;
        data->statistics.maxClassSize = s.maxClassSize;
        data->statistics.discoveredFacts = s.discoveredFacts;
    } else {
        PointsToAnalysis pointsToEngine(diagEngine);
        data->pointsToResult = pointsToEngine.analyze(*data->irResult.program, data->cfgResult);
        if (!data->pointsToResult.success() || diagEngine.hasErrors()) {
            data->irResult = IRGenerationResult{};
            data->tacResult = TACFormattingResult{};
            data->cfgResult = CFGBuildResult{};
            data->pointsToResult = PointsToAnalysisResult{};
            populateDiagnostics(diagEngine, *data);
            return AnalysisResult(data);
        }
        for (const FunctionPointsToResult& fn : data->pointsToResult.functions) {
            data->statistics.memoryObjects += fn.memoryModel.size();
            data->statistics.pointerNodes += fn.lastReachableState.pointerCount();
        }
    }

    data->tacLines = data->tacResult.textLines();
    data->formattedTac = data->tacResult.formatText();
    data->ok = true;
    populateDiagnostics(diagEngine, *data);
    return AnalysisResult(data);
}

} // namespace

AnalysisResult Analyzer::analyzeSource(std::string_view sourceCode,
                                       const AnalysisOptions& options) const {
    SourceManager sm;
    DiagnosticEngine diag;
    const std::string& virtualName =
        options.virtualFileName.empty() ? std::string("<string>") : options.virtualFileName;
    const SourceBuffer& buffer = sm.loadFromString(sourceCode, virtualName);
    return runBufferPipeline(buffer, diag, options);
}

AnalysisResult Analyzer::analyzeFile(const std::filesystem::path& filePath,
                                     const AnalysisOptions& options) const {
    DiagnosticEngine diag;
    auto makeFailedResult = [&]() {
        auto data = std::make_shared<detail::AnalysisResultData>();
        data->options = options;
        populateDiagnostics(diag, *data);
        return AnalysisResult(data);
    };

    if (filePath.empty()) {
        diag.reportError("API-001",
                         CompilerPhase::Source,
                         "Source file path cannot be empty",
                         SourceRange{});
        return makeFailedResult();
    }

    std::error_code ec;
    if (std::filesystem::is_directory(filePath, ec)) {
        diag.reportError("API-001",
                         CompilerPhase::Source,
                         "Path points to a directory rather than a source file: " +
                             filePath.string(),
                         SourceRange{});
        return makeFailedResult();
    }

    SourceManager sm;
    const SourceBuffer* buffer = sm.loadFromFile(filePath.string(), diag);
    if (buffer == nullptr || diag.hasErrors()) {
        return makeFailedResult();
    }

    return runBufferPipeline(*buffer, diag, options);
}

} // namespace rkcc::alias
