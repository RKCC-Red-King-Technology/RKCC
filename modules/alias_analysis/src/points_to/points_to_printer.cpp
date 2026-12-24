#include "points_to/points_to_printer.h"

#include <ostream>
#include <sstream>
#include <string>
#include <vector>

namespace rkcc::alias {

namespace {

std::string formatPointerLabel(PointerId ptr, const FunctionPointsToResult& fnResult) {
    if (ptr.isTemporary()) {
        return "t" + std::to_string(ptr.rawId);
    }
    const AbstractObject* obj = fnResult.memoryModel.findObjectBySymbol(ptr.rawId);
    if (obj != nullptr) {
        std::size_t sameNameCount = 0;
        for (const AbstractObject& other : fnResult.memoryModel.objects()) {
            if (other.name == obj->name) {
                ++sameNameCount;
            }
        }
        if (sameNameCount > 1) {
            return obj->name + " (SymbolId=" + std::to_string(ptr.rawId) + ")";
        }
        return obj->name;
    }
    return "sym#" + std::to_string(ptr.rawId);
}

std::string formatUncertaintyTags(const PointerState& state) {
    std::vector<std::string> tags;
    if (!state.declared) {
        tags.emplace_back("undeclared");
    }
    if (state.mayBeUninitialized) {
        tags.emplace_back("uninitialized");
    }
    if (state.mayBeNull) {
        tags.emplace_back("null");
    }
    if (state.mayBeUnknown) {
        tags.emplace_back("unknown");
    }
    if (state.mayPointToExpired) {
        tags.emplace_back("expired");
    }
    if (tags.empty()) {
        return {};
    }
    std::ostringstream oss;
    oss << " [";
    for (std::size_t i = 0; i < tags.size(); ++i) {
        if (i > 0) {
            oss << ", ";
        }
        oss << tags[i];
    }
    oss << ']';
    return oss.str();
}

const TACLine* findTacLine(const TACFormattingResult* tac,
                           const std::string& fnName,
                           InstructionId instId) {
    if (tac == nullptr) {
        return nullptr;
    }
    const TACLine* direct = tac->findLineForInstruction(instId);
    if (direct != nullptr && direct->functionName == fnName) {
        return direct;
    }
    for (const TACLine& line : tac->lines) {
        if (line.instructionId == instId && line.functionName == fnName) {
            return &line;
        }
    }
    return nullptr;
}

void appendStateLines(std::ostringstream& oss,
                      const PointsToState& state,
                      const FunctionPointsToResult& fnResult,
                      const std::string& indent) {
    if (state.pointerStates().empty()) {
        oss << indent << "(no active pointers)\n";
        return;
    }
    for (const auto& [ptrId, ptrState] : state.pointerStates()) {
        oss << indent << formatPointerLabel(ptrId, fnResult) << " -> "
            << formatPointerState(ptrState, fnResult.memoryModel) << '\n';
    }
}

} // namespace

std::string formatMemoryModel(const AbstractMemoryModel& model,
                              const std::string& functionName) {
    std::ostringstream oss;
    oss << "Abstract Memory Model: " << functionName << '\n';
    if (model.empty()) {
        oss << "  (empty)\n";
        return oss.str();
    }
    for (const AbstractObject& obj : model.objects()) {
        oss << "  L" << obj.id << ": " << obj.name << " ["
            << toString(obj.type) << ", " << toString(obj.kind);
        if (obj.symbolId != kInvalidSymbolId) {
            oss << ", SymbolId=" << obj.symbolId;
        }
        if (obj.scopeId != kInvalidScopeId) {
            oss << ", Scope=S" << obj.scopeId;
        }
        if (obj.isSummary) {
            oss << ", summary";
        }
        oss << "]\n";
    }
    return oss.str();
}

std::string formatPointerState(const PointerState& state,
                               const AbstractMemoryModel& model) {
    std::ostringstream oss;
    oss << '{';
    const auto& elems = state.locations.elements();
    for (std::size_t i = 0; i < elems.size(); ++i) {
        if (i > 0) {
            oss << ", ";
        }
        oss << 'L' << elems[i];
        const AbstractObject* obj = model.findObject(elems[i]);
        if (obj != nullptr) {
            oss << ": " << obj->name;
        }
    }
    oss << '}' << formatUncertaintyTags(state);
    return oss.str();
}

std::string formatPointsToFunction(const FunctionPointsToResult& fnResult,
                                   const IRFunction* irFunction,
                                   const TACFormattingResult* tac,
                                   bool includeSnapshots) {
    std::ostringstream oss;
    oss << formatMemoryModel(fnResult.memoryModel, fnResult.functionName);
    oss << "\nPoints-to Analysis (last reachable state): " << fnResult.functionName << '\n';
    appendStateLines(oss, fnResult.lastReachableState, fnResult, "  ");

    if (includeSnapshots) {
        oss << "\nProgram-Point Snapshots: " << fnResult.functionName << '\n';
        for (const ProgramPointState& snap : fnResult.snapshots) {
            oss << "  [#" << snap.instructionId << " @pp" << snap.programPoint
                << " B" << snap.blockId << "]";
            if (const TACLine* line = findTacLine(tac, fnResult.functionName, snap.instructionId)) {
                oss << ' ' << line->text;
            } else if (irFunction != nullptr &&
                       snap.programPoint < irFunction->instructions.size()) {
                oss << ' ' << toString(irFunction->instructions[snap.programPoint].opcode());
            }
            if (!snap.reachable) {
                oss << " [UNREACHABLE]\n";
                continue;
            }
            oss << '\n';
            oss << "    Before:\n";
            appendStateLines(oss, snap.before, fnResult, "      ");
            oss << "    After:\n";
            appendStateLines(oss, snap.after, fnResult, "      ");
        }
    }

    return oss.str();
}

std::string formatPointsToResult(const PointsToAnalysisResult& result,
                                 const IRProgram* program,
                                 const TACFormattingResult* tac,
                                 bool includeSnapshots) {
    std::ostringstream oss;
    for (std::size_t i = 0; i < result.functions.size(); ++i) {
        const FunctionPointsToResult& fnRes = result.functions[i];
        const IRFunction* matchingIr = nullptr;
        if (program != nullptr) {
            for (const IRFunction& fn : program->functions) {
                if (fn.name == fnRes.functionName) {
                    matchingIr = &fn;
                    break;
                }
            }
        }
        if (i > 0) {
            oss << '\n';
        }
        oss << formatPointsToFunction(fnRes, matchingIr, tac, includeSnapshots);
    }
    return oss.str();
}

void printPointsToResult(const PointsToAnalysisResult& result,
                         std::ostream& os,
                         const IRProgram* program,
                         const TACFormattingResult* tac,
                         bool includeSnapshots) {
    os << formatPointsToResult(result, program, tac, includeSnapshots);
}

} // namespace rkcc::alias
