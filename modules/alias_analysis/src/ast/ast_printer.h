#pragma once

#include "ast/ast.h"

#include <iosfwd>
#include <string>

namespace rkcc::alias {

/**
 * @brief Formats an AST deterministically into a readable tree without memory addresses.
 */
std::string formatAst(const ProgramNode& program, bool includeRanges = false);
void printAst(const ProgramNode& program, std::ostream& os, bool includeRanges = false);

} // namespace rkcc::alias
