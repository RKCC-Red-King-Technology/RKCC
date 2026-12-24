#pragma once

#include "ir/ir_generator.h"
#include "ir/ir_program.h"
#include "tac/tac_naming.h"
#include "tac/tac_result.h"

namespace rkcc::alias {

class DiagnosticEngine;

/**
 * @brief Projects validated structured IR into canonical, deterministic Three-Address Code.
 */
class TACFormatter {
public:
    explicit TACFormatter(DiagnosticEngine& diagnostics) noexcept;

    TACFormattingResult format(const IRGenerationResult& irResult) const;
    TACFormattingResult format(const IRProgram& program) const;

private:
    bool formatInstruction(const IRInstruction& inst,
                           const TACNamingTable& naming,
                           std::string& outText) const;
    bool formatOperand(const IROperand& op,
                       const TACNamingTable& naming,
                       std::string& outText) const;
    bool formatSymbolId(SymbolId id,
                        const TACNamingTable& naming,
                        const SourceRange& range,
                        std::string& outText) const;

    DiagnosticEngine& diagnostics_;
};

} // namespace rkcc::alias
