#pragma once

#include "ir/ir_program.h"
#include "memory/abstract_memory_model.h"
#include "points_to/points_to_result.h"
#include "tac/tac_result.h"

#include <iosfwd>
#include <string>

namespace rkcc::alias {

std::string formatMemoryModel(const AbstractMemoryModel& model,
                              const std::string& functionName);

std::string formatPointerState(const PointerState& state,
                               const AbstractMemoryModel& model);

std::string formatPointsToFunction(const FunctionPointsToResult& fnResult,
                                   const IRFunction* irFunction = nullptr,
                                   const TACFormattingResult* tac = nullptr,
                                   bool includeSnapshots = false);

std::string formatPointsToResult(const PointsToAnalysisResult& result,
                                 const IRProgram* program = nullptr,
                                 const TACFormattingResult* tac = nullptr,
                                 bool includeSnapshots = false);

void printPointsToResult(const PointsToAnalysisResult& result,
                         std::ostream& os,
                         const IRProgram* program = nullptr,
                         const TACFormattingResult* tac = nullptr,
                         bool includeSnapshots = false);

} // namespace rkcc::alias
