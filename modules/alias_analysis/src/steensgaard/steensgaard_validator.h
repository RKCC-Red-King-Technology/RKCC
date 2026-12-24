#pragma once

#include "cfg/cfg_result.h"
#include "diagnostics/diagnostic_engine.h"
#include "ir/ir_program.h"
#include "steensgaard/steensgaard_result.h"

namespace rkcc::alias {

// Validates normalized equivalence classes, expanded target sets, distinctness of
// pointer storage vs pointees, reachability, and constraint unification invariants.
class SteensgaardValidator {
public:
    explicit SteensgaardValidator(DiagnosticEngine& diagnostics) noexcept;

    bool validate(const SteensgaardAnalysisResult& result,
                  const IRProgram& program,
                  const CFGBuildResult& cfgResult);

    bool validateFunction(const FunctionSteensgaardResult& fnResult,
                          const IRFunction& function,
                          const ControlFlowGraph& cfg);

private:
    DiagnosticEngine& diagnostics_;

    void reportError(const std::string& code,
                     const std::string& message,
                     SourceRange range = SourceRange{});
};

} // namespace rkcc::alias
