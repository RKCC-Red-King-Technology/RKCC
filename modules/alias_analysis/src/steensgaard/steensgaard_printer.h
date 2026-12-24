#pragma once

#include "steensgaard/steensgaard_result.h"

#include <iosfwd>
#include <string>

namespace rkcc::alias {

std::string formatSteensgaardEquivalenceClasses(const FunctionSteensgaardResult& fnResult);
std::string formatSteensgaardFunction(const FunctionSteensgaardResult& fnResult,
                                      bool includeClassesAndConstraints = true);
std::string formatSteensgaardResult(const SteensgaardAnalysisResult& result,
                                    bool includeClassesAndConstraints = true);
void printSteensgaardResult(const SteensgaardAnalysisResult& result,
                            std::ostream& os,
                            bool includeClassesAndConstraints = true);

} // namespace rkcc::alias
