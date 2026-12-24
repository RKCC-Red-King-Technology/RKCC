#pragma once

#include "alias/alias_result.h"
#include "andersen/andersen_result.h"
#include "points_to/points_to_result.h"
#include "steensgaard/steensgaard_result.h"

#include <iosfwd>
#include <string>

namespace rkcc::alias {

std::string formatAliasQuery(const InternalAliasQueryResult& result,
                             bool includeExplanation = false);

std::string formatAliasReport(const AliasReport& report,
                              const PointsToAnalysisResult& ptaResult,
                              bool includeExplanations = false);

void printAliasReport(const AliasReport& report,
                      const PointsToAnalysisResult& ptaResult,
                      std::ostream& os,
                      bool includeExplanations = false);

std::string formatAliasReport(const AliasReport& report,
                              const AndersenAnalysisResult& andersenResult,
                              bool includeExplanations = false);

std::string formatAliasReport(const AliasReport& report,
                              const SteensgaardAnalysisResult& steensgaardResult,
                              bool includeExplanations = false);

} // namespace rkcc::alias
