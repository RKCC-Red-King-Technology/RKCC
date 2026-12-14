#pragma once

#include "ir/ir_types.h"
#include "source/source_location.h"

#include <cstddef>
#include <string>
#include <unordered_map>
#include <vector>

namespace rkcc::alias {

/**
 * @brief Single formatted Three-Address Code output line linked to its source IR instruction.
 */
struct TACLine {
    InstructionId instructionId = kInvalidInstructionId;
    ProgramPoint programPoint = 0;
    ScopeId scopeId = kInvalidScopeId;
    std::string functionName;
    std::string text;
    SourceRange sourceRange;
};

/**
 * @brief Structured, value-owned result returned by TACFormatter.
 */
struct TACFormattingResult {
    bool ok = false;
    std::vector<TACLine> lines;
    std::unordered_map<InstructionId, std::size_t> instructionToLineIndex;

    bool success() const noexcept { return ok; }

    std::vector<std::string> textLines() const {
        std::vector<std::string> out;
        out.reserve(lines.size());
        for (const auto& line : lines) {
            out.push_back(line.text);
        }
        return out;
    }

    /**
     * @brief Joins canonical TAC lines with '\n' and no trailing blank line.
     */
    std::string formatText() const {
        if (lines.empty()) {
            return {};
        }
        std::size_t totalBytes = lines.size() - 1;
        for (const auto& line : lines) {
            totalBytes += line.text.size();
        }
        std::string result;
        result.reserve(totalBytes);
        for (std::size_t i = 0; i < lines.size(); ++i) {
            if (i > 0) {
                result.push_back('\n');
            }
            result.append(lines[i].text);
        }
        return result;
    }

    const TACLine* findLineForInstruction(InstructionId id) const noexcept {
        const auto it = instructionToLineIndex.find(id);
        if (it == instructionToLineIndex.end() || it->second >= lines.size()) {
            return nullptr;
        }
        return &lines[it->second];
    }
};

} // namespace rkcc::alias
