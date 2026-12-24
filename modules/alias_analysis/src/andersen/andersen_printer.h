#pragma once

#include "andersen/andersen_result.h"

#include <iosfwd>
#include <string>

namespace rkcc::alias {

std::string formatAndersenConstraints(const FunctionAndersenResult& fnResult);
std::string formatAndersenFunction(const FunctionAndersenResult& fnResult,
                                   bool includeConstraintsAndGraph = true);
std::string formatAndersenResult(const AndersenAnalysisResult& result,
                                 bool includeConstraintsAndGraph = true);
void printAndersenResult(const AndersenAnalysisResult& result,
                         std::ostream& os,
                         bool includeConstraintsAndGraph = true);

} // namespace rkcc::alias
