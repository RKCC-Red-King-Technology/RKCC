#pragma once

#include "ir/ir_program.h"

namespace rkcc::alias {

class DiagnosticEngine;

/**
 * @brief Verifies structural, type, identity, temporary definition, and scope-event
 *        invariants of an IRProgram.
 */
class IRValidator {
public:
    explicit IRValidator(DiagnosticEngine& diagnostics) noexcept;

    bool validate(const IRProgram& program);

private:
    bool validateFunction(const IRFunction& fn);
    bool validateInstruction(const IRFunction& fn,
                             const IRInstruction& inst,
                             std::vector<bool>& definedTemps);
    bool checkReadableOperand(const IRFunction& fn,
                              const IROperand& op,
                              SemanticType expectedType,
                              const std::vector<bool>& definedTemps,
                              const SourceRange& range);
    bool checkDestinationOperand(const IRFunction& fn,
                                 const IROperand& op,
                                 SemanticType expectedType,
                                 std::vector<bool>& definedTemps,
                                 const SourceRange& range);
    void reportIrError(const std::string& code,
                       const std::string& message,
                       const SourceRange& range);

    DiagnosticEngine& diagnostics_;
};

} // namespace rkcc::alias
