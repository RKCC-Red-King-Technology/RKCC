#pragma once

#include "semantic/semantic_result.h"

#include <iosfwd>
#include <string>

namespace rkcc::alias {

std::string formatSymbolTable(const SymbolTable& table);
void printSymbolTable(const SymbolTable& table, std::ostream& os);

std::string formatSemanticSummary(const SemanticResult& result);
void printSemanticSummary(const SemanticResult& result, std::ostream& os);

} // namespace rkcc::alias
