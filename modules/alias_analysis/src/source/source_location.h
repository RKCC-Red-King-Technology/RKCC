#pragma once

#include <cstddef>
#include <string>

namespace rkcc::alias {

/**
 * @brief Represents a byte-accurate position within a source buffer.
 *
 * Conventions:
 * - offset: 0-based byte index into the original preserved source text.
 * - line:   1-based line number.
 * - column: 1-based byte column within the line (tabs count as 1 byte column).
 */
struct SourceLocation {
    std::string file;
    std::size_t offset = 0;
    std::size_t line = 1;
    std::size_t column = 1;

    bool operator==(const SourceLocation& other) const noexcept {
        return file == other.file && offset == other.offset &&
               line == other.line && column == other.column;
    }

    bool operator!=(const SourceLocation& other) const noexcept {
        return !(*this == other);
    }
};

/**
 * @brief Half-open source span [begin, end) within a single source buffer.
 */
struct SourceRange {
    SourceLocation begin;
    SourceLocation end;

    bool operator==(const SourceRange& other) const noexcept {
        return begin == other.begin && end == other.end;
    }

    bool operator!=(const SourceRange& other) const noexcept {
        return !(*this == other);
    }
};

} // namespace rkcc::alias
