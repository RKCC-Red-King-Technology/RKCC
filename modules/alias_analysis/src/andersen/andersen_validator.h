#pragma once

#include "andersen/andersen_result.h"
#include "cfg/cfg_result.h"
#include "diagnostics/diagnostic_engine.h"
#include "ir/ir_program.h"

namespace rkcc::alias {

// Verifies structural, constraint-satisfaction, reachability, and set-invariant
// properties of AndersenAnalysisResult outputs.
class AndersenValidator {
public:
    explicit AndersenValidator(DiagnosticEngine& diagnostics) noexcept;

    bool validate(const AndersenAnalysisResult& result,
                  const IRProgram& program,
                  const CFGBuildResult& cfgResult);

    bool validateFunction(const FunctionAndersenResult& fnResult,
                          const IRFunction& function,
                          const ControlFlowGraph& cfg);

private:
    DiagnosticEngine& diagnostics_;

    void reportError(const std::string& code,
                     const std::string& message,
                     SourceRange range = SourceRange{});
};

} // namespace rkcc::alias
