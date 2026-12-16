#pragma once

#include "ir/ir_program.h"

#include <iosfwd>
#include <string>

namespace rkcc::alias {

/**
 * @brief Structural debugging printer for IRProgram (distinct from Phase 6 TAC output).
 */
std::string formatIrProgram(const IRProgram& program);
void printIrProgram(const IRProgram& program, std::ostream& os);

} // namespace rkcc::alias
